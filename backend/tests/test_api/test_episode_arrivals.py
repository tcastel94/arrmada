"""« Nouveaux épisodes » de l'écran d'appoint : historique Sonarr → vignettes."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta

import httpx
import pytest
from httpx import AsyncClient

from app.services import ambient_tonight, episode_arrivals
from app.services.sonarr import SonarrClient

NOW = datetime(2026, 12, 27, 20, 0, tzinfo=UTC)


def _iso(days: float) -> str:
    return (NOW - timedelta(days=days)).isoformat().replace("+00:00", "Z")


def _event(event_id: int, number: int, days: float, kind: str = "downloadFolderImported",
           series: int = 7, season: int = 2, on_disk: bool = True, **data) -> dict:  # fmt: skip
    """Ligne de `GET /history/since?includeEpisode=true`."""
    return {
        "id": event_id,
        "seriesId": series,
        "episodeId": series * 10_000 + season * 100 + number,
        "eventType": kind,
        "date": _iso(days),
        "data": data,
        "episode": {"seasonNumber": season, "episodeNumber": number, "hasFile": on_disk},
    }


def _series(sonarr_id: int, tvdb: int, title: str, **more) -> dict:
    return {"type": "series", "external_id": str(sonarr_id), "tmdb_id": tvdb, "title": title,
            "source_service": "Sonarr", "has_file": True,
            "poster_url": f"https://img/{tvdb}.jpg", **more}  # fmt: skip


def _found(*events: dict) -> list[dict]:
    return episode_arrivals.arrivals(list(events), "Sonarr")


def _tiles(arrivals: list[dict], library: list[dict], seen=frozenset(), summary=None) -> dict:
    return ambient_tonight.build(summary or {}, library, [], NOW, arrivals, set(seen))


# ── Historique Sonarr → épisodes arrivés ──────────────────────


def test_only_imported_episodes_still_on_disk() -> None:
    found = _found(
        _event(1, 1, 5, kind="grabbed"),
        _event(2, 2, 4),
        _event(3, 3, 3, on_disk=False),  # effacé depuis
        _event(4, 1, 2, season=0),  # épisode spécial
        {"id": 5, "eventType": "downloadFolderImported", "date": _iso(1)},  # sans épisode
    )
    assert [(a["series_id"], a["season"], a["episode"]) for a in found] == [("7", 2, 2)]
    assert found[0]["service"] == "Sonarr"


def test_better_quality_is_not_a_new_episode() -> None:
    upgraded = [
        _event(10, 4, 1, kind="episodeFileDeleted", reason="Upgrade"),
        _event(11, 4, 1),
    ]
    # Sonarr renvoie l'ordre qu'il veut : le rang de l'événement départage
    assert _found(*reversed(upgraded)) == []
    # Arrivé il y a 6 jours PUIS remplacé : toujours nouveau, à sa première date
    (kept,) = _found(*upgraded, _event(9, 4, 6))
    assert kept["added"] == NOW - timedelta(days=6)


# ── Épisodes arrivés → vignettes ──────────────────────────────


def test_one_tile_per_series_latest_first() -> None:
    library = [_series(7, 403245, "The Bear"), _series(8, 500, "Severance")]
    arrivals = _found(
        _event(1, 5, 3), _event(2, 6, 1), _event(3, 4, 4), _event(4, 1, 2, series=8, season=1)
    )
    bear, severance = _tiles(arrivals, library)["episodes"]
    assert (bear["title"], bear["subtitle"]) == ("The Bear", "S02 · 3 ép.")
    assert (bear["kind"], bear["poster"]) == ("episode", "https://img/403245.jpg")
    # Lancé d'un toucher : le premier des épisodes arrivés, pas le dernier
    assert bear["play"] == {"media_type": "episode", "id": "403245", "season": 2, "episode": 4,
                            "title": "The Bear", "resume": False}  # fmt: skip
    assert (severance["title"], severance["subtitle"]) == ("Severance", "S01E01")


def test_several_seasons_at_once() -> None:
    arrivals = _found(_event(1, 10, 3), _event(2, 1, 1, season=3))
    (tile,) = _tiles(arrivals, [_series(7, 403245, "The Bear")])["episodes"]
    assert tile["subtitle"] == "2 ép."
    assert (tile["play"]["season"], tile["play"]["episode"]) == (2, 10)


def test_seen_episodes_and_unknown_series_are_left_out() -> None:
    arrivals = _found(_event(1, 4, 3), _event(2, 5, 2), _event(3, 1, 1, series=99))
    library = [_series(7, 403245, "The Bear")]
    (tile,) = _tiles(arrivals, library, seen={("403245", 2, 4)})["episodes"]
    assert tile["subtitle"] == "S02E05"
    everything = {("403245", 2, 4), ("403245", 2, 5)}
    assert _tiles(arrivals, library, seen=everything)["episodes"] == []
    # Un autre Sonarr peut avoir une série de même numéro interne
    other = [_series(7, 403245, "The Bear", source_service="Sonarr 4K")]
    assert _tiles(arrivals, other)["episodes"] == []


def test_offered_and_not_suggested_twice() -> None:
    library = [
        _series(7, 403245, "The Bear", first_season_complete=True),
        _series(8, 500, "Severance", first_season_complete=True),
    ]
    rows = _tiles(_found(_event(1, 5, 1)), library)
    assert ("episode", "403245", 2, 5) in ambient_tonight.offered(rows)
    assert [t["title"] for t in rows["suggestions"]] == ["Severance"]


def test_without_arrivals_the_row_is_empty() -> None:
    assert ambient_tonight.build({}, [], [], NOW)["episodes"] == []


# ── Appels à Sonarr et à la base ──────────────────────────────


async def _add_sonarr(name: str) -> None:
    from app.database import get_db
    from app.main import app
    from app.models.service import Service
    from app.services.encryption import encrypt_api_key

    async for session in app.dependency_overrides[get_db]():
        session.add(
            Service(
                name=name, type="sonarr", url=f"http://{name}.test", api_key=encrypt_api_key("k")
            )
        )


async def test_a_broken_sonarr_does_not_hide_the_other(
    client: AsyncClient, monkeypatch: pytest.MonkeyPatch
) -> None:
    from app.database import get_db
    from app.main import app

    asked: list[httpx.Request] = []

    def answer(request: httpx.Request) -> httpx.Response:
        asked.append(request)
        if "panne" in request.url.host:
            return httpx.Response(500)
        return httpx.Response(200, json=[_event(1, 5, 1)])

    class Fake(SonarrClient):
        def __init__(self, **kwargs) -> None:
            super().__init__(**kwargs)
            self._client = httpx.AsyncClient(
                base_url=self.base_url, transport=httpx.MockTransport(answer)
            )

    monkeypatch.setattr(episode_arrivals, "SonarrClient", Fake)
    await _add_sonarr("panne")
    await _add_sonarr("salon")
    async for session in app.dependency_overrides[get_db]():
        found = await episode_arrivals.load(session, NOW - timedelta(days=14))
    assert [(a["service"], a["episode"]) for a in found] == [("salon", 5)]
    assert asked[-1].url.path == "/api/v3/history/since"
    assert asked[-1].url.params["date"] == "2026-12-13T20:00:00Z"
    assert asked[-1].url.params["includeEpisode"] == "true"


async def test_screen_receives_new_episodes(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    from app.database import get_db
    from app.main import app
    from app.models.watch_state import WatchState
    from app.services import watchlist

    async def library(_db):
        return [_series(7, 403245, "The Bear")]

    async def load(_db, _since):
        return _found(_event(1, 4, 3), _event(2, 5, 2))

    monkeypatch.setattr(watchlist, "_library", library)
    monkeypatch.setattr(episode_arrivals, "load", load)
    # L'épisode 4 a été vu sur une TV
    async for session in app.dependency_overrides[get_db]():
        session.add(
            WatchState(
                key="episode:tvdb:403245:2:4", media_type="episode", id_type="tvdb",
                external_id="403245", season=2, episode=4, title="The Bear", watched=True,
                updated_at=NOW,
            )
        )  # fmt: skip
    shown = (await client.get("/api/ambient", headers=auth_headers)).json()["tonight"]
    assert [(t["title"], t["subtitle"]) for t in shown["episodes"]] == [("The Bear", "S02E05")]


async def test_history_failure_keeps_the_other_rows(
    client: AsyncClient, auth_headers: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    from app.services import watchlist

    async def library(_db):
        return [_series(8, 500, "Severance", first_season_complete=True)]

    async def load(_db, _since):
        raise RuntimeError("Sonarr en panne")

    monkeypatch.setattr(watchlist, "_library", library)
    monkeypatch.setattr(episode_arrivals, "load", load)
    shown = (await client.get("/api/ambient", headers=auth_headers)).json()["tonight"]
    assert shown["episodes"] == []
    assert [t["title"] for t in shown["suggestions"]] == ["Severance"]


async def test_sonarr_import_refreshes_the_list(client: AsyncClient) -> None:
    from app.api.webhooks import _handle_arr_webhook
    from app.database import get_db
    from app.main import app
    from app.utils.cache import cache

    cache.set("ambient:episodes", [])
    async for session in app.dependency_overrides[get_db]():
        await _handle_arr_webhook(
            "sonarr", {"eventType": "Download", "series": {"title": "The Bear"}}, session
        )
    assert cache.age("ambient:episodes") is None
