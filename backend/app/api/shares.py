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
