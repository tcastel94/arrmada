"""Écran d'appoint : widgets par créneau et Home Assistant en lecture seule (ADR-023)."""

from __future__ import annotations

import httpx
import pytest
from httpx import AsyncClient
from pydantic import ValidationError

from app.services import homeassistant
from app.services.devices import pairings
from app.services.homeassistant import HomeAssistantClient, entity_view, weather_view
from app.services.screen_layout import ScreenLayout, active_widgets, dump, load
from app.utils.cache import cache


@pytest.fixture(autouse=True)
def _clean():
    pairings.clear()
    cache.invalidate_pattern("ambient:*")
    yield
    pairings.clear()
    cache.invalidate_pattern("ambient:*")


# ── Mise en page ──────────────────────────────────────────────

MATIN_NUIT = {
    "default": ["clock", "tonight", "upcoming"],
    "slots": [
        {"start": "07:00", "end": "09:00", "widgets": ["clock", "weather", "home"]},
        {"start": "23:00", "end": "07:00", "widgets": ["clock"]},
    ],
    "weather_entity": "weather.maison",
    "home_entities": ["sensor.temperature_salon"],
}


def test_slots_choose_the_widgets_and_wrap_past_midnight() -> None:
    layout = ScreenLayout.model_validate(MATIN_NUIT)
    assert active_widgets(layout, "07:00") == ["clock", "weather", "home"]
    assert active_widgets(layout, "08:59") == ["clock", "weather", "home"]
    assert active_widgets(layout, "09:00") == ["clock", "tonight", "upcoming"]  # fin exclue
    assert active_widgets(layout, "23:30") == ["clock"]
    assert active_widgets(layout, "03:00") == ["clock"]  # passé minuit
    assert layout.used_widgets() == {"clock", "tonight", "upcoming", "weather", "home"}


@pytest.mark.parametrize(
    "bad",
    [
        {"default": ["clock", "radio"]},  # widget inconnu
        {"default": ["clock", "clock"]},  # en double
        {"slots": [{"start": "7:00", "end": "09:00", "widgets": []}]},  # heure mal écrite
        {"slots": [{"start": "24:00", "end": "09:00", "widgets": []}]},
        {"slots": [{"start": "09:00", "end": "09:00", "widgets": []}]},  # durée nulle
        {"weather_entity": "sensor.meteo"},  # pas une entité météo
        {"home_entities": ["sensor.Salon"]},  # majuscule
        {"home_entities": ["sensor.a; rm -rf /"]},
        {"home_entities": [f"sensor.s{i}" for i in range(9)]},  # 8 au plus
    ],
)
def test_bad_layouts_are_refused(bad: dict) -> None:
    with pytest.raises(ValidationError):
        ScreenLayout.model_validate(bad)


def test_damaged_value_falls_back_to_default() -> None:
    """Une valeur abîmée en base ne doit jamais vider l'écran du salon."""
    assert load(None).default == ["clock", "tonight", "upcoming", "downloads", "amp"]
    assert load("{pas du json").slots == []
    assert load('{"default": ["radio"]}').default[0] == "clock"
    layout = ScreenLayout.model_validate(MATIN_NUIT)
    assert load(dump(layout)) == layout


# ── Mise en forme Home Assistant ──────────────────────────────


def _state(entity_id: str, state: str, **attributes) -> dict:
    return {"entity_id": entity_id, "state": state, "attributes": attributes}


def test_entity_values_are_readable() -> None:
    temp = entity_view(
        "sensor.t", _state("sensor.t", "21.46", friendly_name="Salon", unit_of_measurement="°C")
    )
    assert temp == {"name": "Salon", "value": "21,5", "unit": "°C", "tone": "value"}
    door = _state("binary_sensor.porte", "on", friendly_name="Porte d'entrée", device_class="door")
    assert entity_view("binary_sensor.porte", door)["value"] == "Ouverte"
    assert entity_view("binary_sensor.porte", door)["tone"] == "alert"
    motion = _state("binary_sensor.m", "off", device_class="motion")
    assert entity_view("binary_sensor.m", motion)["value"] == "Calme"
    assert entity_view("light.salon", _state("light.salon", "on"))["value"] == "Allumée"
    assert entity_view("lock.porte", _state("lock.porte", "unlocked"))["tone"] == "alert"
    assert entity_view("sensor.x", _state("sensor.x", "unavailable"))["value"] == "Indisponible"
    assert entity_view("sensor.gone", None)["value"] == "Introuvable"
    thermostat = _state("climate.salon", "heat", current_temperature=19.5, temperature=20)
    assert entity_view("climate.salon", thermostat)["value"] == "19,5 → 20"


def test_weather_now_and_next_days() -> None:
    state = _state(
        "weather.maison",
        "partlycloudy",
        friendly_name="Maison",
        temperature=8.4,
        humidity=81,
        wind_speed=12.6,
    )
    forecast = [
        {
            "datetime": "2026-11-28T11:00:00+00:00",
            "condition": "rainy",
            "temperature": 10,
            "templow": 4,
            "precipitation_probability": 70,
        },
        {
            "datetime": "2026-11-29T11:00:00+00:00",
            "condition": "sunny",
            "temperature": 12,
            "templow": 3,
        },
    ]
    view = weather_view(state, forecast)
    assert (
        view["condition"] == "Éclaircies"
        and view["icon"] == "partly"
        and view["temperature"] == 8.4
    )
    assert [d["date"] for d in view["days"]] == ["2026-11-28", "2026-11-29"]
    assert view["days"][0]["label"] == "Pluie" and view["days"][0]["rain"] == 70
    assert weather_view(_state("weather.maison", "unavailable"), []) is None


# ── Client HA : jeton Bearer, lecture seule ───────────────────


class FakeHa:
    """Faux Home Assistant : note chaque appel, refuse tout ce qui n'est pas prévu."""

    def __init__(self) -> None:
        self.calls: list[tuple[str, str]] = []

    def handler(self, request: httpx.Request) -> httpx.Response:
        self.calls.append((request.method, request.url.path))
        if request.headers.get("Authorization") != "Bearer jeton":
            return httpx.Response(401)
        path = request.url.path
        if request.method == "GET" and path == "/api/states/sensor.temperature_salon":
            return httpx.Response(
                200,
                json=_state(
                    "sensor.temperature_salon",
                    "20.9",
                    friendly_name="Salon",
                    unit_of_measurement="°C",
                ),
            )
        if request.method == "GET" and path == "/api/states/weather.maison":
            return httpx.Response(200, json=_state("weather.maison", "sunny", temperature=11))
        if request.method == "POST" and path == "/api/services/weather/get_forecasts":
            return httpx.Response(
                200, json={"service_response": {"weather.maison": {"forecast": []}}}
            )
        return httpx.Response(404)


def _fake_client(fake: FakeHa, token: str = "jeton") -> HomeAssistantClient:
    client = HomeAssistantClient(url="http://ha.test:8123", api_key=token)
    client._client = httpx.AsyncClient(
        base_url="http://ha.test:8123",
        headers={"Authorization": f"Bearer {token}"},
        transport=httpx.MockTransport(fake.handler),
    )
    return client


async def test_screen_data_reads_only(monkeypatch: pytest.MonkeyPatch) -> None:
    fake = FakeHa()

    async def find(_db):
        return _fake_client(fake)

    monkeypatch.setattr(homeassistant, "find_client", find)
    data = await homeassistant.screen_data(
        None, "weather.maison", ["sensor.temperature_salon"], True, True
    )
    assert data["weather"]["condition"] == "Ensoleillé"
    assert data["home"] == [{"name": "Salon", "value": "20,9", "unit": "°C", "tone": "value"}]
    # Seule écriture possible : la demande de prévisions, qui ne change aucun état
    assert {c for c in fake.calls if c[0] != "GET"} == {
        ("POST", "/api/services/weather/get_forecasts")
    }


async def test_bad_token_shows_a_message_not_a_crash(monkeypatch: pytest.MonkeyPatch) -> None:
    fake = FakeHa()

    async def find(_db):
        return _fake_client(fake, token="mauvais")

    monkeypatch.setattr(homeassistant, "find_client", find)
    data = await homeassistant.screen_data(None, None, ["sensor.temperature_salon"], False, True)
    assert data["home"] is None and data["home_error"] == "Home Assistant ne répond pas"


# ── API : réglage dans la web app, réponse de la tablette ─────


async def _screen(client: AsyncClient, admin: dict) -> tuple[int, dict[str, str]]:
    start = (
        await client.post(
            "/api/devices/pair/start", json={"platform": "Pixel Tablet", "kind": "screen"}
        )
    ).json()
    body = {"user_code": start["user_code"], "name": "Tablette", "room": "salon"}
    confirm = await client.post("/api/devices/pair/confirm", json=body, headers=admin)
    poll = (
        await client.post("/api/devices/pair/poll", json={"device_code": start["device_code"]})
    ).json()
    return confirm.json()["device"]["id"], {"X-Device-Token": poll["token"]}


async def test_layout_is_saved_and_sent_without_entity_ids(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    device_id, screen = await _screen(client, auth_headers)

    # Avant tout réglage : l'affichage d'avant
    before = (await client.get("/api/ambient", headers=screen)).json()
    assert before["layout"] == {
        "default": ["clock", "tonight", "upcoming", "downloads", "amp"],
        "slots": [],
    }

    saved = await client.patch(
        f"/api/devices/{device_id}", json={"screen_layout": MATIN_NUIT}, headers=auth_headers
    )
    assert saved.status_code == 200, saved.text
    assert saved.json()["screen_layout"]["home_entities"] == ["sensor.temperature_salon"]

    async def screen_data(_db, weather, home, want_weather, want_home, _decor):
        assert (weather, home, want_weather, want_home) == (
            "weather.maison",
            ["sensor.temperature_salon"],
            True,
            True,
        )
        return {
            "weather": None,
            "home": [{"name": "Salon", "value": "21", "unit": "°C", "tone": "value"}],
            "home_error": None,
        }

    monkeypatch.setattr(homeassistant, "screen_data", screen_data)
    after = await client.get("/api/ambient", headers=screen)
    assert after.json()["layout"]["slots"][1] == {
        "start": "23:00",
        "end": "07:00",
        "widgets": ["clock"],
    }
    assert after.json()["home"][0]["value"] == "21"
    assert "sensor.temperature_salon" not in after.text  # les identifiants HA restent au serveur

    # Réglage invalide refusé ; retour à l'affichage par défaut
    bad = {**MATIN_NUIT, "default": ["radio"]}
    assert (
        await client.patch(
            f"/api/devices/{device_id}", json={"screen_layout": bad}, headers=auth_headers
        )
    ).status_code == 422
    reset = await client.patch(
        f"/api/devices/{device_id}", json={"reset_screen_layout": True}, headers=auth_headers
    )
    assert reset.json()["screen_layout"]["slots"] == []


async def test_screen_cannot_read_ha_entity_list(client: AsyncClient, auth_headers: dict) -> None:
    _, screen = await _screen(client, auth_headers)
    assert (await client.get("/api/devices/ha/entities", headers=screen)).status_code in (401, 403)
    listing = await client.get("/api/devices/ha/entities", headers=auth_headers)
    assert listing.json() == {"configured": False, "entities": [], "error": None}
