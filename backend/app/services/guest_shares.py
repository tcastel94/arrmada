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
import re
import secrets
import unicodedata
from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.models.guest_share import GuestShare
from app.services import jellyfin
from app.services import jellyfin_users as ju
from app.utils.logger import get_logger

logger = get_logger(__name__)

MAX_GUESTS = 10
DEFAULT_BITRATE = 8_000_000
DEFAULT_SESSIONS = 2
MIN_BITRATE, MAX_BITRATE = 1_000_000, 100_000_000
MIN_SESSIONS, MAX_SESSIONS = 1, 6
MAX_NAME = 40
# Périmètres possibles d'un invité : tout, des bibliothèques entières, ou une
# sélection de films et de séries (exclusifs : un seul à la fois).
SCOPES = ("all", "libraries", "titles")
MAX_TITLES = 500
MAX_TITLE_LENGTH = 200
_TITLE_TYPES = ("movie", "series")

# Sans i, l, o, 0 ni 1 : rien qui se confonde quand on dicte le mot de passe.
_PASSWORD_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
_USERNAME_MAX = 24
_FALLBACK_USERNAME = "invite"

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


# ── Fonctions pures : mot de passe, identifiant, expiration, droits ──


def generate_password() -> str:
    """16 caractères faciles à dicter, par groupes de 4 (« k7mp-x3rw-9hbd-t4qn »).

    Environ 78 bits d'aléa : très au-delà de ce qu'un attaquant peut essayer,
    d'autant que Jellyfin bloque le compte après 5 échecs.
    """
    chars = [secrets.choice(_PASSWORD_ALPHABET) for _ in range(16)]
    return "-".join("".join(chars[i : i + 4]) for i in range(0, 16, 4))


def slug_username(name: str, taken: set[str]) -> str:
    """Identifiant de connexion tiré du nom : minuscules, sans accent ni espace.

    Un nom sans lettre latine (« 🎬 », « 日本 ») donne « invite ». Si
    l'identifiant existe déjà dans Jellyfin (casse ignorée), on le suffixe.
    """
    ascii_name = unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode()
    base = re.sub(r"[^a-z0-9]", "", ascii_name.lower())[:_USERNAME_MAX] or _FALLBACK_USERNAME
    used = {t.lower() for t in taken}
    candidate, n = base, 1
    while candidate in used:
        n += 1
        candidate = f"{base}{n}"
    return candidate


def _aware(value: datetime | None) -> datetime | None:
    """SQLite relit les dates sans fuseau, PostgreSQL avec : sans fuseau = UTC."""
    if value is None:
        return None
    return value if value.tzinfo else value.replace(tzinfo=UTC)


def is_expired(share: GuestShare, now: datetime | None = None) -> bool:
    expires = _aware(share.expires_at)
    return expires is not None and expires <= (now or datetime.now(UTC))


def share_scope(share: GuestShare) -> str:
    """Périmètre de l'invité. Les lignes créées avant la colonne `scope` n'en
    ont pas : on le déduit de leurs bibliothèques, comme avant."""
    if share.scope in SCOPES:
        return str(share.scope)
    return "libraries" if share.libraries else "all"


def share_tag(share: GuestShare) -> str:
    """L'étiquette Jellyfin propre à cet invité, posée sur ses films et séries.

    Bâtie sur l'identifiant du compte Jellyfin (unique à vie) et non sur le
    numéro de ligne : SQLite réutilise un numéro libéré, et un nouvel invité
    hériterait des étiquettes oubliées d'un ancien.
    """
    return f"arrmada-invite-{share.jellyfin_user_id}"


def guest_policy(share: GuestShare, known_library_ids: set[str]) -> dict[str, Any]:
    """LA règle des droits d'un invité, appliquée à chaque création ou modification.

    Tout ce qui n'est pas « regarder » est fermé. Une bibliothèque partagée
    puis retirée de Jellyfin disparaît de la liste, sans jamais faire retomber
    l'invité sur « toute la médiathèque » : mieux vaut un invité qui ne voit
    plus rien qu'un invité qui voit tout.

    En mode « sélection de titres », l'invité a accès à tous les dossiers mais
    Jellyfin ne lui montre que ce qui porte SON étiquette (`AllowedTags`).
    L'étiquette est exigée même si la sélection est vide : il ne voit alors
    rien, jamais tout. `AllowedTags` est toujours écrit, vide dans les autres
    modes, pour qu'un changement de périmètre efface bien la restriction.
    """
    scope = share_scope(share)
    wanted = list(share.libraries or []) if scope == "libraries" else []
    return {
        # Fermé
        "IsAdministrator": False,
        "EnableContentDeletion": False,
        "EnableContentDeletionFromFolders": [],
        "EnableContentDownloading": False,
        "EnableMediaConversion": False,
        "EnableLiveTvManagement": False,
        "EnableLiveTvAccess": False,
        "EnableRemoteControlOfOtherUsers": False,
        "EnableSharedDeviceControl": False,
        "EnableCollectionManagement": False,
        "EnableSubtitleManagement": False,
        "EnableLyricManagement": False,
        "EnablePublicSharing": False,
        "SyncPlayAccess": "None",
        "EnableAllChannels": False,
        "EnabledChannels": [],
        "EnableSyncTranscoding": False,
        # Ouvert : regarder, y compris en version convertie (débit plafonné)
        "EnableRemoteAccess": True,
        "EnableMediaPlayback": True,
        "EnableAudioPlaybackTranscoding": True,
        "EnableVideoPlaybackTranscoding": True,
        "EnablePlaybackRemuxing": True,
        "IsHidden": True,  # absent de l'écran de connexion de Jellyfin
        # Périmètre
        "EnableAllFolders": scope != "libraries",
        "EnabledFolders": [lib for lib in wanted if lib in known_library_ids],
        "AllowedTags": [share_tag(share)] if scope == "titles" else [],
        # Garde-fous
        "RemoteClientBitrateLimit": share.max_bitrate,
        "MaxActiveSessions": share.max_sessions,
        "LoginAttemptsBeforeLockout": 5,
        # Coupé : suspendu à la main, arrivé à son terme, ou bloqué par sécurité.
        "IsDisabled": bool(share.disabled) or is_expired(share) or bool(share.blocked_reason),
    }


def invitation_text(url: str, username: str, password: str) -> str:
    """Le message à envoyer à l'invité, prêt à copier."""
    return (
        "Salut ! Pour regarder mes films et séries :\n"
        "1. Installe l'appli « Jellyfin » sur ta TV, ton téléphone ou ta tablette.\n"
        f"2. Serveur : {url}\n"
        f"3. Identifiant : {username}\n"
        f"4. Mot de passe : {password}"
    )


# ── Validation ──────────────────────────────────────────────────


def _int_between(value: Any, low: int, high: int, message: str) -> int:
    if isinstance(value, bool) or not isinstance(value, int) or not low <= value <= high:
        raise ShareError(422, message)
    return value


def _clean(data: dict[str, Any], known_library_ids: set[str]) -> dict[str, Any]:
    """Ne garde que les champs fournis, vérifiés. Un champ absent reste inchangé."""
    out: dict[str, Any] = {}
    if "name" in data:
        name = data["name"].strip() if isinstance(data["name"], str) else ""
        if not name or len(name) > MAX_NAME:
            raise ShareError(422, f"Donne un nom à l'invité ({MAX_NAME} caractères au plus).")
        out["name"] = name
    if "libraries" in data:
        libs = data["libraries"]
        if not isinstance(libs, list) or not all(isinstance(lib, str) for lib in libs):
            raise ShareError(422, "Liste de bibliothèques illisible.")
        if any(lib not in known_library_ids for lib in libs):
            raise ShareError(422, "Une des bibliothèques choisies n'existe pas dans Jellyfin.")
        out["libraries"] = list(dict.fromkeys(libs))  # sans doublon, ordre gardé
    if "max_bitrate" in data:
        out["max_bitrate"] = _int_between(
            data["max_bitrate"], MIN_BITRATE, MAX_BITRATE, "Débit entre 1 et 100 Mb/s."
        )
    if "max_sessions" in data:
        out["max_sessions"] = _int_between(
            data["max_sessions"],
            MIN_SESSIONS,
            MAX_SESSIONS,
            f"Entre {MIN_SESSIONS} et {MAX_SESSIONS} appareils connectés en même temps.",
        )
    if "expires_at" in data:
        raw = data["expires_at"]
        if raw is None or raw == "":
            out["expires_at"] = None
        else:
            try:
                parsed = datetime.fromisoformat(raw.replace("Z", "+00:00"))
            except (AttributeError, ValueError) as exc:
                raise ShareError(422, "Date de fin illisible.") from exc
            # Converti en UTC : SQLite n'enregistre pas le fuseau, il relirait
            # « 23:59 à UTC+5 » comme « 23:59 UTC ».
            out["expires_at"] = _aware(parsed).astimezone(UTC)
    if "disabled" in data:
        if not isinstance(data["disabled"], bool):
            raise ShareError(422, "« Suspendu » doit valoir vrai ou faux.")
        out["disabled"] = data["disabled"]
    if "scope" in data:
        if data["scope"] not in SCOPES:
            raise ShareError(
                422, "Périmètre inconnu : toute la médiathèque, des bibliothèques ou des titres."
            )
        out["scope"] = data["scope"]
    if "titles" in data:
        out["titles"] = _clean_titles(data["titles"])
    return out


def _clean_titles(raw: Any) -> list[dict[str, Any]]:
    """Sélection de titres vérifiée. Un titre n'a pas à exister dans la
    médiathèque : on peut le choisir avant qu'il soit téléchargé."""
    illisible = ShareError(422, "Sélection de titres illisible.")
    if not isinstance(raw, list):
        raise illisible
    if len(raw) > MAX_TITLES:
        raise ShareError(422, f"{MAX_TITLES} titres au plus par invité.")
    out: list[dict[str, Any]] = []
    seen: set[tuple[str, int]] = set()
    for entry in raw:
        if not isinstance(entry, dict):
            raise illisible
        kind, ident, title, year = (entry.get(k) for k in ("type", "id", "title", "year"))
        if kind not in _TITLE_TYPES:
            raise illisible
        if isinstance(ident, bool) or not isinstance(ident, int) or ident <= 0:
            raise illisible
        if not isinstance(title, str) or not title.strip() or len(title) > MAX_TITLE_LENGTH:
            raise illisible
        if year is not None and (isinstance(year, bool) or not isinstance(year, int)):
            raise illisible
        if (kind, ident) in seen:
            raise ShareError(422, f"« {title.strip()} » est deux fois dans la sélection.")
        seen.add((kind, ident))
        out.append({"type": kind, "id": ident, "title": title.strip(), "year": year})
    return out


def _resolve_scope(values: dict[str, Any], scope: str, libraries: list[str]) -> None:
    """Fixe `values["scope"]` à partir de la demande et de l'état actuel.

    Un appel sans `scope` (ancien écran, script) garde le comportement
    d'avant : cocher des bibliothèques restreint, tout décocher rouvre tout.
    Il ne fait en revanche jamais sortir du mode « titres » : ce serait
    élargir l'accès par un simple effet de bord.
    """
    if "scope" not in values and "libraries" in values and scope != "titles":
        values["scope"] = "libraries" if values["libraries"] else "all"
    values.setdefault("scope", scope)
    if values["scope"] == "libraries" and not values.get("libraries", libraries):
        raise ShareError(422, "Coche au moins une bibliothèque.")


def _from_jellyfin(exc: ju.JellyfinError) -> ShareError:
    """Panne (injoignable, erreur) → 502 ; refus à corriger par l'utilisateur → 409."""
    return ShareError(502 if exc.kind in ("unreachable", "http") else 409, exc.message)


# ── Lecture ─────────────────────────────────────────────────────


def _iso(value: datetime | None) -> str | None:
    aware = _aware(value)
    return aware.isoformat() if aware else None


def _state(share: GuestShare, jf_users: dict[str, dict[str, Any]] | None) -> str:
    if jf_users is None:
        return "unknown"  # Jellyfin injoignable : on ne sait pas
    if share.jellyfin_user_id not in jf_users:
        return "missing"  # compte supprimé à la main dans Jellyfin
    if share.disabled:
        return "suspended"
    if is_expired(share):
        return "expired"
    if share.blocked_reason:
        return "blocked"  # coupé par ArrMada : la restriction par titres ne tient pas
    # Coupé dans Jellyfin alors que rien ici ne le demande : Jellyfin l'a bloqué
    # de lui-même après 5 mots de passe faux. Le dire, plutôt qu'afficher « Actif ».
    policy = jf_users[share.jellyfin_user_id].get("Policy") or {}
    return "locked" if policy.get("IsDisabled") else "active"


def _public(share: GuestShare, jf_users: dict[str, dict[str, Any]] | None) -> dict[str, Any]:
    jf_user = (jf_users or {}).get(share.jellyfin_user_id) or {}
    return {
        "id": share.id,
        "name": share.name,
        "username": share.jellyfin_username,
        "libraries": list(share.libraries or []),
        "scope": share_scope(share),
        # `available` : le titre est-il réellement visible de l'invité ? Inconnu ici.
        "titles": [{**t, "available": None} for t in share.titles or []],
        "blocked_reason": share.blocked_reason,
        "max_bitrate": share.max_bitrate,
        "max_sessions": share.max_sessions,
        "expires_at": _iso(share.expires_at),
        "disabled": bool(share.disabled),
        "state": _state(share, jf_users),
        "last_activity": jf_user.get("LastActivityDate"),
        "created_at": _iso(share.created_at),
    }


async def _rows(db: AsyncSession) -> list[GuestShare]:
    result = await db.execute(select(GuestShare).order_by(GuestShare.created_at, GuestShare.id))
    return list(result.scalars().all())


async def overview(db: AsyncSession) -> dict[str, Any]:
    """Tout ce qu'affiche la page Partages. Ne lève pas si Jellyfin est éteint :
    les invités de la base restent listés, avec l'erreur à côté."""
    status: dict[str, Any] = {
        "configured": False,
        "reachable": False,
        "version": None,
        "error": None,
        "known_proxies": None,
    }
    libraries: list[dict[str, str]] = []
    jf_users: dict[str, dict[str, Any]] | None = None
    config = await jellyfin.get_config(db)
    if config is None:
        status["error"] = "Jellyfin n'est pas configuré : ajoute-le dans Réglages › Services."
    else:
        status["configured"] = True
        base, key = config
        try:
            status["version"] = (await ju.server_info(base, key))["version"]
            libraries = await ju.list_libraries(base, key)
            jf_users = {str(u.get("Id")): u for u in await ju.list_users(base, key)}
            status["reachable"] = True
            proxies = await ju.known_proxies(base, key)
            status["known_proxies"] = None if proxies is None else bool(proxies)
        except ju.JellyfinError as exc:
            status["error"] = exc.message
            libraries, jf_users = [], None
    return {
        "public_url": get_public_url(),
        "jellyfin": status,
        "libraries": libraries,
        "max_guests": MAX_GUESTS,
        "defaults": {"max_bitrate": DEFAULT_BITRATE, "max_sessions": DEFAULT_SESSIONS},
        "items": [_public(row, jf_users) for row in await _rows(db)],
    }


# ── Écriture ────────────────────────────────────────────────────


async def create(db: AsyncSession, data: dict[str, Any]) -> dict[str, Any]:
    """Crée le compte Jellyfin verrouillé, puis la ligne. Rend le mot de passe UNE fois."""
    url = get_public_url()
    if not url:
        raise ShareError(
            409, "Renseigne d'abord l'adresse de Jellyfin depuis Internet : sans elle, "
            "ton invité ne saurait pas où se connecter."
        )  # fmt: skip
    count = (await db.execute(select(func.count()).select_from(GuestShare))).scalar() or 0
    if count >= MAX_GUESTS:
        raise ShareError(409, f"{MAX_GUESTS} invités au plus : supprime-en un pour en ajouter.")
    base, key = await _local(db)
    try:
        await ju.server_info(base, key)  # version suffisante, clé valable
        known = {lib["id"] for lib in await ju.list_libraries(base, key)}
        values = _clean({"name": "", **data}, known)
        _resolve_scope(values, "all", [])
        taken = {str(u.get("Name") or "") for u in await ju.list_users(base, key)}
        username = slug_username(values["name"], taken)
        password = generate_password()
        user_id = await ju.create_user(base, key, username, password)
    except ju.JellyfinError as exc:
        raise _from_jellyfin(exc) from exc

    share = GuestShare(
        name=values["name"],
        jellyfin_user_id=user_id,
        jellyfin_username=username,
        libraries=values.get("libraries", []),
        scope=values["scope"],
        titles=values.get("titles", []),
        max_bitrate=values.get("max_bitrate", DEFAULT_BITRATE),
        max_sessions=values.get("max_sessions", DEFAULT_SESSIONS),
        expires_at=values.get("expires_at"),
        disabled=values.get("disabled", False),
        created_at=datetime.now(UTC),
    )
    try:
        await ju.set_policy(base, key, user_id, guest_policy(share, known))
        db.add(share)
        await db.commit()
        await db.refresh(share)
    except BaseException as exc:
        # Compensation : un compte créé sans droits verrouillés ou sans ligne
        # en base serait un compte orphelin, actif et invisible d'ici.
        try:
            await ju.delete_user(base, key, user_id)
        except ju.JellyfinError:
            logger.error(
                "Partages : compte Jellyfin « %s » créé mais ni verrouillé ni supprimé : "
                "supprime-le à la main dans Jellyfin",
                username,
            )
        if isinstance(exc, ju.JellyfinError):
            raise _from_jellyfin(exc) from exc
        raise
    logger.info("Partages : invité « %s » créé (compte Jellyfin %s)", share.name, username)
    return {
        "share": _public(share, {user_id: {}}),
        "password": password,
        "invitation": invitation_text(url, username, password),
    }


async def update(db: AsyncSession, share_id: int, data: dict[str, Any]) -> dict[str, Any] | None:
    """Modifie l'invité et réapplique la règle des droits dans Jellyfin."""
    share = await db.get(GuestShare, share_id)
    if share is None:
        return None
    base, key = await _local(db)
    try:
        known = {lib["id"] for lib in await ju.list_libraries(base, key)}
        values = _clean(data, known)
        _resolve_scope(values, share_scope(share), list(share.libraries or []))
        for field, value in values.items():
            setattr(share, field, value)
        # Jellyfin d'abord : si le compte n'existe plus, rien n'est enregistré.
        await ju.set_policy(base, key, share.jellyfin_user_id, guest_policy(share, known))
    except (ShareError, ju.JellyfinError) as exc:
        await db.rollback()
        if isinstance(exc, ju.JellyfinError):
            raise _from_jellyfin(exc) from exc
        raise
    await db.commit()
    await db.refresh(share)
    return _public(share, {share.jellyfin_user_id: {}})


async def reset_password(db: AsyncSession, share_id: int) -> dict[str, Any] | None:
    """Nouveau mot de passe, rendu une seule fois (l'ancien ne marche plus)."""
    share = await db.get(GuestShare, share_id)
    if share is None:
        return None
    base, key = await _local(db)
    password = generate_password()
    try:
        await ju.set_password(base, key, share.jellyfin_user_id, password)
    except ju.JellyfinError as exc:
        raise _from_jellyfin(exc) from exc
    url = get_public_url() or "(adresse de Jellyfin à renseigner)"
    return {
        "password": password,
        "invitation": invitation_text(url, share.jellyfin_username, password),
    }


async def delete(db: AsyncSession, share_id: int) -> bool:
    """Supprime le compte Jellyfin PUIS la ligne.

    Si Jellyfin ne répond pas, on garde la ligne : sinon le compte resterait
    actif sans plus apparaître ici. Un compte déjà supprimé à la main dans
    Jellyfin n'empêche rien.
    """
    share = await db.get(GuestShare, share_id)
    if share is None:
        return False
    base, key = await _local(db)
    try:
        await ju.delete_user(base, key, share.jellyfin_user_id)
    except ju.JellyfinError as exc:
        raise _from_jellyfin(exc) from exc
    await db.delete(share)
    await db.commit()
    return True


# ── Expiration ──────────────────────────────────────────────────


async def enforce_expiry(db: AsyncSession) -> int:
    """Coupe dans Jellyfin les invités dont la date de fin est passée.

    Appelée toutes les 15 minutes (tasks/guest_shares_task.py). Rend le nombre
    de comptes coupés à cette passe. Ne lève jamais : Jellyfin éteint ou compte
    supprimé à la main, on réessaiera à la passe suivante. Sans invité expiré,
    Jellyfin n'est même pas interrogé.
    """
    expired = [row for row in await _rows(db) if not row.disabled and is_expired(row)]
    if not expired:
        return 0
    config = await jellyfin.get_config(db)
    if config is None:
        return 0
    base, key = config
    try:
        jf_users = {str(u.get("Id")): u for u in await ju.list_users(base, key)}
    except ju.JellyfinError as exc:
        logger.warning("Partages : expiration reportée (%s)", exc.message)
        return 0
    cut = 0
    for share in expired:
        jf_user = jf_users.get(share.jellyfin_user_id)
        if jf_user is None or (jf_user.get("Policy") or {}).get("IsDisabled"):
            continue  # compte absent, ou déjà coupé : rien à écrire
        try:
            await ju.set_policy(base, key, share.jellyfin_user_id, {"IsDisabled": True})
        except ju.JellyfinError as exc:
            logger.warning("Partages : « %s » pas encore coupé (%s)", share.name, exc.message)
            continue
        cut += 1
        logger.info("Partages : accès de « %s » arrivé à son terme, compte coupé", share.name)
    return cut
