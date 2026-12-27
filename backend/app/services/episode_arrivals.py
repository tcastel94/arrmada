"""Épisodes arrivés récemment sur le NAS (rangée « Nouveaux épisodes »).

Pourquoi l'historique de Sonarr : la date d'ajout d'une série est celle de la
SÉRIE. Un épisode arrivé hier dans une série suivie depuis deux ans n'y
apparaît pas. L'historique, lui, note chaque fichier importé.

Piège : un épisode remplacé par une meilleure version est aussi « importé ».
Sonarr supprime d'abord l'ancien fichier, puis importe le nouveau, et note les
deux. Un épisode dont le premier événement de la période est une suppression
était donc déjà là : ce n'est pas une nouveauté.

Comme pour le calendrier, un Sonarr en panne ne cache pas les autres.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.models.service import Service
from app.services.encryption import decrypt_api_key
from app.services.sonarr import SonarrClient
from app.utils.logger import get_logger

logger = get_logger(__name__)

IMPORTED = "downloadFolderImported"
DELETED = "episodeFileDeleted"


def _moment(value: Any) -> datetime | None:
    """Date ISO 8601 de Sonarr (« 2026-12-20T18:03:11Z ») → datetime UTC."""
    try:
        moment = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except (TypeError, ValueError):
        return None
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def arrivals(records: list[dict[str, Any]], service: str) -> list[dict[str, Any]]:
    """Historique d'un Sonarr → épisodes réellement nouveaux et toujours sur le disque.

    Chaque résultat : {service, series_id, season, episode, added}. `series_id`
    est le numéro interne de CE Sonarr, d'où le nom du service à côté.
    """
    events = []
    for record in records or []:
        moment = _moment(record.get("date"))
        if moment and record.get("eventType") in (IMPORTED, DELETED):
            events.append((moment, int(record.get("id") or 0), record))
    # Suppression et import d'un remplacement se suivent de près : à date
    # égale, le numéro de l'événement donne l'ordre
    events.sort(key=lambda event: event[:2])

    first: dict[tuple[Any, Any], tuple[datetime, dict[str, Any]]] = {}
    for moment, _rank, record in events:
        first.setdefault((record.get("seriesId"), record.get("episodeId")), (moment, record))

    found = []
    for moment, record in first.values():
        episode = record.get("episode") or {}
        season, number = episode.get("seasonNumber"), episode.get("episodeNumber")
        if (
            record["eventType"] != IMPORTED
            or not episode.get("hasFile")
            or not isinstance(season, int)
            or not isinstance(number, int)
            or season < 1  # épisodes spéciaux : bonus, making-of…
        ):
            continue
        found.append(
            {
                "service": service,
                "series_id": str(record.get("seriesId") or ""),
                "season": season,
                "episode": number,
                "added": moment,
            }
        )
    return found


async def load(db: AsyncSession, since: datetime) -> list[dict[str, Any]]:
    """Épisodes arrivés depuis `since`, tous Sonarr confondus."""
    stmt = select(Service).where(
        Service.is_enabled == True,  # noqa: E712
        Service.type == "sonarr",
    )
    found: list[dict[str, Any]] = []
    for service in (await db.execute(stmt)).scalars().all():
        try:
            client = SonarrClient(url=service.url, api_key=decrypt_api_key(service.api_key))
            try:
                records = await client.get_history_since(since)
            finally:
                await client.close()
            found.extend(arrivals(records, service.name))
        except Exception as exc:
            logger.warning("Nouveaux épisodes : %s ne répond pas (%s)", service.name, exc)
    return found
