"""SQLAlchemy models — central registry."""

from sqlalchemy.orm import DeclarativeBase


class Base(DeclarativeBase):
    """Declarative base for all models."""

    pass


# Import all models so they register with Base.metadata
from app.models.activity import ActivityEvent  # noqa: E402, F401
from app.models.analytics import AnalyticsSnapshot  # noqa: E402, F401
from app.models.artwork import MediaArtwork  # noqa: E402, F401
from app.models.cast import CastDevice  # noqa: E402, F401
from app.models.device import Device  # noqa: E402, F401
from app.models.duplicate import DuplicateGroup  # noqa: E402, F401
from app.models.family_profile import FamilyProfile  # noqa: E402, F401
from app.models.guest_share import GuestShare, TitleList  # noqa: E402, F401
from app.models.local_series import LocalSeries  # noqa: E402, F401
from app.models.media import MediaItem  # noqa: E402, F401
from app.models.movie_rating import MovieRating  # noqa: E402, F401
from app.models.notification import Notification  # noqa: E402, F401
from app.models.profile_override import ProfileOverride  # noqa: E402, F401
from app.models.recommendation import Recommendation  # noqa: E402, F401
from app.models.request import MediaRequest  # noqa: E402, F401
from app.models.saga_order import SagaOrder  # noqa: E402, F401
from app.models.service import HealthEvent, Service  # noqa: E402, F401
from app.models.subtitle_search import SubtitleSearch  # noqa: E402, F401
from app.models.track_preference import TrackPreference  # noqa: E402, F401
from app.models.trakt_account import TraktAccount  # noqa: E402, F401
from app.models.translation import MediaTranslation  # noqa: E402, F401
from app.models.tv_request import TvRequest  # noqa: E402, F401
from app.models.video_root import VideoRoot  # noqa: E402, F401
from app.models.watch_state import WatchState  # noqa: E402, F401
from app.models.watchlist import WatchlistItem  # noqa: E402, F401

__all__ = [
    "Base",
    "Service",
    "HealthEvent",
    "MediaItem",
    "MediaRequest",
    "Recommendation",
    "AnalyticsSnapshot",
    "DuplicateGroup",
    "Notification",
    "ProfileOverride",
    "ActivityEvent",
    "CastDevice",
    "Device",
    "WatchState",
    "MediaArtwork",
    "MediaTranslation",
    "TvRequest",
    "TrackPreference",
    "FamilyProfile",
    "GuestShare",
    "VideoRoot",
    "LocalSeries",
    "SubtitleSearch",
]
