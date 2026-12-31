"""État du copilote (``GET /api/copilot/activity``) : au repos, travaille, attend, a fini.

Le modèle est simulé, comme dans test_copilot.py ; l'état est lu par la vraie
route pendant qu'un tour est en cours.
"""

from __future__ import annotations

import asyncio
import textwrap
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import anthropic
import pytest
from httpx import AsyncClient

from app.api import copilot as copilot_api
from app.config import settings
from app.services import ai_actions
from app.services.copilot import actions, activity, agent, conversations, tools
from app.services.devices import device_may_call
from tests.test_api.test_copilot import FakeStream, _api_error, reply, text, tool_use, use_model

URL = "/api/copilot/activity"


@pytest.fixture(autouse=True)
def _setup(monkeypatch: pytest.MonkeyPatch, tmp_path: Path):
    monkeypatch.setattr(settings, "ANTHROPIC_API_KEY", "sk-ant-test-key")
    monkeypatch.setattr(ai_actions, "_store", lambda: tmp_path / "ai_actions.json")
    conversations.clear()
    actions._PENDING.clear()
    activity.clear()
    yield
    activity.clear()


class SlowModel:
    """Modèle qui ne répond que lorsque le test l'y autorise."""

    def __init__(self) -> None:
        self.started = asyncio.Event()
        self.release = asyncio.Event()
        self.beta = SimpleNamespace(messages=SimpleNamespace(stream=self._stream))

    def _stream(self, **_parameters: Any) -> FakeStream:
        model = self

        class Stream(FakeStream):
            async def __aenter__(self) -> FakeStream:
                model.started.set()
                await model.release.wait()
                return self

        return Stream(reply(text("Voilà.")))


def _chat(client: AsyncClient, headers: dict) -> asyncio.Task:
    return asyncio.create_task(
        client.post("/api/copilot/chat", json={"message": "question privée"}, headers=headers)
    )


async def _state(client: AsyncClient, headers: dict) -> str:
    resp = await client.get(URL, headers=headers)
    assert resp.status_code == 200, resp.text
    return resp.json()["state"]


async def _until_confirmation() -> str:
    for _ in range(500):
        if actions._PENDING:
            return next(iter(actions._PENDING))
        await asyncio.sleep(0.01)
    raise AssertionError("aucune validation demandée")


async def test_idle_at_rest(client: AsyncClient, auth_headers: dict) -> None:
    data = (await client.get(URL, headers=auth_headers)).json()
    assert data == {
        "state": "idle",
        "label": "Au repos",
        "since": data["since"],
        "action": None,
    }
    assert isinstance(data["since"], int)


async def test_busy_then_done_then_idle(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    model = SlowModel()
    monkeypatch.setattr(agent, "get_client", lambda: model)
    chat = _chat(client, auth_headers)
    await asyncio.wait_for(model.started.wait(), timeout=10)

    resp = await client.get(URL, headers=auth_headers)
    assert resp.json()["state"] == "busy"
    # Rien de la conversation
    assert set(resp.json()) == {"state", "label", "since", "action"}
    assert (resp.json()["action"], resp.json()["label"]) == ("think", "Réfléchit")
    assert "question" not in resp.text

    model.release.set()
    assert (await asyncio.wait_for(chat, timeout=10)).status_code == 200
    assert await _state(client, auth_headers) == "done"

    monkeypatch.setattr(activity, "DONE_SECONDS", 0)
    assert await _state(client, auth_headers) == "idle"


@pytest.mark.parametrize("approve", [True, False])
async def test_waiting_while_an_action_needs_approval(
    client: AsyncClient, arr_stack: dict, monkeypatch: pytest.MonkeyPatch, approve: bool
) -> None:
    use_model(
        monkeypatch,
        reply(
            tool_use(
                "toolu_1", "replace_download", service="radarr", download_id="SABnzbd_nzo_opp"
            ),
            stop="tool_use",
        ),
        reply(text("Terminé.")),
    )
    chat = _chat(client, arr_stack)
    confirmation_id = await _until_confirmation()
    await asyncio.sleep(0)  # laisse l'événement « confirm » sortir de l'agent

    resp = await client.get(URL, headers=arr_stack)
    assert resp.json()["state"] == "waiting"
    assert resp.json()["action"] == "repair"
    assert resp.json()["label"] == "Attend ta validation"
    assert "Oppenheimer" not in resp.text and "nzo" not in resp.text

    await client.post(
        f"/api/copilot/actions/{confirmation_id}", json={"approve": approve}, headers=arr_stack
    )
    await asyncio.wait_for(chat, timeout=10)
    assert await _state(client, arr_stack) == "done"


async def test_api_error_goes_back_to_idle(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    use_model(monkeypatch, _api_error(anthropic.AuthenticationError, 401))
    await _chat(client, auth_headers)
    assert await _state(client, auth_headers) == "idle"


async def test_unexpected_crash_goes_back_to_idle(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    use_model(monkeypatch, RuntimeError("imprévu"))
    await _chat(client, auth_headers)
    assert await _state(client, auth_headers) == "idle"


async def test_stopped_turn_goes_back_to_idle(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Bouton « Arrêter » ou navigateur fermé : le flux est abandonné en route."""
    model = SlowModel()
    monkeypatch.setattr(agent, "get_client", lambda: model)
    stream = copilot_api._stream(conversations.create(), "salut", restarted=False)
    await anext(stream)
    await asyncio.wait_for(model.started.wait(), timeout=10)
    assert await _state(client, auth_headers) == "busy"
    await stream.aclose()
    assert await _state(client, auth_headers) == "idle"


def test_auto_mode_never_waits() -> None:
    with activity.track() as turn:
        turn.observe("confirm", {"auto": True})
        assert activity.snapshot()["state"] == "busy"


def test_waiting_wins_over_another_busy_conversation() -> None:
    with activity.track(), activity.track() as second:
        second.observe("confirm", {"auto": False})
        assert activity.snapshot()["state"] == "waiting"
        second.observe("confirm_result", {})
        assert activity.snapshot()["state"] == "busy"


# ── Type d'action ──────────────────────────────────────────────


def test_every_tool_has_an_action() -> None:
    """Un nouvel outil sans type d'action passerait pour « Réfléchit » : ce test le signale."""
    names = {tool.name for tool in tools.all_tools()} | set(tools.WEB_TOOL_LABELS)
    assert names == set(activity.ACTION_OF_TOOL)
    assert set(activity.ACTION_OF_TOOL.values()) | {"think", "write"} == set(activity.ACTIONS)


def test_labels_fit_two_lines_of_fifteen() -> None:
    for label in (*activity.ACTIONS.values(), *activity.LABELS.values()):
        assert len(textwrap.wrap(label, 15, break_long_words=False)) <= 2, label
        assert max(map(len, label.split())) <= 15, label


def test_action_follows_the_tools_then_the_answer() -> None:
    with activity.track() as turn:
        seen = [activity.snapshot()["action"]]
        for event in (
            ("tool_start", {"id": "1", "name": "Search_Library", "input": {"query": "Dune"}}),
            ("tool_end", {"id": "1", "ok": True}),
            ("thinking", {"delta": "…"}),
            ("tool_start", {"id": "2", "name": "web_search"}),
            ("text", {"delta": "\n\n"}),  # simple saut de paragraphe : pas encore la réponse
            ("text", {"delta": "Voilà"}),
        ):
            turn.observe(*event)
            seen.append(activity.snapshot()["action"])
            assert "Dune" not in str(activity.snapshot())
    assert seen == ["think", "library", "library", "library", "docs", "docs", "write"]


def test_unknown_tool_name_is_never_shown() -> None:
    with activity.track() as turn:
        turn.observe("tool_start", {"id": "1", "name": "titre_secret"})
        assert activity.snapshot()["action"] == "think"


def test_action_is_the_action_being_confirmed() -> None:
    with activity.track() as turn:
        turn.observe("tool_start", {"id": "1", "name": "media_action"})
        turn.observe("tool_start", {"id": "2", "name": "replace_remux"})
        turn.observe("confirm", {"tool_id": "1", "auto": False})
        assert activity.snapshot()["action"] == "request"
        turn.observe("confirm_result", {})
        turn.observe("confirm", {"tool_id": "2", "auto": True})
        assert activity.snapshot()["action"] == "slim"


# ── Accès ───────────────────────────────────────────────────────


async def _pair(client: AsyncClient, auth_headers: dict, kind: str) -> dict[str, str]:
    start = (await client.post("/api/devices/pair/start", json={"kind": kind})).json()
    confirm = await client.post(
        "/api/devices/pair/confirm",
        json={"user_code": start["user_code"], "name": "PC bureau", "room": "bureau"},
        headers=auth_headers,
    )
    assert confirm.json()["device"]["kind"] == kind
    poll = await client.post("/api/devices/pair/poll", json={"device_code": start["device_code"]})
    return {"X-Device-Token": poll.json()["token"]}


async def test_requires_authentication(client: AsyncClient) -> None:
    assert (await client.get(URL)).status_code == 401


async def test_companion_token_reads_the_state_and_nothing_else(
    client: AsyncClient, auth_headers: dict
) -> None:
    companion = await _pair(client, auth_headers, "companion")
    assert await _state(client, companion) == "idle"
    for method, path in (
        ("GET", "/api/copilot/status"),
        ("POST", "/api/copilot/chat"),
        ("GET", "/api/media"),
        ("GET", "/api/ambient"),
        ("GET", "/api/devices"),
    ):
        resp = await client.request(method, path, headers=companion)
        assert resp.status_code == 403, f"{method} {path}"


async def test_tv_and_screen_tokens_do_not_read_the_state(
    client: AsyncClient, auth_headers: dict
) -> None:
    for kind in ("tv", "screen"):
        headers = await _pair(client, auth_headers, kind)
        assert (await client.get(URL, headers=headers)).status_code == 403


def test_companion_scope() -> None:
    assert device_may_call("GET", URL, "companion")
    assert not device_may_call("POST", URL, "companion")
