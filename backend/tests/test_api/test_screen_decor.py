"""Décor des écrans d'appoint (ADR-026) : maison, salle obscure, ambiances."""

from __future__ import annotations

from datetime import UTC, date, datetime
from typing import Any

import httpx
import pytest
from httpx import AsyncClient
from pydantic import ValidationError

from app.services import ambient_tonight, homeassistant
from app.services.devices import device_may_call, pairings
from app.services.homeassistant import HomeAssistantClient
from app.services.screen_decor import Decor, decor_view, scene_order
from app.services.screen_layout import ScreenLayout, dump, load
from app.utils.cache import cache

TODAY = date(2026, 12, 21)

MAISON = {
    "kind": "house",
    "lights": [
        {"spot": "etage_gauche", "name": "Chambre 1", "entity": "light.chambre_1"},
        {"spot": "rdc_droite", "name": "Cuisine", "entity": "light.cuisine"},
        {"spot": "veranda", "name": "Véranda", "entity": "light.veranda"},
    ],
    "alarm": "alarm_control_panel.maison",
    "car": "device_tracker.voiture",
    "tempo_today": "sensor.tempo_jour",
    "tempo_tomorrow": "sensor.tempo_demain",
    "bins": [
        {"name": "Bac vert", "entity": "sensor.ordures", "done": "input_boolean.vert_sorti"},
        {"name": "Bac jaune", "entity": "sensor.emballages"},
    ],
    "holidays": "binary_sensor.vacances",
    "school": [{"name": "Enfant 1", "entity": "sensor.premier_cours"}],
}
SALLE = {
    "kind": "cinema",
    "lights": [{"spot": "spot_1", "name": "Gauche", "entity": "light.spot_g"}],
    "scenes": [
        {"name": "Film", "entity": "scene.film"},
        {"name": "Entracte", "entity": "scene.entracte"},
    ],
    "scene_light": "light.cinema",
}


@pytest.fixture(autouse=True)
def _clean():
    pairings.clear()
    cache.invalidate_pattern("ambient:*")
    yield
    pairings.clear()
    cache.invalidate_pattern("ambient:*")


def _state(state: str, **attributes: Any) -> dict[str, Any]:
    return {"state": state, "attributes": attributes}


# ── Réglage ───────────────────────────────────────────────────


@pytest.mark.parametrize(
    "bad",
    [
        {"kind": "chateau"},
        {"lights": [{"spot": "grenier", "name": "x", "entity": "light.a"}]},
        {"lights": [{"spot": "veranda", "name": "x", "entity": "switch.a"}]},
        {
            "lights": [
                {"spot": "veranda", "name": "a", "entity": "light.a"},
                {"spot": "veranda", "name": "b", "entity": "light.b"},
            ]
        },
        {"scenes": [{"name": "Ouvrir", "entity": "lock.porte"}]},  # surtout pas une serrure
        {"scenes": [{"name": "Script", "entity": "script.tout"}]},
        {"scene_light": "switch.prise"},
        {"alarm": "light.a"},
        {"car": "light.a"},
        {"page": {"name": "Plan", "url": "javascript:alert(1)"}},
        {"page": {"name": "Plan", "url": "file:///etc/passwd"}},
        {"page": {"name": "Plan", "url": "http://moi:secret@192.168.1.2/"}},
        {"page": {"name": "Plan", "url": "/plan"}},
        {"page": {"name": "", "url": "http://192.168.1.2/"}},
        {"scene_url": "javascript:alert(1)"},
        {"scene_url": "http://moi:secret@192.168.1.2/"},
    ],
)
def test_bad_decors_are_refused(bad: dict) -> None:
    with pytest.raises(ValidationError):
        Decor.model_validate(bad)


def test_old_layouts_keep_the_plain_screen() -> None:
    """Un réglage enregistré avant le décor reste lisible et inchangé."""
    old = load('{"default":["clock"],"slots":[],"weather_entity":null,"home_entities":[]}')
    assert old.default == ["clock"] and old.decor.kind == "classic"
    saved = ScreenLayout.model_validate({"decor": MAISON})
    assert load(dump(saved)) == saved


# ── Valeurs envoyées à la tablette ────────────────────────────


def test_embedded_page() -> None:
    """Adresse transmise telle quelle, fragment compris ; absente si non réglée."""
    page = {"name": "Plan", "url": "http://192.168.1.2:8090/plan#cle=abc"}
    decor = Decor.model_validate({"kind": "house", "page": page})
    assert decor_view(decor, {}, TODAY)["page"] == page
    assert decor.entities() == []  # rien à demander à Home Assistant
    assert decor_view(Decor(kind="house"), {}, TODAY)["page"] is None


def test_house_drawn_by_a_local_page() -> None:
    """Adresse nettoyée, transmise au seul décor Maison ; vide = dessin d'ArrMada."""
    url = "http://192.168.1.2:8090/maison#carte=1&cle=abc"
    house = Decor.model_validate({"kind": "house", "scene_url": f" {url} "})
    assert decor_view(house, {}, TODAY)["scene_url"] == url
    assert house.entities() == []  # rien à demander à Home Assistant
    cinema = Decor.model_validate({"kind": "cinema", "scene_url": url})
    assert decor_view(cinema, {}, TODAY)["scene_url"] is None
    assert Decor.model_validate({"kind": "house", "scene_url": " "}).scene_url is None


def test_house_values() -> None:
    states = {
        "light.chambre_1": _state("on", rgb_color=[255, 120, 40], brightness=128),
        "light.cuisine": _state("off"),
        "light.veranda": _state("unavailable"),
        "alarm_control_panel.maison": _state("armed_home"),
        "device_tracker.voiture": _state("home", latitude=48.1, longitude=2.2),
        "sensor.tempo_jour": _state("Blanc"),
        "sensor.tempo_demain": _state("rouge"),
        "sensor.ordures": _state("2026-12-22"),
        "input_boolean.vert_sorti": _state("off"),
        "sensor.emballages": _state("2026-12-19"),  # collecte passée
        "binary_sensor.vacances": _state("on"),
        "sensor.premier_cours": _state("unknown"),
    }
    view = decor_view(Decor.model_validate(MAISON), states, TODAY)
    assert [(li["name"], li["state"]) for li in view["lights"]] == [
        ("Chambre 1", "on"),
        ("Cuisine", "off"),
        ("Véranda", "unavailable"),  # injoignable n'est pas éteinte
    ]
    assert view["lights"][0]["color"] == [255, 120, 40] and view["lights"][0]["level"] == 0.5
    assert view["car"] is True and view["alarm"] == "armed_home"
    assert (view["tempo_today"], view["tempo_tomorrow"]) == ("blanc", "rouge")
    assert view["bins"] == [{"name": "Bac vert", "date": "2026-12-22", "done": False}]
    assert view["holidays"] is True and view["school"] == [{"name": "Enfant 1", "value": None}]
    # Ni identifiant d'entité, ni position de la voiture
    text = str(view)
    assert "light." not in text and "sensor." not in text and "48.1" not in text


def test_house_without_home_assistant_invents_nothing() -> None:
    view = decor_view(Decor.model_validate(MAISON), {}, TODAY)
    assert {li["state"] for li in view["lights"]} == {"unavailable"}
    assert view["bins"] == [] and view["alarm"] is None and view["car"] is None
    assert view["tempo_today"] is None and view["holidays"] is None


def test_short_names_for_home_entities() -> None:
    layout = ScreenLayout.model_validate(
        {
            "home_entities": ["sensor.batterie"],
            "home_names": {
                "sensor.batterie": " Voiture ",
                "sensor.vide": "",
                "pas une entité": "x",
            },
        }
    )
    assert layout.home_names == {"sensor.batterie": "Voiture"}


# ── Ambiances : par rang, jamais par entité ───────────────────


def test_scene_order_only_knows_its_own_list() -> None:
    decor = Decor.model_validate(SALLE)
    assert scene_order(decor, {"scene": 1}) == ("scene/turn_on", "scene.entracte")
    assert scene_order(decor, {"off": True}) == ("light/turn_off", "light.cinema")
    for bad in ({}, {"scene": 2}, {"scene": -1}, {"scene": True}, {"scene": "scene.film"},
                {"entity": "scene.film"}, {"off": 1}):  # fmt: skip
        with pytest.raises(ValueError):
            scene_order(decor, bad)
    with pytest.raises(ValueError):
        scene_order(Decor(), {"off": True})  # écran sans lampe réglée


def test_screen_scope() -> None:
    assert device_may_call("POST", "/api/ambient/scene", "screen")
    assert not device_may_call("GET", "/api/ambient/scene", "screen")


class FakeHa:
    """Faux Home Assistant : note les ordres reçus."""

    def __init__(self) -> None:
        self.orders: list[tuple[str, bytes]] = []

    def handler(self, request: httpx.Request) -> httpx.Response:
        if request.method == "POST":
            self.orders.append((request.url.path, request.content))
            return httpx.Response(200, json=[])
        name = request.url.path.rsplit("/", 1)[-1]
        if name == "light.spot_g":
            return httpx.Response(200, json=_state("unavailable"))
        return httpx.Response(404)

    def client(self) -> HomeAssistantClient:
        client = HomeAssistantClient(url="http://ha.test:8123", api_key="jeton")
        client._client = httpx.AsyncClient(
            base_url="http://ha.test:8123", transport=httpx.MockTransport(self.handler)
        )
        return client


@pytest.fixture
def fake_ha(monkeypatch: pytest.MonkeyPatch) -> FakeHa:
    fake = FakeHa()

    async def find(_db):
        return fake.client()

    monkeypatch.setattr(homeassistant, "find_client", find)
    return fake


async def test_client_refuses_other_services(fake_ha: FakeHa) -> None:
    client = fake_ha.client()
    for service in ("lock/unlock", "scene/create", "light/turn_on", "homeassistant/restart"):
        with pytest.raises(ValueError):
            await client.order(service, "scene.film")
    await client.close()
    assert fake_ha.orders == []


async def _screen(client: AsyncClient, admin: dict) -> tuple[int, dict[str, str]]:
    start = (
        await client.post("/api/devices/pair/start", json={"platform": "Tab", "kind": "screen"})
    ).json()
    confirm = await client.post(
        "/api/devices/pair/confirm",
        json={"user_code": start["user_code"], "name": "Tablette", "room": "cinema"},
        headers=admin,
    )
    poll = (
        await client.post("/api/devices/pair/poll", json={"device_code": start["device_code"]})
    ).json()
    return confirm.json()["device"]["id"], {"X-Device-Token": poll["token"]}


async def test_screen_launches_its_scenes_only(
    client: AsyncClient, auth_headers: dict, fake_ha: FakeHa
) -> None:
    device_id, screen = await _screen(client, auth_headers)
    # Sans réglage : aucune ambiance, rien n'est envoyé à HA
    refused = await client.post("/api/ambient/scene", json={"scene": 0}, headers=screen)
    assert refused.status_code == 422 and fake_ha.orders == []

    saved = await client.patch(
        f"/api/devices/{device_id}",
        json={"screen_layout": {"default": ["clock", "tonight"], "decor": SALLE}},
        headers=auth_headers,
    )
    assert saved.status_code == 200, saved.text

    ambient = (await client.get("/api/ambient", headers=screen)).json()
    assert ambient["decor"]["kind"] == "cinema"
    assert ambient["decor"]["scenes"] == ["Film", "Entracte"]
    assert ambient["decor"]["lights"][0]["state"] == "unavailable"
    assert "scene.film" not in str(ambient) and "light.cinema" not in str(ambient)

    for body in ({"scene": 0}, {"off": True}):
        ok = await client.post("/api/ambient/scene", json=body, headers=screen)
        assert ok.status_code == 200, ok.text
    assert [path for path, _ in fake_ha.orders] == [
        "/api/services/scene/turn_on",
        "/api/services/light/turn_off",
    ]
    assert b"scene.film" in fake_ha.orders[0][1] and b"light.cinema" in fake_ha.orders[1][1]
    # Aperçu de la web app : pas un écran, pas d'ambiance
    admin = await client.post("/api/ambient/scene", json={"scene": 0}, headers=auth_headers)
    assert admin.status_code == 409 and len(fake_ha.orders) == 2


# ── « En famille » ────────────────────────────────────────────


def _movie(tmdb: int, *genres: str, **more: Any) -> dict[str, Any]:
    return {"type": "movie", "has_file": True, "tmdb_id": tmdb, "title": f"Film {tmdb}",
            "year": 2020, "genres": list(genres), "added": "2020-01-01T00:00:00Z", **more}  # fmt: skip


def test_family_row() -> None:
    library = [_movie(i, "Family", "Animation") for i in range(1, 21)]
    library += [
        _movie(50, "Animation", "Horror"),  # animé pour adultes
        _movie(51, "Family", has_file=False),
        _movie(52, "Family"),  # déjà vu
        _movie(53, "Family", added="2026-12-20T00:00:00Z"),  # déjà dans « Nouveaux films »
    ]
    summary = {"movies": {"52": {"watched": True}}}
    now = datetime(2026, 12, 21, 19, tzinfo=UTC)
    rows = ambient_tonight.build(summary, library, [], now)
    ids = [tile["play"]["id"] for tile in rows["family"]]
    assert len(ids) == 8 and not {"50", "51", "52", "53"} & set(ids)
    assert [t["play"]["id"] for t in rows["fresh"]] == ["53"]
    # Stable dans la journée, différent le lendemain, et lançable depuis la tablette
    evening = ambient_tonight.build(summary, library, [], now.replace(hour=22))
    assert [t["play"]["id"] for t in evening["family"]] == ids
    tomorrow = ambient_tonight.build(summary, library, [], now.replace(day=22))
    assert [t["play"]["id"] for t in tomorrow["family"]] != ids
    assert ("movie", ids[0], 0, 0) in ambient_tonight.offered(rows)
