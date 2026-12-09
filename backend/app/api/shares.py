"""Partages (ADR-024) : inviter un proche à regarder depuis chez lui.

Tout est réservé à la web app (`require_admin`) : ni une TV appairée ni un
invité n'appellent ces routes. Aucune n'a à être joignable depuis Internet.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.deps import get_db, require_admin
from app.services import guest_shares

router = APIRouter(prefix="/api/shares", tags=["shares"], dependencies=[Depends(require_admin)])


class PublicUrlPayload(BaseModel):
    url: str | None = None


def _refuse(exc: guest_shares.ShareError) -> HTTPException:
    return HTTPException(status_code=exc.status, detail=exc.message)


@router.put("/public-url")
async def put_public_url(payload: PublicUrlPayload) -> dict:
    """Adresse de Jellyfin depuis Internet (https obligatoire ; vide = effacer)."""
    try:
        return {"public_url": guest_shares.set_public_url(payload.url)}
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc


@router.post("/public-url/test")
async def test_public_url(db: AsyncSession = Depends(get_db)) -> dict:
    """Vérifie que l'adresse enregistrée mène au Jellyfin de la maison."""
    return await guest_shares.test_public_url(db)


@router.get("")
async def get_shares(db: AsyncSession = Depends(get_db)) -> dict:
    """Adresse publique, état de Jellyfin, bibliothèques et invités."""
    return await guest_shares.overview(db)


@router.post("", status_code=201)
async def create_share(data: dict, db: AsyncSession = Depends(get_db)) -> dict:
    """Crée un invité. Le mot de passe n'est rendu qu'ici, une seule fois."""
    try:
        return await guest_shares.create(db, data or {})
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc


# ── Listes de titres réutilisables ──────────────────────────────


@router.post("/lists", status_code=201)
async def create_title_list(data: dict, db: AsyncSession = Depends(get_db)) -> dict:
    """Crée une liste de titres (« Dessins animés ») à laquelle abonner des invités."""
    try:
        return await guest_shares.create_list(db, data or {})
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc


@router.patch("/lists/{list_id}")
async def update_title_list(list_id: int, data: dict, db: AsyncSession = Depends(get_db)) -> dict:
    """Renomme une liste ou remplace ses titres ; les invités abonnés suivent."""
    try:
        result = await guest_shares.update_list(db, list_id, data or {})
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc
    if result is None:
        raise HTTPException(status_code=404, detail="Liste inconnue")
    return result


@router.delete("/lists/{list_id}")
async def delete_title_list(list_id: int, db: AsyncSession = Depends(get_db)) -> dict:
    if not await guest_shares.delete_list(db, list_id):
        raise HTTPException(status_code=404, detail="Liste inconnue")
    return {"status": "ok"}


# ── Invités ─────────────────────────────────────────────────────


@router.patch("/{share_id}")
async def update_share(share_id: int, data: dict, db: AsyncSession = Depends(get_db)) -> dict:
    try:
        share = await guest_shares.update(db, share_id, data or {})
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc
    if share is None:
        raise HTTPException(status_code=404, detail="Invité inconnu")
    return share


@router.post("/{share_id}/password")
async def reset_share_password(share_id: int, db: AsyncSession = Depends(get_db)) -> dict:
    """Nouveau mot de passe (l'ancien ne marche plus), rendu une seule fois."""
    try:
        result = await guest_shares.reset_password(db, share_id)
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc
    if result is None:
        raise HTTPException(status_code=404, detail="Invité inconnu")
    return result


@router.delete("/{share_id}")
async def delete_share(share_id: int, db: AsyncSession = Depends(get_db)) -> dict:
    try:
        deleted = await guest_shares.delete(db, share_id)
    except guest_shares.ShareError as exc:
        raise _refuse(exc) from exc
    if not deleted:
        raise HTTPException(status_code=404, detail="Invité inconnu")
    return {"status": "ok"}
