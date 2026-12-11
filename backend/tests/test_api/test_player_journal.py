"""Journal de lecture envoyé par l'appli Android (lecteur natif)."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from httpx import AsyncClient

from app.services import activity_log, player_journal
from app.services.devices import device_may_call, pairings


@pytest.fixture(autouse=True)
def _clean(tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    pairings.clear()
    monkeypatch.setattr(player_journal, "LOG_DIR", tmp_path / "player-logs")
    yield
    pairings.clear()


@pytest.fixture
def activity(monkeypatch: pytest.MonkeyPatch) -> list[dict]:
    """Ce que le journal de lecture range dans le Journal d'activité."""
    events: list[dict] = []

    async def fake_log_event(**fields) -> None:
        events.append(fields)

    monkeypatch.setattr(activity_log, "log_event", fake_log_event)
    return events


async def _tv(client: AsyncClient, auth_headers: dict, name: str = "Shield Salon") -> dict:
    """Appaire une TV et renvoie ses en-têtes (jeton d'appareil)."""
    start = (await client.post("/api/devices/pair/start", json={"platform": "Android TV"})).json()
    body = {"user_code": start["user_code"], "name": name, "room": "salon"}
    assert (
        await client.post("/api/devices/pair/confirm", json=body, headers=auth_headers)
    ).status_code == 200
    poll = (
        await client.post("/api/devices/pair/poll", json={"device_code": start["device_code"]})
    ).json()
    return {"X-Device-Token": poll["token"]}


ERROR = {
    "event": "error",
    "play": "a1b2c3d4",
    "title": "Naruto Shippuden Kai · S02E15",
    "kind": "file",
    "detail": "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED : relance au même endroit",
    "position": 725,
    "incidents": 1,
    "app": "2.14.0",
    "model": "NVIDIA SHIELD Android TV · Android 11",
    "lines": [
        "+12:04.9 [12:05] ERREUR ERROR_CODE_AUDIO_TRACK_WRITE_FAILED (5002) : WriteException",
        "+12:05.0 [12:05] décision : relance au même endroit dans 1500 ms",
    ],
}


def _only_log() -> str:
    files = list(player_journal.LOG_DIR.iterdir())
    assert len(files) == 1
    return files[0].read_text(encoding="utf-8")


async def test_tv_error_goes_to_file_and_activity_log(
    client: AsyncClient, auth_headers: dict, activity: list[dict]
) -> None:
    tv = await _tv(client, auth_headers)
    resp = await client.post("/api/tv/player-log", json=ERROR, headers=tv)
    assert resp.status_code == 200
    name = resp.json()["file"]
    assert name.endswith("-shield-salon.log")  # le nom vient du serveur, pas de la TV

    text = _only_log()
    assert "# Journal de lecture de « Shield Salon »" in text
    assert "[a1b2c3d4] ERREUR — Naruto Shippuden Kai · S02E15" in text
    assert "à 12:05 (appli 2.14.0, NVIDIA SHIELD Android TV · Android 11, 1 accroc(s))" in text
    assert "    +12:05.0 [12:05] décision : relance au même endroit dans 1500 ms" in text

    assert len(activity) == 1
    event = activity[0]
    assert (event["category"], event["action"], event["status"]) == (
        "playback",
        "player_error",
        "info",
    )
    assert event["source"] == "android" and event["device"] == "Shield Salon"
    assert event["title"] == "Naruto Shippuden Kai · S02E15"
    assert event["detail"].endswith("(à 12:05)")
    assert event["meta"]["file"] == name and len(event["meta"]["lines"]) == 2


async def test_quiet_playback_stays_out_of_the_activity_log(
    client: AsyncClient, auth_headers: dict, activity: list[dict]
) -> None:
    """Fin de lecture sans accroc : dans le fichier (trace), pas dans le Journal d'activité."""
    tv = await _tv(client, auth_headers)
    quiet = {**ERROR, "event": "summary", "incidents": 0, "detail": "Lecture sans accroc"}
    assert (await client.post("/api/tv/player-log", json=quiet, headers=tv)).status_code == 200
    assert "FIN — Naruto Shippuden Kai · S02E15 — Lecture sans accroc" in _only_log()
    assert activity == []

    # Avec un accroc : rangé, pour le retrouver sans ouvrir le fichier
    rough = {**quiet, "incidents": 2, "detail": "Lecture avec 2 accroc(s)"}
    await client.post("/api/tv/player-log", json=rough, headers=tv)
    assert [e["action"] for e in activity] == ["player_summary"]


async def test_recovery_and_give_up_have_their_own_status(
    client: AsyncClient, auth_headers: dict, activity: list[dict]
) -> None:
    tv = await _tv(client, auth_headers)
    for event in ("recovered", "gave_up"):
        await client.post("/api/tv/player-log", json={**ERROR, "event": event}, headers=tv)
    assert [(e["action"], e["status"]) for e in activity] == [
        ("player_recovered", "ok"),
        ("player_gave_up", "ko"),
    ]
    text = _only_log()
    assert "REPRISE" in text and "ABANDON" in text
    assert text.count("# Journal de lecture") == 1  # un seul fichier par jour, rallongé


async def test_only_a_tv_may_send(client: AsyncClient, auth_headers: dict) -> None:
    assert device_may_call("POST", "/api/tv/player-log")
    # Écran d'appoint (tablette) : n'a pas de lecteur, n'envoie rien
    assert not device_may_call("POST", "/api/tv/player-log", "screen")
    # Sans jeton : refusé
    assert (await client.post("/api/tv/player-log", json=ERROR)).status_code in (401, 403)


def test_report_is_bounded_and_single_line() -> None:
    report = player_journal.clean(
        {
            "event": "rm -rf",
            "play": "../../etc",
            "title": "Titre\n2026-01-01 00:00:00 [x] ERREUR — faux",
            "detail": "d" * 5000,
            "position": "pas un nombre",
            "incidents": -4,
            "lines": [f"ligne {i}\r\ninjectée" for i in range(600)] + ["x" * 5000],
            "inconnu": "ignoré",
        }
    )
    assert report["event"] == "summary"  # sorte inconnue : simple fin de lecture
    assert report["play"] == "etc"
    assert "\n" not in report["title"]  # pas de fausse ligne d'en-tête dans le fichier
    assert len(report["detail"]) == 300
    assert report["position"] == 0 and report["incidents"] == 0
    assert len(report["lines"]) == player_journal.MAX_LINES
    assert report["lines"][-1] == "x" * player_journal.MAX_LINE_CHARS  # la fin est gardée
    assert all("\n" not in line and "\r" not in line for line in report["lines"])
    assert "inconnu" not in report


def test_anything_but_an_object_gives_an_empty_report() -> None:
    for junk in (None, [], "texte", 3):
        report = player_journal.clean(junk)
        assert report["event"] == "summary" and report["lines"] == [] and report["title"] == ""
    assert player_journal.clean({"lines": "pas une liste"})["lines"] == []


def test_position_reads_like_a_clock() -> None:
    assert player_journal.clock(725) == "12:05"
    assert player_journal.clock(3725) == "1:02:05"
    assert player_journal.clock(-3) == "00:00"


def test_file_name_comes_from_the_server() -> None:
    now = datetime(2026, 12, 11, 21, 40, 12, tzinfo=UTC)
    saved = player_journal.save("Télé « Bureau »/../x", player_journal.clean(ERROR), now=now)
    assert saved["name"] == "20261211-tele-bureau-x.log"
    text = (player_journal.LOG_DIR / saved["name"]).read_text(encoding="utf-8")
    assert "2026-12-11 21:40:12 +0000 [a1b2c3d4] ERREUR" in text


def test_only_the_most_recent_files_are_kept(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(player_journal, "KEEP_FILES", 3)
    start = datetime(2026, 12, 1, tzinfo=UTC)
    report = player_journal.clean(ERROR)
    for day in range(5):
        player_journal.save("Shield Salon", report, now=start + timedelta(days=day))
    assert [f["name"] for f in player_journal.list_logs()] == [
        "20261205-shield-salon.log",
        "20261204-shield-salon.log",
        "20261203-shield-salon.log",
    ]


def test_a_full_file_is_not_extended(monkeypatch: pytest.MonkeyPatch) -> None:
    now = datetime(2026, 12, 11, tzinfo=UTC)
    report = player_journal.clean(ERROR)
    first = player_journal.save("Shield Salon", report, now=now)
    monkeypatch.setattr(player_journal, "MAX_FILE_BYTES", first["size"])
    again = player_journal.save("Shield Salon", report, now=now)
    assert again["full"] and again["size"] == first["size"]
