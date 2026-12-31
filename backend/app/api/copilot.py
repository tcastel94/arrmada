"""Agent IA : il lit l'installation, diagnostique et agit (ADR-017, ADR-019).

``POST /api/copilot/chat`` répond en flux SSE : le texte arrive au fil de
l'eau, avec les outils que le modèle consulte. L'historique reste côté
serveur (``services/copilot/conversations.py``) ; le navigateur n'envoie que
le nouveau message et l'identifiant de la conversation.

Avant chaque action (débloquer, importer, relancer…), le flux émet un
événement ``confirm`` et attend la réponse de l'utilisateur :
``POST /api/copilot/actions/{id}`` avec ``{"approve": true|false}``.

Réservé à l'administrateur (web app, clé API) : refusé aux TV appairées.
Seule exception, ``GET /api/copilot/activity`` : un mot sur ce que fait le
copilote, lisible aussi par un afficheur appairé (appareil « companion »).
"""

from __future__ import annotations

import asyncio
import contextlib
import json
from collections.abc import AsyncIterator
from typing import Any

from fastapi import APIRouter, Depends, HTTPException, status
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from app.api.deps import get_current_user, require_admin
from app.config import settings
from app.services import ai_actions
from app.services.copilot import actions, activity, agent, conversations, knowledge
from app.utils.logger import get_logger

logger = get_logger(__name__)

router = APIRouter(
    prefix="/api/copilot",
    tags=["copilot"],
    dependencies=[Depends(require_admin)],
)

# À part : ``require_admin`` refuse tout appareil appairé. Ici, c'est le périmètre
# du jeton (services/devices.py) qui décide : « companion » oui, TV et écran non.
activity_router = APIRouter(
    prefix="/api/copilot",
    tags=["copilot"],
    dependencies=[Depends(get_current_user)],
)

# Sous le délai d'inactivité des proxys (30 s pour Next.js en développement,
# 60 s pour nginx) : un outil lent ou une longue réflexion ne coupe pas le flux.
SSE_HEARTBEAT_SECONDS = 15


class ActionAnswer(BaseModel):
    approve: bool


class ChatRequest(BaseModel):
    message: str = Field(min_length=1, max_length=8000)
    conversation_id: str | None = Field(default=None, max_length=64)


def _sse(event: str, data: dict[str, Any]) -> str:
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False, default=str)}\n\n"


@router.get("/status", summary="Le copilote est-il configuré ?")
async def copilot_status() -> dict[str, Any]:
    return {
        "configured": agent.is_configured(),
        "model": settings.COPILOT_MODEL,
        "effort": settings.COPILOT_EFFORT,
        "web_search": settings.COPILOT_WEB_SEARCH,
        "documents": len(knowledge.catalog()),
        "action_mode": ai_actions.get_mode(),
    }


@activity_router.get("/activity", summary="Le copilote travaille-t-il en ce moment ?")
async def copilot_activity() -> dict[str, Any]:
    """``{"state": "idle|busy|waiting|done", "label": …, "since": heure Unix, "action": …}``.

    ``action`` : type d'action en cours (``activity.ACTIONS``), ``null`` au repos."""
    return activity.snapshot()


async def _stream(
    conversation: conversations.Conversation, message: str, *, restarted: bool
) -> AsyncIterator[str]:
    """Relaie les événements du tour en SSE, avec un battement quand rien ne sort."""
    queue: asyncio.Queue[tuple[str, dict[str, Any]] | None] = asyncio.Queue()

    async def pump() -> None:
        try:
            async with conversation.lock:
                with activity.track() as turn:
                    async for event in agent.run_turn(
                        conversation, message, client=agent.get_client()
                    ):
                        turn.observe(*event)
                        await queue.put(event)
        except asyncio.CancelledError:
            raise
        except Exception:
            logger.exception("Copilote : tour interrompu par une erreur inattendue")
            await queue.put(
                ("error", {"message": "Erreur interne du copilote (détail dans les journaux)."})
            )
            await queue.put(("done", {"ok": False, "stop_reason": None}))
        finally:
            await queue.put(None)

    task = asyncio.create_task(pump())
    try:
        yield _sse("conversation", {"id": conversation.id, "restarted": restarted})
        while True:
            try:
                item = await asyncio.wait_for(queue.get(), timeout=SSE_HEARTBEAT_SECONDS)
            except TimeoutError:
                yield ": ping\n\n"  # commentaire SSE : ignoré par le client, tient la connexion
                continue
            if item is None:
                break
            yield _sse(*item)
    finally:
        # Navigateur parti ou bouton « Arrêter » : on coupe l'appel au modèle
        # (et sa facturation) ; le tour inachevé est retiré de l'historique.
        if not task.done():
            task.cancel()
            with contextlib.suppress(asyncio.CancelledError, Exception):
                await task


@router.post("/chat", summary="Envoie un message au copilote (réponse en flux SSE)")
async def chat(body: ChatRequest) -> StreamingResponse:
    if not agent.is_configured():
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Copilote non configuré : renseigne ANTHROPIC_API_KEY dans le .env, "
            "puis redémarre le conteneur.",
        )

    conversation = conversations.get(body.conversation_id)
    # Identifiant inconnu : le serveur a redémarré (historique en mémoire) ou la
    # conversation a expiré. On repart d'une neuve et l'interface le dit.
    restarted = conversation is None and bool(body.conversation_id)
    if conversation is None:
        conversation = conversations.create()
    elif conversation.lock.locked():
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="Une réponse est déjà en cours pour cette conversation.",
        )

    return StreamingResponse(
        _stream(conversation, body.message.strip(), restarted=restarted),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",  # pas de mise en tampon par nginx
        },
    )


@router.delete(
    "/conversations/{conversation_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    response_model=None,
    summary="Oublie une conversation",
)
async def forget_conversation(conversation_id: str) -> None:
    conversations.drop(conversation_id)


@router.post("/actions/{action_id}", summary="Valide ou refuse une action proposée par l'agent")
async def answer_action(action_id: str, body: ActionAnswer) -> dict[str, Any]:
    if not actions.answer(action_id, body.approve):
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Action inconnue, expirée ou déjà traitée.",
        )
    return {"ok": True, "approved": body.approve}
