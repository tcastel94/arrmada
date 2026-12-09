"""Passe périodique des partages (ADR-024) : coupe les invités dont l'accès
est arrivé à son terme et remet en ordre les étiquettes du partage titre par
titre (film remplacé, titre fraîchement téléchargé, écriture ratée)."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta

from apscheduler.schedulers.asyncio import AsyncIOScheduler

from app.database import async_session_factory
from app.services import guest_shares
from app.utils.logger import get_logger

logger = get_logger(__name__)


async def _tick() -> None:
    try:
        async with async_session_factory() as session:
            await guest_shares.maintain(session)
    except Exception as exc:  # une passe ratée ne doit jamais tuer la minuterie
        logger.warning("Partages : passe périodique en échec (%s)", exc)


def register(scheduler: AsyncIOScheduler) -> None:
    """Toutes les 15 minutes, et une première fois deux minutes après le démarrage."""
    scheduler.add_job(
        _tick,
        trigger="interval",
        minutes=15,
        next_run_time=datetime.now(UTC) + timedelta(minutes=2),
        id="guest_shares_expiry",
        name="Partages : fins d'accès et sélections de titres",
        replace_existing=True,
        max_instances=1,
        coalesce=True,
    )
