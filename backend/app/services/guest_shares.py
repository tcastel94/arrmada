"""Partages (ADR-024) : un invité = un compte Jellyfin aux droits verrouillés.

ArrMada orchestre, Jellyfin sert la vidéo : rien d'ArrMada n'a besoin d'être
joignable depuis Internet. Le propriétaire publie Jellyfin (et lui seul)
en HTTPS, donne ici son adresse, puis crée des invités.

Analogie infra : ArrMada est le script de provisioning des comptes, Jellyfin
le service exposé. On ne donne jamais à un invité un accès au bastion.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.services import jellyfin
from app.services import jellyfin_users as ju
from app.utils.logger import get_logger

logger = get_logger(__name__)

_HTTPS_REQUIRED = (
    "L'adresse doit commencer par https:// : sans chiffrement, le mot de passe "
    "de tes invités circulerait en clair."
)


class ShareError(Exception):
    """Refus métier, avec le code HTTP à rendre et un message prêt à afficher."""

    def __init__(self, status: int, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.message = message


# ── Adresse publique de Jellyfin ────────────────────────────────
# Rangée dans DATA_DIR/shares.json, comme les choix d'équipement
# (modules.json) : un réglage de l'installation, pas une donnée métier.


def _store() -> Path:
    return Path(settings.DATA_DIR) / "shares.json"


def get_public_url() -> str | None:
    """Adresse de Jellyfin depuis Internet, ou `None` si jamais saisie."""
    try:
        data = json.loads(_store().read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    url = data.get("public_url") if isinstance(data, dict) else None
    return url if isinstance(url, str) and url else None


def set_public_url(url: str | None) -> str | None:
    """Enregistre l'adresse (https obligatoire) ; `None` ou vide l'efface."""
    cleaned = (url or "").strip().rstrip("/")
    if cleaned:
        parts = urlsplit(cleaned)
        if parts.scheme != "https" or not parts.hostname:
            raise ShareError(422, _HTTPS_REQUIRED)
    path = _store()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps({"public_url": cleaned or None}, indent=2), encoding="utf-8")
    os.replace(tmp, path)  # écriture atomique : jamais de fichier à moitié écrit
    return cleaned or None


async def _local(db: AsyncSession) -> tuple[str, str]:
    """(adresse, clé) du Jellyfin de la maison, ou refus s'il n'est pas déclaré."""
    config = await jellyfin.get_config(db)
    if config is None:
        raise ShareError(409, "Jellyfin n'est pas configuré : ajoute-le dans Réglages › Services.")
    return config


async def test_public_url(db: AsyncSession) -> dict[str, Any]:
    """L'adresse publique mène-t-elle bien à TON Jellyfin ?

    On compare l'identifiant du serveur vu de l'extérieur à celui du Jellyfin
    local. Le test part du serveur ArrMada : sur certaines box (pas de
    « hairpin », ADR-011) il échoue alors que l'adresse marche depuis
    l'extérieur. Un échec est donc un avertissement, jamais un blocage.
    """
    url = get_public_url()
    if not url:
        return {"ok": False, "message": "Aucune adresse enregistrée."}
    try:
        base, key = await _local(db)
        local = await ju.server_info(base, key)
    except (ShareError, ju.JellyfinError) as exc:
        return {"ok": False, "message": exc.message}
    try:
        public = await ju.public_info(url)
    except ju.JellyfinError:
        return {
            "ok": False,
            "message": "Pas de réponse à cette adresse depuis le serveur. Le test part de "
            "chez toi : sur certaines box il échoue alors que l'adresse marche de "
            "l'extérieur. Essaie-la depuis un téléphone en 4G pour en avoir le cœur net.",
        }
    if not public["id"] or public["id"] != local["id"]:
        return {"ok": False, "message": "Cette adresse répond, mais ce n'est pas ton Jellyfin."}
    return {"ok": True, "message": f"Joignable : c'est bien ton Jellyfin ({local['version']})."}
