"""Annonce de lecture à Home Assistant : une TV lance, met en pause, reprend ou arrête.

À quoi ça sert : Home Assistant peut régler les lumières de la pièce (pause :
lumière tamisée ; reprise : noir ; fin : lumière normale). ArrMada dit
seulement CE QUI SE PASSE ; ce qu'il faut allumer se décide dans HA.

Comment : `POST <HA>/api/webhook/arrmada_lecture`, avec un petit JSON :
    {"room": "cinema", "event": "pause", "media_type": "movie", "ended": false}
Un « webhook » est une adresse qui déclenche une automatisation de HA, comme
un hook post-commit. HA répond 200 même si aucune automatisation ne l'écoute :
rien à régler ici, et rien ne casse si l'automatisation est supprimée.

Ce qui part, et rien d'autre : la pièce, l'événement, film ou épisode, et si la
vidéo est allée au bout. Ni titre, ni profil, ni jeton (un webhook n'en demande
pas ; celui de HA doit être réservé au réseau local).

L'adresse est celle du service Home Assistant déjà réglé (Réglages →
Services). Pas de service HA actif : aucune annonce.
"""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import httpx

from app.utils.logger import get_logger

logger = get_logger(__name__)

WEBHOOK_ID = "arrmada_lecture"
TIMEOUT_SECONDS = 3.0
# « progress » (toutes les 30 s) n'est pas annoncé : rien ne change à ce moment-là.
EVENTS = ("play", "pause", "resume", "stop")
# À partir de ce pourcentage, une vidéo arrêtée compte comme terminée (règle du « vu »)
ENDED_FROM = 90.0

ClientFactory = Callable[[], httpx.AsyncClient]


def message(room: str, data: dict[str, Any]) -> dict[str, Any] | None:
    """Ce qu'on annonce à HA pour cette nouvelle de la TV ; None : rien à dire."""
    event = str(data.get("event") or "progress")
    if event not in EVENTS:
        return None
    try:
        percentage = float(data.get("percentage") or 0)
    except (TypeError, ValueError):
        percentage = 0.0
    return {
        "room": room,
        "event": event,
        "media_type": "episode" if data.get("media_type") == "episode" else "movie",
        "ended": event == "stop" and percentage >= ENDED_FROM,
    }


async def _ha_url() -> str | None:
    """Adresse du service Home Assistant actif (une session de base courte, à part)."""
    from sqlalchemy import select

    from app.database import async_session_factory
    from app.models.service import Service
    from app.services.homeassistant import SERVICE_TYPE

    async with async_session_factory() as session:
        url = (
            await session.execute(
                select(Service.url)
                .where(Service.type == SERVICE_TYPE, Service.is_enabled.is_(True))
                .order_by(Service.id)
            )
        ).scalar()
    return str(url).rstrip("/") if url else None


async def announce(
    room: str,
    data: dict[str, Any],
    find_url: Callable[[], Awaitable[str | None]] = _ha_url,
    client_factory: ClientFactory = httpx.AsyncClient,
) -> bool:
    """Annonce l'événement à HA. Lancé à part : une panne de HA ne gêne jamais la TV."""
    try:
        body = message(room, data)
        if body is None:
            return False
        url = await find_url()
        if not url:
            return False
        async with client_factory() as client:
            response = await client.post(
                f"{url}/api/webhook/{WEBHOOK_ID}", json=body, timeout=TIMEOUT_SECONDS
            )
            response.raise_for_status()
        logger.info("[HA] lecture annoncée : %s, %s", room, body["event"])
        return True
    except Exception as exc:
        logger.warning("[HA] annonce de lecture impossible : %s", type(exc).__name__)
        return False
