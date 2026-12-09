"""Partages (ADR-024) : invités = comptes Jellyfin aux droits verrouillés."""

from __future__ import annotations

import json
import re
from collections.abc import AsyncGenerator
from typing import Any

import httpx
import pytest
from httpx import AsyncClient

from app.services import guest_shares as gs
from app.services import jellyfin_users as ju
from app.services.devices import pairings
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
        seq=0,
    )


def _public_user(user: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in user.items() if k != "password"}


def _jf_handle(request: httpx.Request) -> httpx.Response:
    """Faux Jellyfin à état : comptes, droits, bibliothèques (API d'administration)."""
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
    m = re.fullmatch(r"/Users/([^/]+)(/Policy)?", path)
    if m:
        uid = m.group(1)
        if uid not in users:
            return httpx.Response(404)
        if m.group(2) and method == "POST":
            JF["policy_calls"] += 1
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
