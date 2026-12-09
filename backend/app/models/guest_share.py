"""Invités (ADR-024) : un proche qui regarde la médiathèque depuis chez lui.

Chaque ligne correspond à UN compte Jellyfin créé par ArrMada, aux droits
verrouillés. ArrMada ne touche qu'aux comptes listés ici : jamais à ceux
créés à la main dans Jellyfin. Le mot de passe n'est pas dans cette table :
il est montré une fois à la création, puis oublié.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import JSON, DateTime, String, false
from sqlalchemy.orm import Mapped, mapped_column

from app.models import Base


class GuestShare(Base):
    __tablename__ = "guest_shares"

    id: Mapped[int] = mapped_column(primary_key=True)
    # Nom affiché dans ArrMada (« Mamie ») ; l'identifiant de connexion ne change pas avec lui
    name: Mapped[str] = mapped_column(String(40))
    jellyfin_user_id: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    jellyfin_username: Mapped[str] = mapped_column(String(64))
    # Identifiants des bibliothèques Jellyfin visibles ; liste vide : toute la médiathèque
    libraries: Mapped[list] = mapped_column(JSON, default=list)
    # Débit maximum hors de la maison, en bit/s
    max_bitrate: Mapped[int] = mapped_column(default=8_000_000, server_default="8000000")
    # Appareils connectés en même temps (pas « lectures » : Jellyfin compte les connexions)
    max_sessions: Mapped[int] = mapped_column(default=2, server_default="2")
    # Fin de l'accès, facultative. L'expiration se déduit de cette date…
    expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # … alors que `disabled` ne note que la suspension décidée à la main.
    disabled: Mapped[bool] = mapped_column(default=False, server_default=false())
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    # Périmètre : « all » (tout), « libraries » (bibliothèques ci-dessus) ou
    # « titles » (sélection ci-dessous). Vide sur les lignes d'avant cette
    # colonne : déduit alors de `libraries` (voir guest_shares.share_scope).
    scope: Mapped[str | None] = mapped_column(String(20), nullable=True)
    # Sélection de titres : [{"type": "movie"|"series", "id": TMDB ou TVDB,
    # "title", "year"}]. Gardée même hors mode « titles », pour y revenir.
    titles: Mapped[list | None] = mapped_column(JSON, nullable=True)
    # Renseigné quand ArrMada a coupé le compte de lui-même : Jellyfin lui
    # montrait plus de titres que sa sélection.
    blocked_reason: Mapped[str | None] = mapped_column(String(300), nullable=True)

    # Listes de titres auxquelles l'invité est abonné (identifiants de
    # `title_lists`). Il voit ses titres propres PLUS ceux de ses listes.
    lists: Mapped[list | None] = mapped_column(JSON, nullable=True)

    def __repr__(self) -> str:
        return f"<GuestShare {self.id} {self.jellyfin_username}>"


class TitleList(Base):
    """Liste de titres réutilisable (« Dessins animés ») : modifiée une fois,
    elle vaut pour tous les invités abonnés. Analogie infra : un groupe, là où
    `GuestShare.titles` sont les droits propres d'un utilisateur."""

    __tablename__ = "title_lists"

    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(40))
    # Même format que `GuestShare.titles`
    titles: Mapped[list] = mapped_column(JSON, default=list)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))

    def __repr__(self) -> str:
        return f"<TitleList {self.id} {self.name}>"
