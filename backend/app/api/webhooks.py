"""Webhooks API — receive events from Sonarr, Radarr, Bazarr, etc.

Configure in each *arr service:
  Settings → Connect → Webhook
  URL: http://<arrmada-ip>:3420/api/webhooks/sonarr  (or /radarr, /bazarr)
  Method: POST
  Events: On Grab, On Import, On Upgrade, On Health Issue, On Rename

This endpoint:
  1. Invalidates relevant cache entries
  2. Publishes SSE events for real-time frontend updates
  3. Creates in-app notifications for important events
"""

from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Request
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.utils.cache import cache
from app.utils.event_bus import event_bus
from app.utils.logger import get_logger

logger = get_logger(__name__)

router = APIRouter(
    prefix="/api/webhooks",
    tags=["webhooks"],
    # No auth — webhooks come from internal services
)


def _quality_name(file: Any) -> str:
    """Nom de la qualité d'un fichier (« Remux-2160p »…), quel que soit le format.

    Les webhooks Radarr/Sonarr envoient une simple chaîne
    (`"movieFile": {"quality": "Remux-2160p"}`), alors que l'API REST des
    *arr renvoie un objet imbriqué (`{"quality": {"quality": {"name": …}}}`).
    On accepte les deux : avant ce correctif, la chaîne faisait planter le
    webhook (HTTP 500) et l'import n'était ni notifié ni publié en temps réel.
    """
    if not isinstance(file, dict):
        return ""
    quality = file.get("quality")
    if isinstance(quality, str):
        return quality
    if isinstance(quality, dict):
        inner = quality.get("quality")
        if isinstance(inner, dict):
            return str(inner.get("name") or "")
        return str(quality.get("name") or "")
    return ""


def _episode_label(episodes: Any) -> str:
    """« S02E10 » du premier épisode, ou "" si les numéros manquent."""
    first = episodes[0] if isinstance(episodes, list) and episodes else None
    if not isinstance(first, dict):
        return ""
    season, number = first.get("seasonNumber"), first.get("episodeNumber")
    if isinstance(season, int) and isinstance(number, int):
        return f"S{season:02d}E{number:02d}"
    return ""


def _poster_from(obj: Any) -> str:
    """Affiche (TMDB / TheTVDB) parmi les images du webhook, sinon "".

    Radarr 5 et Sonarr 4 envoient `images: [{coverType, url, remoteUrl}]`.
    Seule une adresse complète (`remoteUrl`) sert à la TV : `url` est un
    chemin local du *arr, inaccessible depuis Kodi.
    """
    for img in (obj.get("images") if isinstance(obj, dict) else None) or []:
        if isinstance(img, dict) and (img.get("coverType") or "").lower() == "poster":
            url = img.get("remoteUrl") or img.get("url") or ""
            if url.startswith(("http://", "https://")):
                return url
    return ""


async def _poster_from_library(db: AsyncSession, media_type: str | None, obj: Any) -> str:
    """Affiche connue de la médiathèque ArrMada (webhook sans images).

    Identifiant comme dans la médiathèque : TMDB pour un film, TVDB pour une
    série (Sonarr) ; à défaut, le titre.
    """
    if not media_type or not isinstance(obj, dict):
        return ""
    from app.services.media_aggregator import find_artwork

    ref = obj.get("tmdbId") if media_type == "movie" else obj.get("tvdbId")
    return (await find_artwork(db, media_type, tmdb_id=ref, title=obj.get("title")))["poster"]


def _size_bytes(payload: dict[str, Any]) -> int:
    """Taille de la release (Grab) ou du fichier importé (Download), 0 si inconnue."""
    for key in ("release", "movieFile", "episodeFile"):
        part = payload.get(key)
        if isinstance(part, dict) and isinstance(part.get("size"), int | float):
            return int(part["size"])
    return 0


async def _handle_arr_webhook(
    service_type: str,
    payload: dict[str, Any],
    db: AsyncSession,
) -> dict[str, str]:
    """Process a webhook from a *arr service."""
    event_type = payload.get("eventType", "unknown")
    title = "Unknown"

    # Extract title based on event structure
    if "movie" in payload:
        title = payload["movie"].get("title", "Unknown movie")
    elif "series" in payload:
        title = payload["series"].get("title", "Unknown series")
        label = _episode_label(payload.get("episodes"))
        if label:
            title += f" {label}"
    elif "message" in payload:
        title = payload["message"]

    quality = _quality_name(payload.get("movieFile") or payload.get("episodeFile"))

    logger.info("[Webhook] %s → %s: %s (%s)", service_type, event_type, title, quality or "n/a")

    # Persist meaningful events to the activity timeline (imports, adds, deletes).
    # Grabs & failures are intentionally left to the merged *arr history to avoid
    # duplicating rows already surfaced there.
    _obj = payload.get("movie") or payload.get("series") or {}
    _media_type = "movie" if "movie" in payload else ("series" if "series" in payload else None)
    _wh_map: dict[str, tuple[str, str, str]] = {
        "Download": ("download", "imported", "ok"),
        "MovieAdded": ("library", "add", "ok"),
        "SeriesAdd": ("library", "add", "ok"),
        "MovieDelete": ("library", "delete", "ok"),
        "EpisodeFileDelete": ("library", "delete", "ok"),
        "MovieFileDelete": ("library", "delete", "ok"),
    }
    if event_type in _wh_map:
        _cat, _act, _st = _wh_map[event_type]
        from app.services.activity_log import log_event

        await log_event(
            category=_cat,
            action=_act,
            status=_st,
            source=service_type,
            media_type=_media_type,
            media_id=_obj.get("id"),
            tmdb_id=_obj.get("tmdbId"),
            title=title,
            subtitle=quality or None,
        )

    # Invalidate caches based on event type
    if event_type in (
        "Download",
        "Grab",
        "MovieAdded",
        "SeriesAdd",
        "EpisodeFileDelete",
        "MovieDelete",
    ):
        cache.invalidate_pattern("media:*")
        cache.invalidate_pattern("dashboard_stats")
        cache.invalidate_pattern("search:*")
        cache.invalidate_pattern("duplicates")
        cache.invalidate_pattern("recommendations")
        cache.invalidate_pattern("analytics:*")
        cache.invalidate_pattern("calendar:*")
        cache.invalidate("ambient:episodes")  # « Nouveaux épisodes » de l'écran d'appoint
        cache.invalidate_pattern("quality_upgrade:*")

    elif event_type in ("Health", "HealthRestored"):
        cache.invalidate_pattern("health:*")

    elif event_type == "Rename":
        cache.invalidate_pattern("media:*")

    # Publish SSE event
    sse_type_map = {
        "Grab": "download_grab",
        "Download": "new_import",
        "MovieAdded": "new_import",
        "SeriesAdd": "new_import",
        "Rename": "media_renamed",
        "Health": "health_alert",
        "HealthRestored": "health_restored",
        "EpisodeFileDelete": "media_deleted",
        "MovieDelete": "media_deleted",
        "MovieFileDelete": "media_deleted",
        "Test": "webhook_test",
        # Import bloqué (échantillon, mauvais fichier…) : à régler dans le *arr
        "ManualInteractionRequired": "import_blocked",
    }
    sse_event_type = sse_type_map.get(event_type, f"{service_type}_{event_type.lower()}")

    # Données enrichies pour les notifications de la TV (ADR-003, phase 3) :
    # affiche, épisode, mise à niveau, taille.
    episodes = payload.get("episodes")
    first_episode = episodes[0] if isinstance(episodes, list) and episodes else {}
    poster = _poster_from(_obj) or await _poster_from_library(db, _media_type, _obj)
    release = payload.get("release") if isinstance(payload.get("release"), dict) else {}
    await event_bus.publish(
        sse_event_type,
        {
            "service": service_type,
            "event": event_type,
            "title": title,
            "quality": quality or str(release.get("quality") or ""),
            "source": payload.get("downloadClient", ""),
            "media_type": _media_type or "",
            "year": _obj.get("year"),
            "poster": poster,
            "episode_title": (
                str(first_episode.get("title") or "") if isinstance(first_episode, dict) else ""
            ),
            "upgrade": bool(payload.get("isUpgrade")),
            "size": _size_bytes(payload),
        },
    )

    # Also publish cache_invalidated so frontend knows to refetch
    await event_bus.publish(
        "cache_invalidated",
        {
            "source": service_type,
            "event": event_type,
            "patterns": ["media", "dashboard"],
        },
    )

    # Bibliothèque Radarr changée (film ajouté, téléchargé, supprimé) : les
    # sagas relisent Radarr au prochain appel (cache de 5 min vidé)
    if service_type == "radarr":
        from app.services import sagas

        sagas.forget()

    # Nouveau film d'une saga suivie (Radarr l'a ajouté seul) : notification
    if event_type == "MovieAdded" and service_type == "radarr" and _obj.get("id"):
        from app.services import sagas

        try:
            await sagas.notify_new_film(db, int(_obj["id"]))
        except Exception as exc:  # jamais d'échec du webhook pour une notification
            logger.info("Sagas : notification impossible (%s)", exc)

    # Titre ajouté hors d'ArrMada (Radarr seul, Jellyseerr, saga suivie…) :
    # règle « genre → version » appliquée après coup, en tâche de fond pour
    # répondre tout de suite à Radarr/Sonarr. Les titres ajoutés par ArrMada
    # sont reconnus et laissés tels quels (déjà traités à l'ajout).
    if event_type in ("MovieAdded", "SeriesAdd") and _obj.get("id") and _media_type:
        from app.services import version_rules

        try:
            version_rules.schedule_on_added(_media_type, int(_obj["id"]))
        except Exception as exc:  # jamais d'échec du webhook pour une règle
            logger.info("Règle de version après ajout non lancée : %s", exc)

    # Demande lancée depuis la TV : priorité SABnzbd posée dans la seconde
    if event_type == "Grab" and service_type in ("radarr", "sonarr"):
        from app.services import tv_priority

        await tv_priority.on_grab(service_type, payload)

    # Demande TV importée : sous-titres tout de suite, puis « Prêt à regarder » (lot 4)
    if event_type == "Download" and service_type in ("radarr", "sonarr"):
        from app.services import tv_subtitles

        try:
            await tv_subtitles.on_import(service_type, payload)
        except Exception as exc:  # jamais au point de faire échouer le webhook
            logger.warning("[Webhook] suivi de la demande TV impossible : %s", exc)

    # Create in-app notification for important events
    if event_type == "Download":
        try:
            from app.services.notification_service import create_notification

            await create_notification(
                db,
                type="new_import",
                title=f"{'🎬' if service_type == 'radarr' else '📺'} {title}",
                message=f"Importé via {service_type.capitalize()}"
                + (f" en {quality}" if quality else ""),
                severity="info",
                service_name=service_type,
            )
        except Exception:
            pass

        # Auto-refresh Kodi so the new import shows up without a manual sync.
        if service_type in ("radarr", "sonarr"):
            try:
                from app.services.kodi import sync_kodi

                result = await sync_kodi(db)
                cache.invalidate("kodi:watched")
                if result.get("success"):
                    logger.info("[Webhook] Triggered Kodi scan after %s import", service_type)
            except Exception as exc:
                logger.debug("[Webhook] Kodi auto-scan skipped: %s", exc)

    elif event_type == "Health":
        try:
            from app.services.notification_service import create_notification

            await create_notification(
                db,
                type="health_issue",
                title=f"⚠️ {service_type.capitalize()} — Problème de santé",
                message=title,
                severity="warning",
                service_name=service_type,
            )
        except Exception:
            pass

    return {"status": "ok", "event": event_type, "service": service_type}


@router.post("/sonarr")
async def sonarr_webhook(request: Request, db: AsyncSession = Depends(get_db)):
    """Receive webhook events from Sonarr."""
    payload = await request.json()
    return await _handle_arr_webhook("sonarr", payload, db)


@router.post("/radarr")
async def radarr_webhook(request: Request, db: AsyncSession = Depends(get_db)):
    """Receive webhook events from Radarr."""
    payload = await request.json()
    return await _handle_arr_webhook("radarr", payload, db)


@router.post("/bazarr")
async def bazarr_webhook(request: Request, db: AsyncSession = Depends(get_db)):
    """Receive webhook events from Bazarr."""
    payload = await request.json()
    event_type = payload.get("eventType", "subtitle_download")

    cache.invalidate_pattern("media:*")

    await event_bus.publish(
        "subtitle_update",
        {
            "service": "bazarr",
            "event": event_type,
            "title": payload.get("title", "Unknown"),
            "language": payload.get("language", ""),
        },
    )

    return {"status": "ok", "event": event_type, "service": "bazarr"}


@router.post("/sabnzbd")
async def sabnzbd_webhook(request: Request):
    """Receive webhook events from SABnzbd."""
    payload = await request.json()

    cache.invalidate_pattern("downloads:*")

    await event_bus.publish(
        "download_update",
        {
            "service": "sabnzbd",
            "title": payload.get("name", "Unknown"),
            "status": payload.get("status", "unknown"),
        },
    )

    return {"status": "ok", "service": "sabnzbd"}


@router.post("/test")
async def test_webhook(request: Request):
    """Test webhook — sends a test SSE event."""
    await event_bus.publish(
        "webhook_test",
        {
            "message": "Webhook test successful!",
            "clients": event_bus.client_count,
        },
    )
    return {"status": "ok", "clients": event_bus.client_count}
