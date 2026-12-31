"""Main API router — aggregates all sub-routers."""

from __future__ import annotations

from fastapi import APIRouter

from app.api.activity import router as activity_router
from app.api.activity_timeline import router as activity_timeline_router
from app.api.ai_actions import router as ai_actions_router
from app.api.ai_journal import router as ai_journal_router
from app.api.ai_search import router as ai_search_router
from app.api.ambient import router as ambient_router
from app.api.analytics import router as analytics_router
from app.api.android import router as android_router
from app.api.artwork import files_router as artwork_files_router
from app.api.artwork import router as artwork_router
from app.api.auth import router as auth_router
from app.api.calendar import router as calendar_router
from app.api.cameras import router as cameras_router
from app.api.cast import public_router as cast_public_router
from app.api.cast import router as cast_router
from app.api.cleanup import router as cleanup_router
from app.api.copilot import activity_router as copilot_activity_router
from app.api.copilot import router as copilot_router
from app.api.dashboard import router as dashboard_router
from app.api.devices import public_router as devices_public_router
from app.api.devices import router as devices_router
from app.api.downloads import router as downloads_router
from app.api.duplicates import router as duplicates_router

# New feature routers
from app.api.events import router as events_router
from app.api.files import router as files_router
from app.api.kodi import router as kodi_router
from app.api.kodi_repo import router as kodi_repo_router
from app.api.links import router as links_router
from app.api.local_series import router as local_series_router
from app.api.media import router as media_router
from app.api.media_version import router as media_version_router
from app.api.music import router as music_router
from app.api.notifications import router as notifications_router
from app.api.profile_overrides import router as profile_overrides_router
from app.api.profiles import router as profiles_router
from app.api.prowlarr_stats import router as prowlarr_stats_router
from app.api.quality import router as quality_router
from app.api.recommendations import router as recommendations_router
from app.api.remux import router as remux_router
from app.api.requests import router as requests_router
from app.api.sabnzbd_config import router as sabnzbd_config_router
from app.api.sagas import router as sagas_router
from app.api.search import router as search_router
from app.api.services import router as services_router
from app.api.settings import router as settings_router
from app.api.setup import router as setup_router
from app.api.shares import router as shares_router
from app.api.stack import router as stack_router
from app.api.subtitles import router as subtitles_router
from app.api.system import router as system_router
from app.api.trakt import router as trakt_router
from app.api.trash_guides import router as trash_guides_router
from app.api.tv import router as tv_router
from app.api.videos import router as videos_router
from app.api.watchlist import router as watchlist_router
from app.api.webhooks import router as webhooks_router
from app.api.yamaha import router as yamaha_router

# Main router that includes all sub-routers
api_router = APIRouter()

# Public routes (no auth required)
api_router.include_router(auth_router)
api_router.include_router(setup_router)
api_router.include_router(webhooks_router)  # Webhooks are unauthenticated (from internal services)
api_router.include_router(devices_public_router)  # Appairage des TV (réseau local seulement)
api_router.include_router(kodi_repo_router)  # Dépôt Kodi /kodi/repo (réseau local seulement)
api_router.include_router(artwork_files_router)  # Images des dossiers (adresse signée, LAN)

# Protected routes
api_router.include_router(services_router)
api_router.include_router(dashboard_router)
api_router.include_router(media_router)
api_router.include_router(media_version_router)  # Version audio & qualité par titre
api_router.include_router(artwork_router)  # Logos, disques… (fanart.tv / TMDB)
api_router.include_router(downloads_router)
api_router.include_router(analytics_router)
api_router.include_router(duplicates_router)
api_router.include_router(search_router)
api_router.include_router(requests_router)
api_router.include_router(settings_router)
api_router.include_router(stack_router)
api_router.include_router(recommendations_router)
api_router.include_router(files_router)
api_router.include_router(trash_guides_router)
api_router.include_router(notifications_router)
api_router.include_router(profile_overrides_router)
api_router.include_router(sabnzbd_config_router)
api_router.include_router(activity_router)
api_router.include_router(kodi_router)
api_router.include_router(yamaha_router)
api_router.include_router(activity_timeline_router)
api_router.include_router(cast_router)
api_router.include_router(cast_public_router)  # liens signés lus par VLC (Apple TV)
api_router.include_router(devices_router)
api_router.include_router(links_router)  # QR codes TV → web app (ADR-003 § 7)
api_router.include_router(ambient_router)  # Écran d'appoint du salon (tablette)
api_router.include_router(tv_router)  # Lecture dans l'appli Android native (ADR-007)
api_router.include_router(profiles_router)  # Profils famille (ADR-008)
api_router.include_router(watchlist_router)  # Liste « À voir » par profil

# New feature routes
api_router.include_router(events_router)
api_router.include_router(calendar_router)
api_router.include_router(system_router)
api_router.include_router(prowlarr_stats_router)
api_router.include_router(quality_router)
api_router.include_router(remux_router)  # Santé › Remux à alléger (ADR-021)
api_router.include_router(cleanup_router)
api_router.include_router(ai_search_router)
api_router.include_router(copilot_router)  # Copilote : IA avec outils en lecture (ADR-017)
api_router.include_router(copilot_activity_router)  # Son état seul, pour un afficheur appairé
api_router.include_router(ai_journal_router)  # Journal de l'agent IA : quoi, pourquoi, annuler
api_router.include_router(subtitles_router)
api_router.include_router(cameras_router)  # Caméras Eufy : pop-up sur la TV
api_router.include_router(android_router)  # Mises à jour de l'appli Android (ADR-009)
# Séries maison avant l'écran Vidéos : /api/videos/series/… ne doit pas tomber sur une autre route
api_router.include_router(local_series_router)  # Séries maison (Naruto Kai, One Pace…)
api_router.include_router(videos_router)  # Écran « Vidéos » : dossiers hors médiathèque
api_router.include_router(
    music_router
)  # Musique : Lidarr (bibliothèque, demandes), Jellyfin (écoute)
api_router.include_router(sagas_router)  # Sagas de films : collections Radarr (TMDB)
api_router.include_router(ai_actions_router)  # Assistant IA qui agit (ADR-018)
api_router.include_router(trakt_router)  # Trakt : notes et lecture en direct (ADR-022)
api_router.include_router(shares_router)  # Partages : invités Jellyfin (ADR-024)
