"""Partages (ADR-024) : un invité = un compte Jellyfin aux droits verrouillés.

ArrMada orchestre, Jellyfin sert la vidéo : rien d'ArrMada n'a besoin d'être
joignable depuis Internet. Le propriétaire publie Jellyfin (et lui seul)
en HTTPS, donne ici son adresse, puis crée des invités.

Analogie infra : ArrMada est le script de provisioning des comptes, Jellyfin
le service exposé. On ne donne jamais à un invité un accès au bastion.
"""

from __future__ import annotations

import contextlib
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
from app.models.guest_share import GuestShare, TitleList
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
MAX_LISTS = 20  # listes de titres réutilisables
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
    if "lists" in data:
        ids = data["lists"]
        valid = isinstance(ids, list) and all(
            isinstance(i, int) and not isinstance(i, bool) for i in ids
        )
        if not valid or len(set(ids)) != len(ids):
            raise ShareError(422, "Listes de titres illisibles.")
        out["lists"] = list(ids)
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


def _check_lists(values: dict[str, Any], list_titles: dict[int, Any]) -> None:
    """Refuse un abonnement à une liste qui n'existe pas (ou plus)."""
    if any(list_id not in list_titles for list_id in values.get("lists", [])):
        raise ShareError(422, "Une des listes choisies n'existe plus.")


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


def _tagged_keys(share: GuestShare, items: list[dict[str, Any]] | None) -> set[tuple[str, str]]:
    """Les titres (type, identifiant TMDB/TVDB) que l'invité voit réellement :
    ceux dont une fiche Jellyfin porte son étiquette."""
    tag = share_tag(share)
    return {(i["type"], i["provider_id"]) for i in items or [] if tag in i["tags"]}


def _public(
    share: GuestShare,
    jf_users: dict[str, dict[str, Any]] | None,
    items: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    """L'invité tel que l'affiche la page. `items` est l'index des films et
    séries de Jellyfin ; sans lui (pas lu, ou Jellyfin muet), la disponibilité
    de chaque titre est inconnue (`None`)."""
    jf_user = (jf_users or {}).get(share.jellyfin_user_id) or {}
    scope = share_scope(share)
    known = scope == "titles" and items is not None
    visible = _tagged_keys(share, items) if known else set()
    return {
        "id": share.id,
        "name": share.name,
        "username": share.jellyfin_username,
        "libraries": list(share.libraries or []),
        "scope": scope,
        "titles": [
            {**t, "available": (t["type"], str(t["id"])) in visible if known else None}
            for t in share.titles or []
        ],
        # Listes auxquelles l'invité est abonné (leurs titres s'ajoutent aux siens)
        "lists": list(share.lists or []),
        "blocked_reason": share.blocked_reason,
        "max_bitrate": share.max_bitrate,
        "max_sessions": share.max_sessions,
        "expires_at": _iso(share.expires_at),
        "disabled": bool(share.disabled),
        "state": _state(share, jf_users),
        "last_activity": jf_user.get("LastActivityDate"),
        "created_at": _iso(share.created_at),
    }


# Titres de chaque liste, par identifiant de liste.
ListTitles = dict[int, list[dict[str, Any]]]


async def _list_rows(db: AsyncSession) -> list[TitleList]:
    result = await db.execute(select(TitleList).order_by(TitleList.name, TitleList.id))
    return list(result.scalars().all())


async def _list_titles(db: AsyncSession) -> ListTitles:
    return {row.id: list(row.titles or []) for row in await _list_rows(db)}


def wanted_keys(share: GuestShare, list_titles: ListTitles) -> set[tuple[str, str]]:
    """Ce que l'invité doit voir, en (type, identifiant TMDB/TVDB) : ses titres
    propres PLUS ceux des listes auxquelles il est abonné. Vide hors mode
    « titres ». Une liste supprimée entre-temps ne compte simplement plus."""
    if share_scope(share) != "titles":
        return set()
    titles = list(share.titles or [])
    for list_id in share.lists or []:
        titles += list_titles.get(list_id, [])
    return {(t["type"], str(t["id"])) for t in titles}


def _public_list(row: TitleList, guests: list[GuestShare]) -> dict[str, Any]:
    return {
        "id": row.id,
        "name": row.name,
        "titles": list(row.titles or []),
        # Invités abonnés, quel que soit leur périmètre du moment
        "guests": sum(1 for g in guests if row.id in (g.lists or [])),
    }


async def _index(base: str, key: str) -> list[dict[str, Any]] | None:
    """Index des films et séries de Jellyfin ; `None` s'il est illisible."""
    try:
        return await ju.list_media_items(base, key)
    except ju.JellyfinError as exc:
        logger.warning("Partages : index des titres de Jellyfin illisible (%s)", exc.message)
        return None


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
    items: list[dict[str, Any]] | None = None
    rows = await _rows(db)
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
            # L'index complet n'est lu que s'il sert : un invité en mode « titres ».
            if any(share_scope(row) == "titles" for row in rows):
                items = await _index(base, key)
        except ju.JellyfinError as exc:
            status["error"] = exc.message
            libraries, jf_users = [], None
    return {
        "public_url": get_public_url(),
        "jellyfin": status,
        "libraries": libraries,
        "max_guests": MAX_GUESTS,
        "defaults": {"max_bitrate": DEFAULT_BITRATE, "max_sessions": DEFAULT_SESSIONS},
        "items": [_public(row, jf_users, items) for row in rows],
        "lists": [_public_list(row, rows) for row in await _list_rows(db)],
        "max_lists": MAX_LISTS,
    }


# ── Mise en conformité des étiquettes (partage titre par titre) ──

_LEAK_REASON = (
    "Jellyfin montre à cet invité plus de titres que sa sélection : "
    "son compte est coupé par sécurité."
)


async def _retag(
    share: GuestShare,
    base: str,
    key: str,
    items: list[dict[str, Any]],
    list_titles: ListTitles,
) -> tuple[bool, int]:
    """Pose l'étiquette de l'invité sur sa sélection, la retire du reste.

    Comme un `rsync` : on compare l'état voulu à l'état réel et on n'écrit que
    les différences ; rejouable sans risque. Un échec sur une fiche n'arrête
    pas les autres. Rend (tout appliqué ?, nombre de fiches de la sélection
    qui portent l'étiquette) : c'est ce nombre, et lui seul, que l'invité a le
    droit de voir. Une étiquette qu'on n'a pas réussi à retirer n'y compte pas.
    `items` est tenu à jour au passage, pour servir à l'invité suivant.
    """
    tag = share_tag(share)
    wanted = wanted_keys(share, list_titles)
    complete, tagged = True, 0
    for item in items:
        has = tag in item["tags"]
        want = (item["type"], item["provider_id"]) in wanted
        if has != want:
            try:
                # `False` : la fiche a disparu entre-temps, donc plus d'étiquette.
                still_there = await ju.set_item_tag(base, key, item["id"], tag, want)
            except ju.JellyfinError as exc:
                complete = False
                logger.warning("Partages : étiquette de « %s » non appliquée (%s)",
                               share.name, exc.message)  # fmt: skip
            else:
                if not still_there:
                    # Fiche présente dans l'index lu à l'instant mais illisible :
                    # rien n'a été fait, on ne le déclare pas « en ordre ».
                    complete = False
                has = want and still_there
                item["tags"] = [t for t in item["tags"] if t != tag] + ([tag] if has else [])
        tagged += has and want
    return complete, tagged


async def _measure(share: GuestShare, base: str, key: str, tagged: int) -> None:
    """Contrôle après coup : l'invité voit-il plus que sa sélection ?

    On ne fait pas confiance à la règle, on teste le résultat (comme on teste
    un port depuis l'extérieur plutôt que de relire la règle du pare-feu).
    S'il voit plus de fiches qu'il n'y en a d'étiquetées, la restriction ne
    tient pas sur ce Jellyfin : compte coupé, jusqu'à ce que la mesure
    redevienne bonne. Mesure impossible : on ne conclut rien.
    """
    user_id = share.jellyfin_user_id
    try:
        visible = await ju.visible_media_count(base, key, user_id)
    except ju.JellyfinError as exc:
        logger.warning("Partages : visibilité de « %s » non mesurée (%s)", share.name, exc.message)
        return
    leaking = visible > tagged
    if leaking == bool(share.blocked_reason):
        return  # rien de neuf
    if leaking:
        # On note le blocage AVANT d'écrire : si l'écriture échoue, la passe
        # suivante voit un compte qui devrait être coupé et réessaie.
        share.blocked_reason = _LEAK_REASON
        logger.error(
            "Partages : « %s » voit %d titres pour %d partagés : compte coupé par sécurité",
            share.name, visible, tagged,
        )  # fmt: skip
    previous, share.blocked_reason = share.blocked_reason, _LEAK_REASON if leaking else None
    try:
        cut = guest_policy(share, set())["IsDisabled"]
        await ju.set_policy(base, key, user_id, {"IsDisabled": cut})
    except ju.JellyfinError as exc:
        logger.warning("Partages : compte de « %s » pas encore mis à jour (%s)",
                       share.name, exc.message)  # fmt: skip
        if not leaking:
            # Réouverture ratée : on reste « bloqué », pour réessayer à la passe
            # suivante plutôt que d'afficher un compte ouvert qui ne l'est pas.
            share.blocked_reason = previous
        return
    if not leaking:
        logger.info("Partages : la restriction de « %s » tient à nouveau, compte rouvert",
                    share.name)  # fmt: skip


async def sync_share(
    share: GuestShare,
    base: str,
    key: str,
    known_library_ids: set[str],
    items: list[dict[str, Any]] | None,
    list_titles: ListTitles,
    *,
    apply_policy: bool = True,
) -> bool:
    """Met Jellyfin en conformité avec l'invité ; vrai si tout est appliqué.

    Ordre voulu, pour ne jamais élargir un accès : (1) les droits, (2) les
    étiquettes, (3) la mesure. Seule l'étape 1 peut lever (`JellyfinError`) :
    sans elle, rien ne doit être enregistré. `items` est l'index des films et
    séries (`None` s'il n'a pas pu être lu : les étiquettes attendront la
    passe suivante). `share.blocked_reason` peut changer : à l'appelant
    d'enregistrer.
    """
    titles_mode = share_scope(share) == "titles"
    if not titles_mode:
        share.blocked_reason = None  # le blocage ne concerne que le mode « titres »
    if apply_policy:
        await ju.set_policy(
            base, key, share.jellyfin_user_id, guest_policy(share, known_library_ids)
        )
    if items is None:
        return False
    complete, tagged = await _retag(share, base, key, items, list_titles)
    if titles_mode:
        await _measure(share, base, key, tagged)
    return complete


def _uses_tags(share: GuestShare) -> bool:
    """Cet invité peut-il avoir des étiquettes dans Jellyfin ?"""
    return share_scope(share) == "titles" or bool(share.titles) or bool(share.lists)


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
        list_titles = await _list_titles(db)
        _check_lists(values, list_titles)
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
        lists=values.get("lists", []),
        max_bitrate=values.get("max_bitrate", DEFAULT_BITRATE),
        max_sessions=values.get("max_sessions", DEFAULT_SESSIONS),
        expires_at=values.get("expires_at"),
        disabled=values.get("disabled", False),
        created_at=datetime.now(UTC),
    )
    try:
        items = await _index(base, key) if _uses_tags(share) else []
        synced = await sync_share(share, base, key, known, items, list_titles)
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
        "share": {**_public(share, {user_id: {}}, items), "sync": "ok" if synced else "pending"},
        "password": password,
        "invitation": invitation_text(url, username, password),
    }


async def update(db: AsyncSession, share_id: int, data: dict[str, Any]) -> dict[str, Any] | None:
    """Modifie l'invité, réapplique ses droits et ses étiquettes dans Jellyfin.

    Les droits d'abord : si Jellyfin les refuse (compte disparu, panne), rien
    n'est enregistré. Les étiquettes ensuite : si elles ne passent pas toutes,
    la modification est enregistrée quand même (c'est l'état voulu) et la
    réponse porte `sync: "pending"` ; la tâche planifiée finira le travail.
    """
    share = await db.get(GuestShare, share_id)
    if share is None:
        return None
    base, key = await _local(db)
    try:
        known = {lib["id"] for lib in await ju.list_libraries(base, key)}
        values = _clean(data, known)
        _resolve_scope(values, share_scope(share), list(share.libraries or []))
        list_titles = await _list_titles(db)
        _check_lists(values, list_titles)
        had_tags = _uses_tags(share)
        for field, value in values.items():
            setattr(share, field, value)
        # L'index n'est lu que si des étiquettes sont en jeu (avant ou après).
        items = await _index(base, key) if had_tags or _uses_tags(share) else []
        synced = await sync_share(share, base, key, known, items, list_titles)
    except (ShareError, ju.JellyfinError) as exc:
        await db.rollback()
        if isinstance(exc, ju.JellyfinError):
            raise _from_jellyfin(exc) from exc
        raise
    await db.commit()
    await db.refresh(share)
    return {
        **_public(share, {share.jellyfin_user_id: {}}, items),
        "sync": "ok" if synced else "pending",
    }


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
    if _uses_tags(share):
        # Ménage, sans obligation de résultat : une étiquette orpheline n'ouvre
        # rien à personne (le compte qui la réclamait n'existe plus).
        tag = share_tag(share)
        for item in await _index(base, key) or []:
            if tag in item["tags"]:
                with contextlib.suppress(ju.JellyfinError):
                    await ju.set_item_tag(base, key, item["id"], tag, False)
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


# ── Listes de titres réutilisables ──────────────────────────────


def _clean_list_name(raw: Any, others: list[TitleList]) -> str:
    name = raw.strip() if isinstance(raw, str) else ""
    if not name or len(name) > MAX_NAME:
        raise ShareError(422, f"Donne un nom à la liste ({MAX_NAME} caractères au plus).")
    if any(o.name.casefold() == name.casefold() for o in others):
        raise ShareError(422, f"Une liste « {name} » existe déjà.")
    return name


async def _sync_subscribers(db: AsyncSession, list_id: int) -> bool:
    """Réétiquette les invités abonnés à une liste qui vient de changer.

    Vrai si tout est appliqué. Ne lève jamais : la liste est déjà enregistrée
    (c'est l'état voulu), et la passe des 15 minutes termine ce qui manque.
    Les droits des comptes ne sont pas réécrits : seules les étiquettes bougent.
    """
    guests = [
        g for g in await _rows(db) if list_id in (g.lists or []) and share_scope(g) == "titles"
    ]
    if not guests:
        return True
    config = await jellyfin.get_config(db)
    if config is None:
        return False
    base, key = config
    items = await _index(base, key)
    list_titles = await _list_titles(db)
    complete = True
    for share in guests:
        try:
            done = await sync_share(share, base, key, set(), items, list_titles, apply_policy=False)
        except ju.JellyfinError:
            done = False
        complete = complete and done
    await db.commit()  # blocages posés ou levés par la mesure
    return complete


async def create_list(db: AsyncSession, data: dict[str, Any]) -> dict[str, Any]:
    """Crée une liste (vide ou non). Personne n'y est encore abonné."""
    existing = await _list_rows(db)
    if len(existing) >= MAX_LISTS:
        raise ShareError(409, f"{MAX_LISTS} listes au plus : supprime-en une pour en ajouter.")
    row = TitleList(
        name=_clean_list_name(data.get("name"), existing),
        titles=_clean_titles(data.get("titles", [])),
        created_at=datetime.now(UTC),
    )
    db.add(row)
    await db.commit()
    await db.refresh(row)
    return _public_list(row, [])


async def update_list(
    db: AsyncSession, list_id: int, data: dict[str, Any]
) -> dict[str, Any] | None:
    """Renomme une liste ou change ses titres ; les abonnés suivent aussitôt."""
    row = await db.get(TitleList, list_id)
    if row is None:
        return None
    if "name" in data:
        others = [o for o in await _list_rows(db) if o.id != list_id]
        row.name = _clean_list_name(data["name"], others)
    retag = "titles" in data
    if retag:
        row.titles = _clean_titles(data["titles"])
    await db.commit()
    await db.refresh(row)
    synced = await _sync_subscribers(db, list_id) if retag else True
    return {**_public_list(row, await _rows(db)), "sync": "ok" if synced else "pending"}


async def delete_list(db: AsyncSession, list_id: int) -> bool:
    """Supprime une liste : ses abonnés perdent ses titres (pas les leurs)."""
    row = await db.get(TitleList, list_id)
    if row is None:
        return False
    subscribers = [g for g in await _rows(db) if list_id in (g.lists or [])]
    # On garde l'abonnement le temps de retirer les étiquettes : la liste,
    # vidée, ne donne plus rien, et `_sync_subscribers` trouve encore ses invités.
    row.titles = []
    await db.commit()
    await _sync_subscribers(db, list_id)
    for share in subscribers:
        share.lists = [i for i in share.lists or [] if i != list_id]
    await db.delete(row)
    await db.commit()
    return True


# ── Rattrapage périodique ───────────────────────────────────────


async def maintain(db: AsyncSession) -> dict[str, int]:
    """La passe des 15 minutes : expirations, puis étiquettes des invités en
    mode « titres ».

    C'est elle qui rattrape un film remplacé par une meilleure version (fiche
    Jellyfin neuve, sans étiquette), un titre choisi qui vient d'arriver, une
    étiquette effacée par une actualisation, ou une écriture qui avait échoué.
    Rend {"expired": comptes coupés, "synced": invités en ordre, "pending":
    invités à revoir}. Ne lève jamais. Sans invité en mode « titres »,
    Jellyfin n'est pas interrogé pour cette partie ; l'index n'est lu qu'une
    fois pour tous les invités.
    """
    result = {"expired": await enforce_expiry(db), "synced": 0, "pending": 0}
    rows = [row for row in await _rows(db) if share_scope(row) == "titles"]
    if not rows:
        return result
    config = await jellyfin.get_config(db)
    if config is None:
        return {**result, "pending": len(rows)}
    base, key = config
    list_titles = await _list_titles(db)
    try:
        known = {lib["id"] for lib in await ju.list_libraries(base, key)}
        jf_users = {str(u.get("Id")): u for u in await ju.list_users(base, key)}
        items = await ju.list_media_items(base, key)
    except ju.JellyfinError as exc:
        logger.warning("Partages : mise en conformité reportée (%s)", exc.message)
        return {**result, "pending": len(rows)}
    for share in rows:
        try:
            # Relue à l'instant : l'invité a pu être modifié ou supprimé pendant
            # la passe, et rejouer son ancien état déferait ce changement.
            await db.refresh(share)
        except Exception:
            continue  # supprimé entre-temps
        if share_scope(share) != "titles":
            continue
        jf_user = jf_users.get(share.jellyfin_user_id)
        if jf_user is None:
            result["pending"] += 1  # compte supprimé à la main : la page le signale
            continue
        current = jf_user.get("Policy") or {}
        expected = guest_policy(share, known)
        # Les droits ne sont réécrits que s'ils ont dérivé. Les réécrire à chaque
        # passe rouvrirait un compte que Jellyfin a bloqué après 5 mots de passe faux.
        drifted = list(current.get("AllowedTags") or []) != expected["AllowedTags"] or (
            expected["IsDisabled"] and not current.get("IsDisabled")
        )
        if drifted and current.get("IsDisabled"):
            expected["IsDisabled"] = True  # on resserre, on ne rouvre pas
        try:
            if drifted:
                await ju.set_policy(base, key, share.jellyfin_user_id, expected)
            complete = await sync_share(
                share, base, key, known, items, list_titles, apply_policy=False
            )
        except ju.JellyfinError as exc:
            logger.warning("Partages : « %s » pas encore en ordre (%s)", share.name, exc.message)
            complete = False
        result["synced" if complete else "pending"] += 1
    try:
        await db.commit()  # blocages posés ou levés pendant la passe
    except Exception as exc:
        await db.rollback()
        logger.warning("Partages : état des invités non enregistré (%s)", exc)
    return result
