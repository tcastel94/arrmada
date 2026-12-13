"""API d'administration de Jellyfin : comptes, droits, bibliothèques (ADR-024).

Module volontairement mince : il ne fait que parler HTTP à Jellyfin et
traduire ses refus en `JellyfinError` lisibles. Toute la logique des
partages (qui a droit à quoi) vit dans `guest_shares.py`.

Analogie infra : c'est le « useradd / usermod / userdel » de Jellyfin,
appelé par un script d'orchestration qui, lui, décide des droits.

Chemins vérifiés dans le code source de Jellyfin (UserController, branche
master, 12/2026) : `POST /Users/New`, `GET /Users/{id}`,
`POST /Users/{id}/Policy` (204, politique complète, 404 si le compte
n'existe pas). Le changement de mot de passe (`POST /Users/Password?userId=`)
n'a pas pu être confirmé dans la doc : on retombe sur l'ancien chemin
`POST /Users/{id}/Password` si le premier répond 404 ou 405.
"""

from __future__ import annotations

from typing import Any

import httpx

from app.services import jellyfin

MIN_VERSION = (10, 10)
_TIMEOUT = 10

_AUTH_MESSAGE = (
    "La clé API Jellyfin n'a pas les droits d'administration : recrée-la dans "
    "Jellyfin › Tableau de bord › Clés API, puis mets-la à jour dans Réglages › Services."
)


class JellyfinError(Exception):
    """Refus ou panne de Jellyfin, avec un message prêt à afficher.

    `kind` : `unreachable` (pas de réponse), `auth` (clé refusée), `version`
    (Jellyfin trop ancien), `missing` (compte introuvable), `http` (autre).
    """

    def __init__(self, kind: str, message: str) -> None:
        super().__init__(message)
        self.kind = kind
        self.message = message


async def _call(
    method: str,
    base: str,
    key: str | None,
    path: str,
    *,
    json: Any = None,
    params: dict[str, str] | None = None,
) -> httpx.Response:
    """Un appel à Jellyfin. Les 404 sont rendus tels quels : à l'appelant de trancher."""
    headers = jellyfin.auth_header(key) if key else {}
    try:
        async with httpx.AsyncClient(timeout=_TIMEOUT) as client:
            response = await client.request(
                method, f"{base}{path}", headers=headers, json=json, params=params
            )
    except httpx.HTTPError as exc:
        raise JellyfinError(
            "unreachable",
            f"Jellyfin ne répond pas ({base}) : vérifie qu'il est démarré.",
        ) from exc
    if response.status_code in (401, 403):
        raise JellyfinError("auth", _AUTH_MESSAGE)
    if response.status_code >= 400 and response.status_code != 404:
        raise JellyfinError(
            "http", f"Jellyfin a refusé la demande (erreur {response.status_code})."
        )
    return response


def _json(response: httpx.Response) -> Any:
    """Corps JSON de la réponse. Une page HTML servie avec un code 200 (proxy,
    page de maintenance, mauvaise adresse) devient une erreur lisible plutôt
    qu'un plantage."""
    try:
        return response.json()
    except ValueError as exc:
        raise JellyfinError(
            "http",
            "Jellyfin a répondu autre chose que prévu : vérifie son adresse dans "
            "Réglages › Services.",
        ) from exc


def _info(data: Any) -> dict[str, str]:
    if not isinstance(data, dict):
        data = {}
    return {
        "id": str(data.get("Id") or ""),
        "version": str(data.get("Version") or ""),
        "name": str(data.get("ServerName") or ""),
    }


def _list(response: httpx.Response) -> list[dict[str, Any]]:
    """Liste d'objets attendue ; tout autre contenu est ignoré."""
    data = _json(response)
    return [item for item in data if isinstance(item, dict)] if isinstance(data, list) else []


def _not_found(what: str) -> JellyfinError:
    return JellyfinError("http", f"Jellyfin ne connaît pas cette adresse ({what}).")


async def server_info(base: str, key: str) -> dict[str, str]:
    """Identité du serveur ; refuse un Jellyfin antérieur à 10.10."""
    response = await _call("GET", base, key, "/System/Info")
    if response.status_code == 404:
        raise _not_found("/System/Info")
    info = _info(_json(response))
    if jellyfin._version(info["version"]) < MIN_VERSION:
        raise JellyfinError(
            "version",
            f"Jellyfin {info['version'] or 'inconnu'} est trop ancien pour les partages : "
            "il faut la version 10.10 ou plus récente.",
        )
    return info


async def public_info(url: str) -> dict[str, str]:
    """Identité annoncée sans clé à l'adresse donnée (test de l'adresse publique)."""
    response = await _call("GET", url, None, "/System/Info/Public")
    if response.status_code == 404:
        raise _not_found("/System/Info/Public")
    return _info(_json(response))


async def list_libraries(base: str, key: str) -> list[dict[str, str]]:
    response = await _call("GET", base, key, "/Library/VirtualFolders")
    if response.status_code == 404:
        raise _not_found("/Library/VirtualFolders")
    return [
        {
            "id": str(folder.get("ItemId") or ""),
            "name": str(folder.get("Name") or ""),
            "type": str(folder.get("CollectionType") or ""),
        }
        for folder in _list(response)
        if folder.get("ItemId")
    ]


async def list_users(base: str, key: str) -> list[dict[str, Any]]:
    response = await _call("GET", base, key, "/Users")
    if response.status_code == 404:
        raise _not_found("/Users")
    return _list(response)


async def create_user(base: str, key: str, name: str, password: str) -> str:
    """Crée le compte et rend son identifiant Jellyfin."""
    response = await _call(
        "POST", base, key, "/Users/New", json={"Name": name, "Password": password}
    )
    if response.status_code == 404:
        raise _not_found("/Users/New")
    data = _json(response)
    if not isinstance(data, dict) or not data.get("Id"):
        raise JellyfinError("http", "Jellyfin n'a pas rendu l'identifiant du compte créé.")
    return str(data["Id"])


async def set_policy(base: str, key: str, user_id: str, changes: dict[str, Any]) -> None:
    """Applique des droits. Jellyfin n'accepte que la politique ENTIÈRE :
    on lit la courante, on y pose nos valeurs, on renvoie le tout."""
    current = await _call("GET", base, key, f"/Users/{user_id}")
    if current.status_code == 404:
        raise JellyfinError("missing", "Ce compte n'existe plus dans Jellyfin.")
    user = _json(current)
    policy = {**((user.get("Policy") if isinstance(user, dict) else None) or {}), **changes}
    response = await _call("POST", base, key, f"/Users/{user_id}/Policy", json=policy)
    if response.status_code == 404:
        raise JellyfinError("missing", "Ce compte n'existe plus dans Jellyfin.")


async def set_password(base: str, key: str, user_id: str, password: str) -> None:
    body = {"NewPw": password}
    response = await _call(
        "POST", base, key, "/Users/Password", json=body, params={"userId": user_id}
    )
    if response.status_code == 404:
        # Soit le compte n'existe plus, soit ce Jellyfin n'a que l'ancien chemin.
        try:
            response = await _call("POST", base, key, f"/Users/{user_id}/Password", json=body)
        except JellyfinError as exc:
            if exc.kind != "http":
                raise
            raise JellyfinError("missing", "Ce compte n'existe plus dans Jellyfin.") from exc
        if response.status_code == 404:
            raise JellyfinError("missing", "Ce compte n'existe plus dans Jellyfin.")


async def delete_user(base: str, key: str, user_id: str) -> bool:
    """Supprime le compte ; `False` s'il n'existait déjà plus."""
    response = await _call("DELETE", base, key, f"/Users/{user_id}")
    return response.status_code != 404


async def known_proxies(base: str, key: str) -> list[str] | None:
    """Proxys déclarés dans Jellyfin › Réseau ; `None` si on ne peut pas le lire.

    Sans proxy déclaré, Jellyfin voit tous les invités comme « locaux » et
    n'applique pas le plafond de débit distant. Simple indice pour l'écran :
    ne lève jamais.
    """
    try:
        response = await _call("GET", base, key, "/System/Configuration/network")
        if response.status_code == 404:
            return None
        proxies = _json(response).get("KnownProxies")
    except (JellyfinError, AttributeError):
        return None
    return [str(p) for p in proxies] if isinstance(proxies, list) else None


# ── Films et séries : index, étiquettes, mesure de visibilité ───
#
# Sert au partage titre par titre (ADR-024) : chaque invité a son étiquette,
# posée sur les films et séries qu'il a le droit de voir.

_ITEM_TYPES = {"Movie": "movie", "Series": "series"}
_INDEX_LIMIT = 10000  # très au-delà d'une médiathèque de particulier


async def list_media_items(base: str, key: str) -> list[dict[str, Any]]:
    """Tous les films et séries de Jellyfin, en UN appel.

    `provider_id` est l'identifiant TMDB d'un film ou TVDB d'une série : c'est
    lui qui relie un titre d'ArrMada à sa fiche Jellyfin (l'identifiant interne
    de Jellyfin change quand un fichier est remplacé, pas celui-là).
    """
    response = await _call(
        "GET",
        base,
        key,
        "/Items",
        params={
            "recursive": "true",
            "includeItemTypes": "Movie,Series",
            "fields": "ProviderIds,Tags",
            "limit": str(_INDEX_LIMIT),
        },
    )
    if response.status_code == 404:
        raise _not_found("/Items")
    data = _json(response)
    rows = data.get("Items") if isinstance(data, dict) else None
    out: list[dict[str, Any]] = []
    for row in rows if isinstance(rows, list) else []:
        if not isinstance(row, dict) or row.get("Type") not in _ITEM_TYPES or not row.get("Id"):
            continue
        kind = _ITEM_TYPES[row["Type"]]
        providers = row.get("ProviderIds")
        providers = providers if isinstance(providers, dict) else {}
        # Jellyfin n'est pas constant sur la casse des clés (« Tmdb », « tmdb »).
        lowered = {str(k).lower(): v for k, v in providers.items()}
        provider_id = lowered.get("tmdb" if kind == "movie" else "tvdb")
        tags = row.get("Tags")
        out.append(
            {
                "id": str(row["Id"]),
                "type": kind,
                "provider_id": str(provider_id or ""),
                "tags": [str(t) for t in tags] if isinstance(tags, list) else [],
            }
        )
    return out


# Jellyfin ne rend une fiche (`GET /Items/{id}`) qu'au nom d'un utilisateur :
# avec une clé API seule il répond 404, même si la fiche existe (constaté sur
# un vrai serveur, confirmé dans UserLibraryController en 10.10 et 10.11).
# On lit donc au nom d'un administrateur, retenu ici pour ne pas le rechercher
# à chaque fiche. Clé : (adresse, clé API) ; valeur : identifiant du compte.
_readers: dict[tuple[str, str], str] = {}


def forget_readers() -> None:
    """Oublie les administrateurs retenus (tests, changement de serveur)."""
    _readers.clear()


async def _reader(base: str, key: str, *, refresh: bool = False) -> str:
    """Identifiant d'un compte administrateur actif, au nom duquel lire les fiches."""
    if refresh:
        _readers.pop((base, key), None)
    if (base, key) not in _readers:
        for user in await list_users(base, key):
            policy = user.get("Policy") or {}
            if user.get("Id") and policy.get("IsAdministrator") and not policy.get("IsDisabled"):
                _readers[(base, key)] = str(user["Id"])
                break
        else:
            raise JellyfinError(
                "http",
                "Aucun compte administrateur actif dans Jellyfin : impossible de lire "
                "les fiches pour le partage titre par titre.",
            )
    return _readers[(base, key)]


async def _read_item(base: str, key: str, item_id: str) -> httpx.Response:
    """Lit une fiche au nom d'un administrateur. Un 404 peut vouloir dire « fiche
    disparue » ou « cet administrateur n'existe plus » : on le recherche une
    fois à neuf avant de conclure."""
    known = (base, key) in _readers
    params = {"userId": await _reader(base, key)}
    response = await _call("GET", base, key, f"/Items/{item_id}", params=params)
    if response.status_code == 404 and known:
        params = {"userId": await _reader(base, key, refresh=True)}
        response = await _call("GET", base, key, f"/Items/{item_id}", params=params)
    return response


async def set_item_tag(base: str, key: str, item_id: str, tag: str, present: bool) -> bool:
    """Pose (`present=True`) ou retire UNE étiquette sur un film ou une série.

    Jellyfin n'accepte que la fiche ENTIÈRE : on la lit, on ne touche qu'à
    notre étiquette dans `Tags`, on renvoie le tout. Les étiquettes posées à
    la main par le propriétaire et le reste de la fiche sont donc conservés.
    Rien n'est écrit si l'état est déjà le bon. `False` si l'élément n'existe
    plus (fichier remplacé ou supprimé entre-temps).
    """
    current = await _read_item(base, key, item_id)
    if current.status_code == 404:
        return False
    item = _json(current)
    if not isinstance(item, dict):
        raise JellyfinError("http", "Jellyfin a rendu une fiche illisible.")
    tags = [str(t) for t in item.get("Tags") or []]
    if (tag in tags) == present:
        return True
    tags = [*tags, tag] if present else [t for t in tags if t != tag]
    response = await _call("POST", base, key, f"/Items/{item_id}", json={**item, "Tags": tags})
    return response.status_code != 404


async def visible_media_count(base: str, key: str, user_id: str) -> int:
    """Combien de films et séries CE compte voit réellement.

    C'est le contrôle après coup de la restriction par étiquette : on demande
    à Jellyfin la liste « vue par l'invité » (sans la télécharger : `limit=0`,
    seul le total nous intéresse).
    """
    response = await _call(
        "GET",
        base,
        key,
        "/Items",
        params={
            "userId": user_id,
            "recursive": "true",
            "includeItemTypes": "Movie,Series",
            "limit": "0",
        },
    )
    if response.status_code == 404:
        raise JellyfinError("missing", "Ce compte n'existe plus dans Jellyfin.")
    data = _json(response)
    total = data.get("TotalRecordCount") if isinstance(data, dict) else None
    if isinstance(total, bool) or not isinstance(total, int):
        raise JellyfinError("http", "Jellyfin n'a pas rendu le nombre de titres visibles.")
    return total
