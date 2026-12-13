"""Partages (ADR-024) : invités = comptes Jellyfin aux droits verrouillés."""

from __future__ import annotations

import json
import re
from collections.abc import AsyncGenerator
from datetime import UTC, datetime, timedelta
from typing import Any

import httpx
import pytest
from apscheduler.schedulers.asyncio import AsyncIOScheduler
from httpx import AsyncClient
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.main import app
from app.models.guest_share import GuestShare
from app.services import guest_shares as gs
from app.services import jellyfin_users as ju
from app.services.devices import pairings
from app.tasks import guest_shares_task
from tests import fake_arr

JF_URL = "http://jellyfin.test:8096"
PUBLIC_HOST = "films.exemple.fr"

# État du faux Jellyfin, remis à neuf par la fixture `fake_jf`.
JF: dict[str, Any] = {}

_DEFAULT_POLICY = {
    "AuthenticationProviderId": "Jellyfin.Server.Implementations.Users.DefaultAuthenticationProvider",
    "PasswordResetProviderId": "Jellyfin.Server.Implementations.Users.DefaultPasswordResetProvider",
    "IsAdministrator": False,
    "IsDisabled": False,
    "IsHidden": False,
    "EnableAllFolders": True,
    "EnabledFolders": [],
    "EnableContentDownloading": True,
    "EnableContentDeletion": False,
    "RemoteClientBitrateLimit": 0,
    "MaxActiveSessions": 0,
    "LoginAttemptsBeforeLockout": -1,
}


def _item(
    item_id: str, kind: str, name: str, provider: str, provider_id: str, tags: list[str]
) -> dict[str, Any]:
    return {
        "Id": item_id,
        "Type": kind,
        "Name": name,
        "Overview": "Arrakis." if item_id == "mov-dune" else "",
        "ProviderIds": {provider: provider_id},
        "Tags": tags,
    }


def _reset_jf() -> None:
    JF.clear()
    JF.update(
        users={
            "u-admin": {
                "Id": "u-admin",
                "Name": "admin",
                "password": "admin-pw",
                "LastActivityDate": "2026-12-08T20:00:00Z",
                "Policy": {**_DEFAULT_POLICY, "IsAdministrator": True},
            }
        },
        libraries=[
            {"ItemId": "lib-movies", "Name": "Films", "CollectionType": "movies"},
            {"ItemId": "lib-shows", "Name": "Séries", "CollectionType": "tvshows"},
        ],
        version="10.10.3",
        server_id="srv-1",
        public_server_id="srv-1",
        down=False,
        proxies=[],
        policy_calls=0,
        hits=0,
        html=False,
        seq=0,
        # Médiathèque : deux films, une série. « famille » est une étiquette posée
        # à la main par le propriétaire : ArrMada ne doit jamais y toucher.
        items={
            "mov-dune": _item("mov-dune", "Movie", "Dune", "Tmdb", "438631", ["famille"]),
            "mov-up": _item("mov-up", "Movie", "Là-haut", "Tmdb", "14160", []),
            "ser-expanse": _item("ser-expanse", "Series", "The Expanse", "Tvdb", "280619", []),
        },
        item_posts=0,  # écritures d'éléments reçues
        item_lists=0,  # lectures de l'index complet
        log=[],  # journal des écritures, dans l'ordre : « policy:u-1 », « tag:mov-dune »
        fail_item_posts=set(),  # éléments dont l'écriture répond 500
        leak=False,  # vrai : ce Jellyfin ignore AllowedTags (l'invité voit tout)
        count_error=False,  # vrai : la mesure de visibilité répond 500
        item_readers=[],  # au nom de qui les fiches ont été lues
    )


def _public_user(user: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in user.items() if k != "password"}


def _jf_handle(request: httpx.Request) -> httpx.Response:
    """Faux Jellyfin à état : comptes, droits, bibliothèques (API d'administration)."""
    JF["hits"] += 1
    if JF["down"]:
        raise httpx.ConnectError("All connection attempts failed", request=request)
    path, method = request.url.path, request.method
    info = {"Version": JF["version"], "ServerName": "NAS"}
    if path == "/System/Info/Public":
        public = request.url.host == PUBLIC_HOST
        return httpx.Response(
            200, json={**info, "Id": JF["public_server_id"] if public else JF["server_id"]}
        )
    if request.headers.get("Authorization") != 'MediaBrowser Token="j-key"':
        return httpx.Response(401)
    if JF["html"]:  # un proxy ou une page de maintenance répond à la place de Jellyfin
        return httpx.Response(200, text="<html>Maintenance</html>")
    body = json.loads(request.content or b"{}")
    users = JF["users"]
    if path == "/System/Info":
        return httpx.Response(200, json={**info, "Id": JF["server_id"]})
    if path == "/System/Configuration/network":
        return httpx.Response(200, json={"KnownProxies": JF["proxies"]})
    if path == "/Library/VirtualFolders":
        return httpx.Response(200, json=JF["libraries"])
    if path == "/Users" and method == "GET":
        return httpx.Response(200, json=[_public_user(u) for u in users.values()])
    if path == "/Users/New" and method == "POST":
        if any(u["Name"].lower() == body["Name"].lower() for u in users.values()):
            return httpx.Response(400, text="A user with that name already exists.")
        JF["seq"] += 1
        uid = f"u-{JF['seq']}"
        users[uid] = {
            "Id": uid,
            "Name": body["Name"],
            "password": body.get("Password"),
            "LastActivityDate": None,
            "Policy": dict(_DEFAULT_POLICY),
        }
        return httpx.Response(200, json=_public_user(users[uid]))
    if path == "/Users/Password" and method == "POST":
        uid = request.url.params.get("userId", "")
        if uid not in users:
            return httpx.Response(404)
        users[uid]["password"] = body["NewPw"]
        return httpx.Response(204)
    items = JF["items"]
    if path == "/Items" and method == "GET":
        uid = request.url.params.get("userId")
        if uid is None:  # index complet, vu par l'administrateur
            JF["item_lists"] += 1
            return httpx.Response(
                200, json={"Items": list(items.values()), "TotalRecordCount": len(items)}
            )
        if JF["count_error"]:
            return httpx.Response(500)
        if uid not in users:
            return httpx.Response(404)
        # Ce que CE compte voit : tout si AllowedTags est vide, sinon les seuls
        # éléments qui portent une étiquette autorisée (règle du vrai Jellyfin).
        allowed = set(users[uid]["Policy"].get("AllowedTags") or [])
        seen = [i for i in items.values() if JF["leak"] or not allowed or allowed & set(i["Tags"])]
        return httpx.Response(200, json={"Items": [], "TotalRecordCount": len(seen)})
    m = re.fullmatch(r"/Items/([^/]+)", path)
    if m:
        item_id = m.group(1)
        if item_id not in items:
            return httpx.Response(404)
        if method == "GET":
            # Comme le vrai Jellyfin (10.10 et 10.11) : une fiche ne se lit qu'au
            # nom d'un utilisateur. Avec une clé API seule, il répond 404.
            reader = users.get(request.url.params.get("userId", ""))
            if reader is None:
                return httpx.Response(404)
            JF["item_readers"].append(reader["Name"])
            return httpx.Response(200, json=items[item_id])
        if method == "POST":
            if item_id in JF["fail_item_posts"]:
                return httpx.Response(500)
            JF["item_posts"] += 1
            JF["log"].append(f"tag:{item_id}")
            items[item_id] = body  # remplacé en entier, comme le vrai Jellyfin
            return httpx.Response(204)
    m = re.fullmatch(r"/Users/([^/]+)(/Policy)?", path)
    if m:
        uid = m.group(1)
        if uid not in users:
            return httpx.Response(404)
        if m.group(2) and method == "POST":
            JF["policy_calls"] += 1
            JF["log"].append(f"policy:{uid}")
            users[uid]["Policy"] = body  # remplacée en entier, comme le vrai Jellyfin
            return httpx.Response(204)
        if method == "DELETE":
            del users[uid]
            return httpx.Response(204)
        if method == "GET":
            return httpx.Response(200, json=_public_user(users[uid]))
    return httpx.Response(404, json={"message": f"route inconnue : {method} {path}"})


@pytest.fixture
async def fake_jf(
    client: AsyncClient, arr_stack: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> AsyncGenerator[dict[str, str], None]:
    """Faux Jellyfin déclaré comme service ; renvoie les en-têtes admin."""
    _reset_jf()
    ju.forget_readers()
    gs.set_public_url(None)
    original = fake_arr.handle

    def handle(request: httpx.Request) -> httpx.Response:
        if request.url.host in ("jellyfin.test", PUBLIC_HOST):
            return _jf_handle(request)
        return original(request)

    monkeypatch.setattr(fake_arr, "handle", handle)
    svc = {"name": "Jellyfin", "type": "jellyfin", "url": JF_URL, "api_key": "j-key"}
    assert (await client.post("/api/services", json=svc, headers=arr_stack)).status_code == 201
    yield arr_stack
    gs.set_public_url(None)


async def _tv(client: AsyncClient, admin: dict[str, str]) -> dict[str, str]:
    """Appaire une TV et renvoie son en-tête de jeton."""
    pairings.clear()
    start = (
        await client.post("/api/devices/pair/start", json={"platform": "ArrMada Android TV"})
    ).json()
    body = {"user_code": start["user_code"], "name": "Shield Salon", "room": "salon"}
    assert (
        await client.post("/api/devices/pair/confirm", json=body, headers=admin)
    ).status_code == 200
    poll = (
        await client.post("/api/devices/pair/poll", json={"device_code": start["device_code"]})
    ).json()
    return {"X-Device-Token": poll["token"]}


# ── Client d'administration Jellyfin ────────────────────────────


async def test_client_creates_user_and_sends_whole_policy(fake_jf: dict[str, str]) -> None:
    uid = await ju.create_user(JF_URL, "j-key", "mamie", "secret-pw")
    await ju.set_policy(JF_URL, "j-key", uid, {"MaxActiveSessions": 2})
    policy = JF["users"][uid]["Policy"]
    assert policy["MaxActiveSessions"] == 2
    assert policy["AuthenticationProviderId"]  # champ d'origine conservé
    assert JF["users"][uid]["password"] == "secret-pw"


async def test_client_set_password(fake_jf: dict[str, str]) -> None:
    uid = await ju.create_user(JF_URL, "j-key", "paul", "ancien")
    await ju.set_password(JF_URL, "j-key", uid, "nouveau")
    assert JF["users"][uid]["password"] == "nouveau"


async def test_client_refuses_old_jellyfin(fake_jf: dict[str, str]) -> None:
    JF["version"] = "10.9.11"
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.server_info(JF_URL, "j-key")
    assert exc.value.kind == "version"


async def test_client_wrong_key_is_auth_error(fake_jf: dict[str, str]) -> None:
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.list_users(JF_URL, "mauvaise")
    assert exc.value.kind == "auth"


async def test_client_unreachable(fake_jf: dict[str, str]) -> None:
    JF["down"] = True
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.list_libraries(JF_URL, "j-key")
    assert exc.value.kind == "unreachable"


async def test_client_missing_user(fake_jf: dict[str, str]) -> None:
    assert await ju.delete_user(JF_URL, "j-key", "inconnu") is False
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.set_policy(JF_URL, "j-key", "inconnu", {"IsDisabled": True})
    assert exc.value.kind == "missing"


async def test_client_libraries_and_proxies(fake_jf: dict[str, str]) -> None:
    assert await ju.list_libraries(JF_URL, "j-key") == [
        {"id": "lib-movies", "name": "Films", "type": "movies"},
        {"id": "lib-shows", "name": "Séries", "type": "tvshows"},
    ]
    assert await ju.known_proxies(JF_URL, "j-key") == []
    JF["down"] = True
    assert await ju.known_proxies(JF_URL, "j-key") is None


async def test_client_lists_media_items(fake_jf: dict[str, str]) -> None:
    items = {i["id"]: i for i in await ju.list_media_items(JF_URL, "j-key")}
    assert items["mov-dune"] == {
        "id": "mov-dune",
        "type": "movie",
        "provider_id": "438631",
        "tags": ["famille"],
    }
    assert items["ser-expanse"]["type"] == "series"
    assert items["ser-expanse"]["provider_id"] == "280619"


async def test_client_tag_keeps_owner_tags_and_other_fields(fake_jf: dict[str, str]) -> None:
    tag = "arrmada-invite-u-1"
    assert await ju.set_item_tag(JF_URL, "j-key", "mov-dune", tag, True) is True
    assert JF["items"]["mov-dune"]["Tags"] == ["famille", tag]
    assert JF["items"]["mov-dune"]["Overview"] == "Arrakis."  # le reste de la fiche est intact
    posts = JF["item_posts"]
    await ju.set_item_tag(JF_URL, "j-key", "mov-dune", tag, True)
    assert JF["item_posts"] == posts  # déjà posée : rien à écrire
    await ju.set_item_tag(JF_URL, "j-key", "mov-dune", tag, False)
    assert JF["items"]["mov-dune"]["Tags"] == ["famille"]
    assert await ju.set_item_tag(JF_URL, "j-key", "inconnu", "x", True) is False


async def test_client_visible_media_count(fake_jf: dict[str, str]) -> None:
    uid = await ju.create_user(JF_URL, "j-key", "paul", "pw")
    assert await ju.visible_media_count(JF_URL, "j-key", uid) == 3
    await ju.set_policy(JF_URL, "j-key", uid, {"AllowedTags": ["famille"]})
    assert await ju.visible_media_count(JF_URL, "j-key", uid) == 1


# ── Adresse publique de Jellyfin ────────────────────────────────


async def test_public_url_must_be_https(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    for url in ("http://films.exemple.fr", "films.exemple.fr", "https://", "ftp://x.fr"):
        r = await client.put("/api/shares/public-url", json={"url": url}, headers=fake_jf)
        assert r.status_code == 422, url
        assert "https://" in r.json()["detail"]
    assert gs.get_public_url() is None


async def test_public_url_keeps_subpath_and_strips_slash(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    r = await client.put(
        "/api/shares/public-url",
        json={"url": " https://nas.exemple.fr/jellyfin/ "},
        headers=fake_jf,
    )
    assert r.json() == {"public_url": "https://nas.exemple.fr/jellyfin"}
    assert gs.get_public_url() == "https://nas.exemple.fr/jellyfin"
    r = await client.put("/api/shares/public-url", json={"url": ""}, headers=fake_jf)
    assert r.json() == {"public_url": None}


async def test_public_url_test_compares_server_id(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    body = (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()
    assert body["ok"] is False  # aucune adresse enregistrée
    url = f"https://{PUBLIC_HOST}"
    await client.put("/api/shares/public-url", json={"url": url}, headers=fake_jf)
    assert (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()["ok"] is True
    JF["public_server_id"] = "autre"
    body = (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()
    assert body["ok"] is False and "ce n'est pas ton Jellyfin" in body["message"]
    JF["down"] = True
    body = (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()
    assert body["ok"] is False and body["message"]


async def test_shares_routes_refuse_tv_tokens(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    tv = await _tv(client, fake_jf)
    r = await client.put("/api/shares/public-url", json={"url": None}, headers=tv)
    assert r.status_code == 403
    assert (await client.put("/api/shares/public-url", json={"url": None})).status_code == 401


# ── Invités ─────────────────────────────────────────────────────

PAST = "2026-01-01T00:00:00+00:00"


# Sessions ouvertes par les tests, refermées après chacun. Laissées ouvertes,
# elles gardaient un verrou sur la base SQLite des tests : selon le moment où
# Python les ramassait, le test suivant trouvait une base sans tables.
_OPEN_SESSIONS: list[AsyncGenerator[AsyncSession, None]] = []


@pytest.fixture(autouse=True)
async def _close_sessions() -> AsyncGenerator[None, None]:
    yield
    while _OPEN_SESSIONS:
        await _OPEN_SESSIONS.pop().aclose()


async def _session() -> AsyncSession:
    """Session sur la base des tests (celle que la conftest branche sur l'appli)."""
    source = app.dependency_overrides[get_db]()
    _OPEN_SESSIONS.append(source)
    return await anext(source)


async def _ready(client: AsyncClient, h: dict[str, str]) -> None:
    url = f"https://{PUBLIC_HOST}"
    assert (
        await client.put("/api/shares/public-url", json={"url": url}, headers=h)
    ).status_code == 200


async def _invite(client: AsyncClient, h: dict[str, str], **data: Any) -> dict[str, Any]:
    r = await client.post("/api/shares", json={"name": "Paul", **data}, headers=h)
    assert r.status_code == 201, r.text
    return r.json()


def _jf_user(username: str) -> dict[str, Any]:
    return next(u for u in JF["users"].values() if u["Name"] == username)


async def _items(client: AsyncClient, h: dict[str, str]) -> list[dict[str, Any]]:
    return (await client.get("/api/shares", headers=h)).json()["items"]


async def test_create_guest_locks_down_the_jellyfin_account(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    body = await _invite(client, fake_jf, name="Mamie Élise", libraries=["lib-movies"])
    share = body["share"]
    assert share["username"] == "mamieelise" and share["state"] == "active"
    assert share["name"] == "Mamie Élise" and share["libraries"] == ["lib-movies"]
    assert re.fullmatch(r"([a-z2-9]{4}-){3}[a-z2-9]{4}", body["password"])
    assert body["invitation"] == (
        "Salut ! Pour regarder mes films et séries :\n"
        "1. Installe l'appli « Jellyfin » sur ta TV, ton téléphone ou ta tablette.\n"
        f"2. Serveur : https://{PUBLIC_HOST}\n"
        "3. Identifiant : mamieelise\n"
        f"4. Mot de passe : {body['password']}"
    )
    user = _jf_user("mamieelise")
    p = user["Policy"]
    assert user["password"] == body["password"]
    for right in (
        "IsAdministrator",
        "EnableContentDownloading",
        "EnableContentDeletion",
        "EnableMediaConversion",
        "EnableRemoteControlOfOtherUsers",
        "EnableSharedDeviceControl",
        "EnableLiveTvManagement",
        "EnableCollectionManagement",
        "EnableSubtitleManagement",
        "EnablePublicSharing",
    ):
        assert p[right] is False, right
    assert p["SyncPlayAccess"] == "None" and p["IsHidden"] is True
    assert p["EnableRemoteAccess"] is True and p["EnableMediaPlayback"] is True
    assert p["EnableAllFolders"] is False and p["EnabledFolders"] == ["lib-movies"]
    assert p["RemoteClientBitrateLimit"] == 8_000_000 and p["MaxActiveSessions"] == 2
    assert p["LoginAttemptsBeforeLockout"] == 5 and p["IsDisabled"] is False
    assert p["AuthenticationProviderId"]  # politique renvoyée en entier


async def test_overview_shape(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    JF["users"]["u-1"]["LastActivityDate"] = "2026-12-08T21:30:00Z"
    body = (await client.get("/api/shares", headers=fake_jf)).json()
    assert body["public_url"] == f"https://{PUBLIC_HOST}"
    assert body["jellyfin"] == {
        "configured": True,
        "reachable": True,
        "version": "10.10.3",
        "error": None,
        "known_proxies": False,
    }
    assert body["libraries"] == [
        {"id": "lib-movies", "name": "Films", "type": "movies"},
        {"id": "lib-shows", "name": "Séries", "type": "tvshows"},
    ]
    assert body["max_guests"] == 10
    assert body["defaults"] == {"max_bitrate": 8_000_000, "max_sessions": 2}
    (item,) = body["items"]
    assert item["username"] == "paul" and item["libraries"] == []
    assert item["last_activity"] == "2026-12-08T21:30:00Z" and item["expires_at"] is None
    assert item["disabled"] is False and item["state"] == "active" and item["created_at"]
    JF["proxies"] = ["172.18.0.2"]
    body = (await client.get("/api/shares", headers=fake_jf)).json()
    assert body["jellyfin"]["known_proxies"] is True


async def test_password_is_never_stored_or_listed(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    pw = (await _invite(client, fake_jf))["password"]
    assert pw not in (await client.get("/api/shares", headers=fake_jf)).text
    db = await _session()
    row = (await db.execute(select(GuestShare))).scalars().one()
    assert pw not in repr(vars(row))


async def test_create_refused_without_public_url(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code == 409 and "adresse" in r.json()["detail"].lower()
    assert set(JF["users"]) == {"u-admin"}


async def test_limit_of_ten_guests(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    for i in range(10):
        await _invite(client, fake_jf, name=f"Invité {i}")
    r = await client.post("/api/shares", json={"name": "De trop"}, headers=fake_jf)
    assert r.status_code == 409 and "10" in r.json()["detail"]
    assert len(JF["users"]) == 11  # admin + 10, pas de 11e compte


async def test_username_fallback_and_suffix(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    names = [
        (await _invite(client, fake_jf, name=n))["share"]["username"]
        for n in ("🎬", "日本", "Admin", "Paul", "paul")
    ]
    assert names == ["invite", "invite2", "admin2", "paul", "paul2"]


def test_slug_username_is_bounded() -> None:
    assert gs.slug_username("Jean-François de la Très Longue Lignée", set()) == (
        "jeanfrancoisdelatreslong"
    )
    assert gs.slug_username("Zoé", {"ZOE"}) == "zoe2"


async def test_validation(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    for bad in (
        {"name": "   "},
        {"name": "x" * 41},
        {"max_bitrate": 500},
        {"max_bitrate": "vite"},
        {"max_sessions": 0},
        {"max_sessions": 7},
        {"libraries": ["lib-inconnue"]},
        {"libraries": "lib-movies"},
        {"expires_at": "demain"},
        {"disabled": "oui"},
    ):
        r = await client.post("/api/shares", json={"name": "Paul", **bad}, headers=fake_jf)
        assert r.status_code == 422, bad
    assert set(JF["users"]) == {"u-admin"}


async def test_db_failure_removes_the_jellyfin_account(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    await _ready(client, fake_jf)

    async def boom(self: AsyncSession) -> None:
        raise RuntimeError("disque plein")

    monkeypatch.setattr(AsyncSession, "commit", boom)
    with pytest.raises(RuntimeError):
        await gs.create(await _session(), {"name": "Paul"})
    assert set(JF["users"]) == {"u-admin"}  # pas de compte orphelin


async def test_update_reapplies_policy(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, libraries=["lib-movies"]))["share"]
    patch = {
        "name": "Paulo",
        "libraries": [],
        "max_bitrate": 20_000_000,
        "max_sessions": 3,
        "disabled": True,
    }
    r = await client.patch(f"/api/shares/{share['id']}", json=patch, headers=fake_jf)
    assert r.status_code == 200
    updated = r.json()
    assert updated["name"] == "Paulo" and updated["username"] == "paul"
    assert updated["state"] == "suspended"
    p = _jf_user("paul")["Policy"]
    assert p["EnableAllFolders"] is True and p["EnabledFolders"] == []
    assert p["RemoteClientBitrateLimit"] == 20_000_000 and p["MaxActiveSessions"] == 3
    assert p["IsDisabled"] is True
    r = await client.patch(f"/api/shares/{share['id']}", json={"disabled": False}, headers=fake_jf)
    assert r.json()["state"] == "active" and _jf_user("paul")["Policy"]["IsDisabled"] is False
    r = await client.patch(f"/api/shares/{share['id']}", json={"max_sessions": 9}, headers=fake_jf)
    assert r.status_code == 422
    assert (await client.patch("/api/shares/999", json={}, headers=fake_jf)).status_code == 404


async def test_reset_password_changes_it_once(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    created = await _invite(client, fake_jf)
    r = await client.post(f"/api/shares/{created['share']['id']}/password", headers=fake_jf)
    assert r.status_code == 200
    new = r.json()["password"]
    assert new != created["password"] and _jf_user("paul")["password"] == new
    assert new in r.json()["invitation"] and "paul" in r.json()["invitation"]
    assert new not in (await client.get("/api/shares", headers=fake_jf)).text
    assert (await client.post("/api/shares/999/password", headers=fake_jf)).status_code == 404


async def test_delete_removes_account_and_row(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    r = await client.delete(f"/api/shares/{share['id']}", headers=fake_jf)
    assert r.status_code == 200 and r.json() == {"status": "ok"}
    assert set(JF["users"]) == {"u-admin"} and await _items(client, fake_jf) == []
    assert (await client.delete(f"/api/shares/{share['id']}", headers=fake_jf)).status_code == 404


async def test_delete_when_account_already_gone(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    del JF["users"]["u-1"]
    assert (await client.delete(f"/api/shares/{share['id']}", headers=fake_jf)).status_code == 200
    assert await _items(client, fake_jf) == []


async def test_delete_keeps_row_when_jellyfin_is_down(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    JF["down"] = True
    r = await client.delete(f"/api/shares/{share['id']}", headers=fake_jf)
    assert r.status_code == 502  # sinon le compte resterait actif sans plus apparaître ici
    JF["down"] = False
    assert len(await _items(client, fake_jf)) == 1


async def test_missing_account_state_and_conflict(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    del JF["users"]["u-1"]
    assert (await _items(client, fake_jf))[0]["state"] == "missing"
    r = await client.patch(f"/api/shares/{share['id']}", json={"max_sessions": 3}, headers=fake_jf)
    assert r.status_code == 409 and "Jellyfin" in r.json()["detail"]
    r = await client.post(f"/api/shares/{share['id']}/password", headers=fake_jf)
    assert r.status_code == 409


async def test_admin_account_is_never_touched(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    before = json.dumps(JF["users"]["u-admin"], sort_keys=True)
    share = (await _invite(client, fake_jf, name="Admin"))["share"]
    await client.patch(f"/api/shares/{share['id']}", json={"disabled": True}, headers=fake_jf)
    await client.post(f"/api/shares/{share['id']}/password", headers=fake_jf)
    await client.delete(f"/api/shares/{share['id']}", headers=fake_jf)
    assert json.dumps(JF["users"]["u-admin"], sort_keys=True) == before


async def test_jellyfin_errors_are_actionable(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    JF["version"] = "10.9.11"
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code == 409 and "10.10" in r.json()["detail"]
    JF["version"], JF["down"] = "10.10.3", True
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code == 502 and "ne répond pas" in r.json()["detail"]


async def test_guest_routes_refuse_tv_tokens(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    tv = await _tv(client, fake_jf)
    assert (await client.get("/api/shares", headers=tv)).status_code == 403
    assert (await client.post("/api/shares", json={"name": "X"}, headers=tv)).status_code == 403


# Cas limites (« Review Focus » du plan)


async def test_overview_survives_jellyfin_down(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    JF["down"] = True
    r = await client.get("/api/shares", headers=fake_jf)
    assert r.status_code == 200
    body = r.json()
    assert body["jellyfin"]["reachable"] is False and body["jellyfin"]["error"]
    assert body["libraries"] == []
    assert [i["state"] for i in body["items"]] == ["unknown"]


async def test_overview_without_jellyfin_service(
    client: AsyncClient, auth_headers: dict[str, str]
) -> None:
    body = (await client.get("/api/shares", headers=auth_headers)).json()
    assert body["jellyfin"]["configured"] is False and body["jellyfin"]["error"]
    assert body["items"] == []


async def test_removed_library_never_widens_access(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, libraries=["lib-movies"]))["share"]
    JF["libraries"] = [lib for lib in JF["libraries"] if lib["ItemId"] != "lib-movies"]
    r = await client.patch(f"/api/shares/{share['id']}", json={"max_sessions": 3}, headers=fake_jf)
    assert r.status_code == 200
    p = _jf_user("paul")["Policy"]
    assert p["EnableAllFolders"] is False and p["EnabledFolders"] == []


def test_is_expired_naive_and_aware() -> None:
    past = datetime(2026, 1, 1)
    assert gs.is_expired(GuestShare(expires_at=past))
    assert gs.is_expired(GuestShare(expires_at=past.replace(tzinfo=UTC)))
    assert not gs.is_expired(GuestShare(expires_at=None))
    soon = datetime.now(UTC) + timedelta(hours=1)
    assert not gs.is_expired(GuestShare(expires_at=soon))
    assert not gs.is_expired(GuestShare(expires_at=soon.replace(tzinfo=None)))


async def test_extending_expiry_reactivates(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, expires_at=PAST))["share"]
    assert share["state"] == "expired" and _jf_user("paul")["Policy"]["IsDisabled"] is True
    url = f"/api/shares/{share['id']}"
    r = await client.patch(url, json={"expires_at": None}, headers=fake_jf)
    assert r.json()["state"] == "active" and r.json()["expires_at"] is None
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False
    # Suspendu à la main ET expiré : repousser la date ne le réactive pas.
    await client.patch(url, json={"expires_at": PAST, "disabled": True}, headers=fake_jf)
    r = await client.patch(url, json={"expires_at": None}, headers=fake_jf)
    assert r.json()["state"] == "suspended"
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True


# ── Expiration automatique ──────────────────────────────────────


async def test_expiry_task_disables_only_expired_guests(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf, name="Paul")
    await _invite(client, fake_jf, name="Léa")
    db = await _session()
    # La date passe pendant que personne ne regarde : écrite en base, sans PATCH.
    row = (
        (await db.execute(select(GuestShare).where(GuestShare.jellyfin_username == "paul")))
        .scalars()
        .one()
    )
    row.expires_at = datetime.now(UTC) - timedelta(minutes=1)
    await db.commit()
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False

    assert await gs.enforce_expiry(await _session()) == 1
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    assert _jf_user("lea")["Policy"]["IsDisabled"] is False
    calls = JF["policy_calls"]
    assert await gs.enforce_expiry(await _session()) == 0  # déjà coupé : rien à écrire
    assert JF["policy_calls"] == calls
    states = {i["username"]: i["state"] for i in await _items(client, fake_jf)}
    assert states == {"paul": "expired", "lea": "active"}


async def test_expiry_task_survives_jellyfin_down_and_missing_account(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf, name="Paul", expires_at=PAST)
    await _invite(client, fake_jf, name="Léa", expires_at=PAST)
    _jf_user("lea")["Policy"]["IsDisabled"] = False  # réactivée à la main dans Jellyfin
    del JF["users"]["u-1"]  # et Paul supprimé à la main
    assert await gs.enforce_expiry(await _session()) == 1  # Léa recoupée, Paul ignoré
    JF["down"] = True
    assert await gs.enforce_expiry(await _session()) == 0  # pas d'exception


async def test_expiry_task_makes_no_call_without_expired_guest(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    hits = JF["hits"]
    assert await gs.enforce_expiry(await _session()) == 0
    assert JF["hits"] == hits  # Jellyfin n'est même pas interrogé


def test_expiry_job_is_registered() -> None:
    scheduler = AsyncIOScheduler()
    guest_shares_task.register(scheduler)
    job = scheduler.get_job("guest_shares_expiry")
    assert job is not None and job.trigger.interval == timedelta(minutes=15)


# ── Corrections issues de la relecture finale ───────────────────


async def test_expiry_with_offset_is_stored_as_the_same_instant(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    """SQLite oublie le fuseau : on convertit en UTC avant d'écrire, sinon
    23:59 à UTC+5 serait relu comme 23:59 UTC (5 h d'accès en trop)."""
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, expires_at="2030-12-15T23:59:59+05:00"))["share"]
    assert share["expires_at"] == "2030-12-15T18:59:59+00:00"
    assert (await _items(client, fake_jf))[0]["expires_at"] == "2030-12-15T18:59:59+00:00"


async def test_overview_survives_a_non_json_answer(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    JF["html"] = True
    r = await client.get("/api/shares", headers=fake_jf)
    assert r.status_code == 200
    body = r.json()
    assert body["jellyfin"]["reachable"] is False and "Jellyfin" in body["jellyfin"]["error"]
    assert [i["state"] for i in body["items"]] == ["unknown"]
    r = await client.post("/api/shares", json={"name": "Léa"}, headers=fake_jf)
    assert r.status_code == 502


async def test_account_locked_by_jellyfin_is_shown_and_can_be_unlocked(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    """Après 5 mots de passe faux, Jellyfin désactive le compte de lui-même :
    ArrMada ne doit pas continuer d'afficher « Actif »."""
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    _jf_user("paul")["Policy"]["IsDisabled"] = True
    assert (await _items(client, fake_jf))[0]["state"] == "locked"
    r = await client.patch(f"/api/shares/{share['id']}", json={"disabled": False}, headers=fake_jf)
    assert r.status_code == 200
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False
    assert (await _items(client, fake_jf))[0]["state"] == "active"


async def test_unlisted_rights_are_closed_too(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    p = _jf_user("paul")["Policy"]
    assert p["EnableAllChannels"] is False and p["EnabledChannels"] == []
    assert p["EnableSyncTranscoding"] is False


async def test_policy_failure_removes_the_jellyfin_account(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    await _ready(client, fake_jf)

    async def refuse(*_a: Any, **_k: Any) -> None:
        raise ju.JellyfinError("http", "Jellyfin a refusé la demande (erreur 500).")

    monkeypatch.setattr(ju, "set_policy", refuse)
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code == 502
    assert set(JF["users"]) == {"u-admin"}  # jamais de compte aux droits par défaut
    assert await _items(client, fake_jf) == []


# ── Partage titre par titre : périmètre, droits, validation ─────

DUNE = {"type": "movie", "id": 438631, "title": "Dune", "year": 2021}
EXPANSE = {"type": "series", "id": 280619, "title": "The Expanse", "year": 2015}
ABSENT = {"type": "movie", "id": 999, "title": "Pas encore là", "year": 2027}


async def _patch(client: AsyncClient, h: dict[str, str], share_id: int, **data: Any) -> Any:
    return await client.patch(f"/api/shares/{share_id}", json=data, headers=h)


def _bare(titles: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """La sélection telle qu'enregistrée, sans l'indicateur calculé `available`."""
    return [{k: v for k, v in t.items() if k != "available"} for t in titles]


async def test_titles_scope_restricts_by_tag(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, scope="titles"))["share"]
    assert share["scope"] == "titles" and share["titles"] == []
    p = _jf_user("paul")["Policy"]
    # Sélection vide : l'étiquette est déjà exigée, l'invité ne voit rien (jamais tout).
    assert p["AllowedTags"] == ["arrmada-invite-u-1"]
    assert p["EnableAllFolders"] is True and p["EnabledFolders"] == []


async def test_other_scopes_always_write_empty_allowed_tags(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf))["share"]
    assert share["scope"] == "all"
    assert _jf_user("paul")["Policy"]["AllowedTags"] == []


async def test_leaving_titles_scope_clears_allowed_tags(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    r = await _patch(client, fake_jf, sid, scope="libraries", libraries=["lib-movies"])
    assert r.status_code == 200 and r.json()["scope"] == "libraries"
    p = _jf_user("paul")["Policy"]
    assert p["AllowedTags"] == [] and p["EnabledFolders"] == ["lib-movies"]
    assert p["EnableAllFolders"] is False
    r = await _patch(client, fake_jf, sid, scope="all")
    assert r.json()["scope"] == "all"
    p = _jf_user("paul")["Policy"]
    assert p["AllowedTags"] == [] and p["EnableAllFolders"] is True and p["EnabledFolders"] == []


async def test_scope_is_deduced_for_existing_guests(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf, libraries=["lib-movies"]))["share"]["id"]
    await _invite(client, fake_jf, name="Léa")
    # Lignes d'avant cette fonction : la colonne `scope` y est vide.
    db = await _session()
    for row in (await db.execute(select(GuestShare))).scalars().all():
        row.scope = None
    await db.commit()
    scopes = {i["username"]: i["scope"] for i in await _items(client, fake_jf)}
    assert scopes == {"paul": "libraries", "lea": "all"}
    assert (await _patch(client, fake_jf, sid, max_sessions=3)).status_code == 200
    p = _jf_user("paul")["Policy"]
    assert p["EnabledFolders"] == ["lib-movies"] and p["EnableAllFolders"] is False
    assert p["AllowedTags"] == [] and p["MaxActiveSessions"] == 3


async def test_titles_validation(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    for bad in (
        {"scope": "tout"},
        {"scope": None},
        {"titles": "dune"},
        {"titles": ["dune"]},
        {"titles": [{**DUNE, "type": "episode"}]},
        {"titles": [{**DUNE, "id": 0}]},
        {"titles": [{**DUNE, "id": "x"}]},
        {"titles": [{**DUNE, "id": True}]},
        {"titles": [{**DUNE, "title": ""}]},
        {"titles": [{**DUNE, "title": "x" * 201}]},
        {"titles": [{**DUNE, "year": "2021"}]},
        {"titles": [DUNE, DUNE]},
        {"titles": [{**DUNE, "id": n} for n in range(1, 502)]},
        {"scope": "libraries"},  # aucune bibliothèque cochée
        {"scope": "libraries", "libraries": []},
    ):
        r = await _patch(client, fake_jf, sid, **bad)
        assert r.status_code == 422, bad
        assert r.json()["detail"]
    # Un titre pas encore dans la médiathèque est accepté ; l'année est facultative.
    r = await _patch(client, fake_jf, sid, titles=[ABSENT, {**EXPANSE, "year": None}])
    assert r.status_code == 200
    assert _bare(r.json()["titles"]) == [ABSENT, {**EXPANSE, "year": None}]
    # Même identifiant, types différents : ce sont deux titres distincts.
    same_id = [DUNE, {**EXPANSE, "id": DUNE["id"]}]
    assert (await _patch(client, fake_jf, sid, titles=same_id)).status_code == 200
    # 500 pile : accepté.
    many = [{**DUNE, "id": n} for n in range(1, 501)]
    assert (await _patch(client, fake_jf, sid, titles=many)).status_code == 200


async def test_titles_are_kept_when_scope_changes(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    await _patch(client, fake_jf, sid, titles=[DUNE])
    assert (await _patch(client, fake_jf, sid, scope="all")).json()["scope"] == "all"
    back = (await _patch(client, fake_jf, sid, scope="titles")).json()
    assert back["scope"] == "titles" and _bare(back["titles"]) == [DUNE]
    assert _jf_user("paul")["Policy"]["AllowedTags"] == ["arrmada-invite-u-1"]


async def test_libraries_without_scope_never_leaves_titles_scope(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    r = await _patch(client, fake_jf, sid, libraries=[])
    assert r.json()["scope"] == "titles"
    assert _jf_user("paul")["Policy"]["AllowedTags"] == ["arrmada-invite-u-1"]


def test_blocked_reason_disables_the_account() -> None:
    share = GuestShare(
        jellyfin_user_id="u-1",
        libraries=[],
        blocked_reason="fuite",
        disabled=False,
        max_bitrate=1,
        max_sessions=1,
    )
    assert gs.guest_policy(share, set())["IsDisabled"] is True
    share.blocked_reason = None
    assert gs.guest_policy(share, set())["IsDisabled"] is False


# ── Partage titre par titre : étiquettes, mesure, rattrapage ────


def _tags(item_id: str) -> list[str]:
    return JF["items"][item_id]["Tags"]


def _tagged(tag: str = "arrmada-invite-u-1") -> set[str]:
    """Identifiants des éléments Jellyfin qui portent l'étiquette."""
    return {i["Id"] for i in JF["items"].values() if tag in i["Tags"]}


async def _titles_guest(client: AsyncClient, h: dict[str, str], **data: Any) -> int:
    await _ready(client, h)
    return (await _invite(client, h, scope="titles", **data))["share"]["id"]


async def _maintain() -> dict[str, int]:
    return await gs.maintain(await _session())


async def test_selecting_titles_tags_them_in_jellyfin(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    r = await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE, ABSENT])
    assert r.status_code == 200 and r.json()["sync"] == "ok"
    assert _tags("mov-dune") == [
        "famille",
        "arrmada-invite-u-1",
    ]  # étiquette du propriétaire gardée
    assert _tagged() == {"mov-dune", "ser-expanse"}
    assert [t["available"] for t in r.json()["titles"]] == [True, True, False]
    listed = (await _items(client, fake_jf))[0]
    assert [t["available"] for t in listed["titles"]] == [True, True, False]
    assert listed["state"] == "active" and listed["blocked_reason"] is None
    assert await ju.visible_media_count(JF_URL, "j-key", "u-1") == 2


async def test_removing_a_title_untags_it(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE])
    await _patch(client, fake_jf, sid, titles=[EXPANSE])
    assert _tags("mov-dune") == ["famille"] and _tagged() == {"ser-expanse"}


async def test_policy_is_applied_before_tags(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf))["share"]["id"]  # voit tout
    JF["log"].clear()
    await _patch(client, fake_jf, sid, scope="titles", titles=[DUNE])
    # D'abord la restriction, ensuite seulement les étiquettes : jamais l'inverse.
    assert JF["log"][0] == "policy:u-1" and "tag:mov-dune" in JF["log"][1:]
    assert _jf_user("paul")["Policy"]["AllowedTags"] == ["arrmada-invite-u-1"]


async def test_leaving_titles_scope_removes_tags(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE])
    JF["log"].clear()
    r = await _patch(client, fake_jf, sid, scope="all")
    assert r.json()["sync"] == "ok" and _tagged() == set()
    assert JF["log"][0] == "policy:u-1"  # droits changés avant de retirer les étiquettes
    assert _bare(r.json()["titles"]) == [DUNE, EXPANSE]  # sélection gardée pour y revenir
    assert [t["available"] for t in r.json()["titles"]] == [None, None]


async def test_delete_guest_removes_its_tags(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE])
    assert (await client.delete(f"/api/shares/{sid}", headers=fake_jf)).status_code == 200
    assert _tagged() == set() and _tags("mov-dune") == ["famille"]


async def test_delete_succeeds_even_if_tags_cannot_be_removed(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    JF["fail_item_posts"] = {"mov-dune"}
    assert (await client.delete(f"/api/shares/{sid}", headers=fake_jf)).status_code == 200
    assert await _items(client, fake_jf) == [] and "u-1" not in JF["users"]


async def test_replaced_movie_is_retagged_by_maintenance(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    # Radarr remplace le fichier : Jellyfin crée une fiche neuve, sans étiquette.
    del JF["items"]["mov-dune"]
    JF["items"]["mov-dune-2"] = _item("mov-dune-2", "Movie", "Dune", "Tmdb", "438631", [])
    assert await _maintain() == {"expired": 0, "synced": 1, "pending": 0}
    assert _tagged() == {"mov-dune-2"}


async def test_duplicate_title_is_tagged_everywhere(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["items"]["mov-dune-4k"] = _item("mov-dune-4k", "Movie", "Dune", "Tmdb", "438631", [])
    r = await _patch(client, fake_jf, sid, titles=[DUNE])
    assert _tagged() == {"mov-dune", "mov-dune-4k"}
    # Deux fiches pour un titre choisi : ce n'est pas une fuite.
    assert r.json()["state"] == "active" and r.json()["blocked_reason"] is None


async def test_title_downloaded_later_becomes_available(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    r = await _patch(client, fake_jf, sid, titles=[ABSENT])
    assert r.json()["titles"][0]["available"] is False
    JF["items"]["mov-new"] = _item("mov-new", "Movie", "Pas encore là", "Tmdb", "999", [])
    await _maintain()
    assert _tagged() == {"mov-new"}
    assert (await _items(client, fake_jf))[0]["titles"][0]["available"] is True


async def test_partial_failure_is_saved_and_reported(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["fail_item_posts"] = {"mov-dune"}
    r = await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE])
    assert r.status_code == 200 and r.json()["sync"] == "pending"
    assert _bare(r.json()["titles"]) == [DUNE, EXPANSE]  # la sélection voulue est enregistrée
    assert [t["available"] for t in r.json()["titles"]] == [False, True]
    assert _tagged() == {"ser-expanse"}  # un échec n'arrête pas les autres
    assert await _maintain() == {"expired": 0, "synced": 0, "pending": 1}
    JF["fail_item_posts"] = set()
    assert await _maintain() == {"expired": 0, "synced": 1, "pending": 0}
    assert _tagged() == {"mov-dune", "ser-expanse"}


async def test_index_failure_is_pending_but_policy_is_applied(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    await _ready(client, fake_jf)
    sid = (await _invite(client, fake_jf))["share"]["id"]

    async def broken(base: str, key: str) -> list[dict[str, Any]]:
        raise ju.JellyfinError("http", "index illisible")

    monkeypatch.setattr(ju, "list_media_items", broken)
    r = await _patch(client, fake_jf, sid, scope="titles", titles=[DUNE])
    assert r.status_code == 200 and r.json()["sync"] == "pending"
    assert _jf_user("paul")["Policy"]["AllowedTags"] == ["arrmada-invite-u-1"]
    assert r.json()["titles"][0]["available"] is None


async def test_leak_blocks_the_account_then_reopens(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["leak"] = True  # ce Jellyfin ignore la restriction : l'invité verrait tout
    r = await _patch(client, fake_jf, sid, titles=[DUNE])
    assert r.status_code == 200 and r.json()["state"] == "blocked"
    assert "coupé par sécurité" in r.json()["blocked_reason"]
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    listed = (await _items(client, fake_jf))[0]
    assert listed["state"] == "blocked" and listed["blocked_reason"]
    await _maintain()  # la fuite persiste : toujours coupé
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    JF["leak"] = False
    await _maintain()
    listed = (await _items(client, fake_jf))[0]
    assert listed["state"] == "active" and listed["blocked_reason"] is None
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False


async def test_leaving_titles_scope_lifts_the_block(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["leak"] = True
    await _patch(client, fake_jf, sid, titles=[DUNE])
    r = await _patch(client, fake_jf, sid, scope="all")  # le propriétaire assume « tout »
    assert r.json()["state"] == "active" and r.json()["blocked_reason"] is None
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False


async def test_failed_measure_blocks_nothing(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["count_error"] = True
    r = await _patch(client, fake_jf, sid, titles=[DUNE])
    assert r.status_code == 200 and r.json()["state"] == "active"
    assert r.json()["sync"] == "ok" and _tagged() == {"mov-dune"}
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False


async def test_new_titles_guest_is_blocked_at_once_on_a_leaking_jellyfin(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    JF["leak"] = True
    share = (await _invite(client, fake_jf, scope="titles"))["share"]
    assert share["state"] == "blocked" and share["sync"] == "ok"
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True


async def test_maintain_is_quiet_without_titles_guests(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    await _invite(client, fake_jf)
    hits = JF["hits"]
    assert await _maintain() == {"expired": 0, "synced": 0, "pending": 0}
    assert JF["hits"] == hits


async def test_maintain_survives_jellyfin_down(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    JF["down"] = True
    assert await _maintain() == {"expired": 0, "synced": 0, "pending": 1}
    JF["down"] = False
    del JF["users"]["u-1"]  # compte supprimé à la main dans Jellyfin
    assert await _maintain() == {"expired": 0, "synced": 0, "pending": 1}


async def test_maintain_reads_the_index_once(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    for name in ("Paul", "Léa", "Tom"):
        sid = (await _invite(client, fake_jf, name=name, scope="titles"))["share"]["id"]
        await _patch(client, fake_jf, sid, titles=[DUNE])
    assert _tags("mov-dune") == ["famille"] + [f"arrmada-invite-u-{n}" for n in (1, 2, 3)]
    JF["item_lists"] = 0
    posts, policies = JF["item_posts"], JF["policy_calls"]
    assert await _maintain() == {"expired": 0, "synced": 3, "pending": 0}
    assert JF["item_lists"] == 1
    # Tout est déjà en ordre : la passe ne réécrit rien.
    assert JF["item_posts"] == posts and JF["policy_calls"] == policies


async def test_maintain_does_not_unlock_an_account_locked_by_jellyfin(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    _jf_user("paul")["Policy"]["IsDisabled"] = True  # 5 mots de passe faux
    await _maintain()
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    assert (await _items(client, fake_jf))[0]["state"] == "locked"


async def test_maintain_restores_a_wiped_restriction(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    _jf_user("paul")["Policy"]["AllowedTags"] = []  # effacée à la main dans Jellyfin
    await _maintain()
    assert _jf_user("paul")["Policy"]["AllowedTags"] == ["arrmada-invite-u-1"]


async def test_maintain_cuts_expired_titles_guests(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    db = await _session()
    row = (await db.execute(select(GuestShare))).scalars().one()
    row.expires_at = datetime.now(UTC) - timedelta(minutes=1)
    await db.commit()
    assert (await _maintain())["expired"] == 1
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    assert _tagged() == {"mov-dune"}  # la sélection reste prête pour une prolongation


async def test_scheduled_tick_runs_the_maintenance(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    calls: list[int] = []

    async def fake_maintain(db: AsyncSession) -> dict[str, int]:
        calls.append(1)
        return {"expired": 0, "synced": 0, "pending": 0}

    monkeypatch.setattr(gs, "maintain", fake_maintain)
    await guest_shares_task._tick()
    assert calls == [1]


# ── Corrections issues de la relecture du partage titre par titre ──


async def test_failed_untag_cuts_the_account_until_fixed(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE, EXPANSE])
    JF["fail_item_posts"] = {"mov-dune"}  # le retrait de l'étiquette de Dune échoue
    r = await _patch(client, fake_jf, sid, titles=[EXPANSE])
    # Dune reste visible alors qu'il n'est plus choisi : mieux vaut couper que le laisser voir.
    assert r.json()["sync"] == "pending" and r.json()["state"] == "blocked"
    assert _jf_user("paul")["Policy"]["IsDisabled"] is True
    JF["fail_item_posts"] = set()
    assert await _maintain() == {"expired": 0, "synced": 1, "pending": 0}
    assert _tagged() == {"ser-expanse"}
    assert (await _items(client, fake_jf))[0]["state"] == "active"
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False


async def test_item_that_cannot_be_read_is_not_reported_as_done(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    sid = await _titles_guest(client, fake_jf)

    async def gone(*args: Any) -> bool:
        return False  # Jellyfin répond 404 à la lecture de la fiche

    monkeypatch.setattr(ju, "set_item_tag", gone)
    r = await _patch(client, fake_jf, sid, titles=[DUNE])
    assert r.json()["sync"] == "pending" and _tagged() == set()
    assert await _maintain() == {"expired": 0, "synced": 0, "pending": 1}


async def test_failed_reopening_is_retried(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    sid = await _titles_guest(client, fake_jf)
    JF["leak"] = True
    await _patch(client, fake_jf, sid, titles=[DUNE])
    JF["leak"] = False
    real = ju.set_policy

    async def broken(*args: Any) -> None:
        raise ju.JellyfinError("http", "panne")

    monkeypatch.setattr(ju, "set_policy", broken)
    await _maintain()  # la fuite a cessé mais la réouverture échoue
    listed = (await _items(client, fake_jf))[0]
    assert listed["state"] == "blocked" and _jf_user("paul")["Policy"]["IsDisabled"] is True
    monkeypatch.setattr(ju, "set_policy", real)
    await _maintain()
    assert (await _items(client, fake_jf))[0]["state"] == "active"
    assert _jf_user("paul")["Policy"]["IsDisabled"] is False


async def test_maintain_uses_fresh_rows(
    client: AsyncClient, fake_jf: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    sid = await _titles_guest(client, fake_jf)
    await _patch(client, fake_jf, sid, titles=[DUNE])
    real = ju.list_libraries

    async def slow_libraries(base: str, key: str) -> list[dict[str, str]]:
        # Pendant la passe, le propriétaire repasse l'invité sur « tout ».
        monkeypatch.setattr(ju, "list_libraries", real)
        assert (await _patch(client, fake_jf, sid, scope="all")).status_code == 200
        return await real(base, key)

    monkeypatch.setattr(ju, "list_libraries", slow_libraries)
    await _maintain()
    p = _jf_user("paul")["Policy"]
    assert p["AllowedTags"] == [] and _tagged() == set()  # la passe n'a pas rejoué l'ancien état


async def test_client_index_accepts_lowercase_provider_keys(fake_jf: dict[str, str]) -> None:
    JF["items"]["mov-up"]["ProviderIds"] = {"tmdb": "14160"}
    JF["items"]["mov-x"] = _item("mov-x", "Movie", "Sans identifiant", "Imdb", "tt1", [])
    items = {i["id"]: i for i in await ju.list_media_items(JF_URL, "j-key")}
    assert items["mov-up"]["provider_id"] == "14160" and items["mov-x"]["provider_id"] == ""


# ── Listes de titres réutilisables entre invités ────────────────

UP = {"type": "movie", "id": 14160, "title": "Là-haut", "year": 2009}


async def _new_list(client: AsyncClient, h: dict[str, str], name: str, *titles: dict) -> int:
    r = await client.post(
        "/api/shares/lists", json={"name": name, "titles": list(titles)}, headers=h
    )
    assert r.status_code == 201, r.text
    return r.json()["id"]


async def _overview(client: AsyncClient, h: dict[str, str]) -> dict[str, Any]:
    return (await client.get("/api/shares", headers=h)).json()


async def test_list_crud_and_overview(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    lid = await _new_list(client, fake_jf, " Dessins animés ", UP)
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    assert (await _patch(client, fake_jf, sid, lists=[lid])).json()["lists"] == [lid]
    data = await _overview(client, fake_jf)
    assert data["lists"] == [{"id": lid, "name": "Dessins animés", "titles": [UP], "guests": 1}]
    assert data["items"][0]["lists"] == [lid]
    r = await client.patch(f"/api/shares/lists/{lid}", json={"name": "Enfants"}, headers=fake_jf)
    assert r.status_code == 200 and r.json()["name"] == "Enfants" and r.json()["titles"] == [UP]
    assert (
        await client.patch("/api/shares/lists/999", json={}, headers=fake_jf)
    ).status_code == 404
    assert (await client.delete("/api/shares/lists/999", headers=fake_jf)).status_code == 404


async def test_list_validation(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    await _ready(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants")
    for bad in (
        {"name": "  "},
        {"name": "x" * 41},
        {"name": "enfants"},  # existe déjà (casse ignorée)
        {"name": "Autre", "titles": [{**UP, "type": "episode"}]},
        {"name": "Autre", "titles": [UP, UP]},
    ):
        r = await client.post("/api/shares/lists", json=bad, headers=fake_jf)
        assert r.status_code == 422, bad
    # Renommer une liste avec son propre nom n'est pas un doublon.
    r = await client.patch(f"/api/shares/lists/{lid}", json={"name": "ENFANTS"}, headers=fake_jf)
    assert r.status_code == 200
    sid = (await _invite(client, fake_jf, scope="titles"))["share"]["id"]
    for bad_lists in ([999], "1", [lid, lid], ["x"], [True]):
        assert (await _patch(client, fake_jf, sid, lists=bad_lists)).status_code == 422, bad_lists
    for _ in range(19):
        await _new_list(client, fake_jf, f"Liste {_}")
    r = await client.post("/api/shares/lists", json={"name": "De trop"}, headers=fake_jf)
    assert r.status_code == 409


async def test_guest_sees_own_titles_plus_its_lists(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants", UP, EXPANSE)
    r = await _patch(client, fake_jf, sid, titles=[DUNE], lists=[lid])
    assert r.status_code == 200 and r.json()["sync"] == "ok"
    assert _tagged() == {"mov-dune", "mov-up", "ser-expanse"}
    assert r.json()["state"] == "active"  # les titres des listes ne sont pas une fuite
    assert _bare(r.json()["titles"]) == [DUNE]  # ses titres propres restent distincts des listes
    await _patch(client, fake_jf, sid, lists=[])
    assert _tagged() == {"mov-dune"}


async def test_editing_a_list_updates_every_subscriber(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    await _ready(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants", UP)
    for name in ("Paul", "Léa"):
        sid = (await _invite(client, fake_jf, name=name, scope="titles"))["share"]["id"]
        await _patch(client, fake_jf, sid, lists=[lid])
    await _invite(client, fake_jf, name="Tom", scope="titles")  # pas abonné
    assert _tagged("arrmada-invite-u-1") == _tagged("arrmada-invite-u-2") == {"mov-up"}
    policies = JF["policy_calls"]
    r = await client.patch(f"/api/shares/lists/{lid}", json={"titles": [DUNE]}, headers=fake_jf)
    assert r.status_code == 200 and r.json()["sync"] == "ok"
    assert _tagged("arrmada-invite-u-1") == _tagged("arrmada-invite-u-2") == {"mov-dune"}
    assert _tagged("arrmada-invite-u-3") == set()
    assert JF["policy_calls"] == policies  # les droits ne bougent pas : seules les étiquettes
    assert _tags("mov-dune")[0] == "famille"


async def test_list_edit_partial_failure_is_caught_up(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants")
    await _patch(client, fake_jf, sid, lists=[lid])
    JF["fail_item_posts"] = {"mov-up"}
    r = await client.patch(f"/api/shares/lists/{lid}", json={"titles": [UP]}, headers=fake_jf)
    assert r.status_code == 200 and r.json()["sync"] == "pending" and r.json()["titles"] == [UP]
    JF["fail_item_posts"] = set()
    assert await _maintain() == {"expired": 0, "synced": 1, "pending": 0}
    assert _tagged() == {"mov-up"}


async def test_deleting_a_list_unsubscribes_and_untags(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants", UP)
    await _patch(client, fake_jf, sid, titles=[DUNE], lists=[lid])
    assert (await client.delete(f"/api/shares/lists/{lid}", headers=fake_jf)).status_code == 200
    data = await _overview(client, fake_jf)
    assert data["lists"] == [] and data["items"][0]["lists"] == []
    assert _tagged() == {"mov-dune"}


async def test_lists_are_ignored_outside_titles_scope(
    client: AsyncClient, fake_jf: dict[str, str]
) -> None:
    sid = await _titles_guest(client, fake_jf)
    lid = await _new_list(client, fake_jf, "Enfants", UP)
    await _patch(client, fake_jf, sid, lists=[lid])
    r = await _patch(client, fake_jf, sid, scope="all")
    assert _tagged() == set() and r.json()["lists"] == [lid]  # abonnement gardé pour y revenir
    await client.patch(f"/api/shares/lists/{lid}", json={"titles": [UP, DUNE]}, headers=fake_jf)
    assert _tagged() == set()
    await _patch(client, fake_jf, sid, scope="titles")
    assert _tagged() == {"mov-up", "mov-dune"}


async def test_list_routes_refuse_tv_tokens(client: AsyncClient, fake_jf: dict[str, str]) -> None:
    tv = await _tv(client, fake_jf)
    assert (
        await client.post("/api/shares/lists", json={"name": "x"}, headers=tv)
    ).status_code == 403


# ── Constaté sur un vrai Jellyfin : une fiche ne se lit qu'au nom d'un utilisateur ──


async def test_items_are_read_on_behalf_of_an_administrator(fake_jf: dict[str, str]) -> None:
    assert await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "t", True) is True
    assert _tags("mov-dune") == ["famille", "t"]
    assert set(JF["item_readers"]) == {"admin"}  # jamais au nom d'un invité
    hits = JF["hits"]
    await ju.set_item_tag(JF_URL, "j-key", "mov-up", "t", True)
    assert JF["hits"] == hits + 2  # lecture + écriture : l'administrateur n'est cherché qu'une fois


async def test_reader_is_found_again_when_the_administrator_changes(
    fake_jf: dict[str, str],
) -> None:
    await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "t", True)
    # L'administrateur retenu est supprimé, un autre le remplace.
    JF["users"]["u-boss"] = {**JF["users"].pop("u-admin"), "Id": "u-boss", "Name": "boss"}
    assert await ju.set_item_tag(JF_URL, "j-key", "mov-up", "t", True) is True
    assert _tags("mov-up") == ["t"] and JF["item_readers"][-1] == "boss"


async def test_no_usable_administrator_is_an_explicit_error(fake_jf: dict[str, str]) -> None:
    JF["users"]["u-admin"]["Policy"]["IsDisabled"] = True
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "t", True)
    assert "administrateur" in exc.value.message
