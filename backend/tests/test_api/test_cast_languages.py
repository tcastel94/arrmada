"""Langues d'office au cast (Chromecast et Apple TV) : VO + sous-titres FR.

Cas réel qui a motivé ces tests (MobLand, 13/12/2026) : release MULTi, VF en
première piste et par défaut, VO anglaise ensuite, .srt français de Bazarr à
côté, Jellyfin sans drapeau `IsOriginal`. Le cast partait en VF sans
sous-titres : l'Apple TV ne savait pas quelle piste était la VO, et le
Chromecast ne demandait ni piste ni sous-titre à Jellyfin.
"""

from __future__ import annotations

import contextlib
from collections.abc import AsyncIterator
from typing import Any
from urllib.parse import parse_qs, urlsplit

import pytest
from httpx import AsyncClient

from app.database import get_db
from app.main import app
from app.models.cast import CastDevice
from app.services import appletv, jellyfin, title_language, tv_playback
from app.services import cast as cast_service

ITEM = "fe336042c1c2ef4cecf823f092655c5f"


def mobland() -> dict[str, Any]:
    """Fiche Jellyfin d'un épisode MULTi tel que Jellyfin 10.10 le décrit."""
    return {
        "Path": "/tv/MobLand/Season 01/MobLand - S01E01 - MULTi.mkv",
        "MediaSources": [
            {
                "MediaStreams": [
                    {"Type": "Video", "Index": 0, "Codec": "hevc"},
                    {"Type": "Audio", "Index": 1, "Language": "fre", "IsDefault": True},
                    {"Type": "Audio", "Index": 2, "Language": "eng"},
                    {"Type": "Subtitle", "Index": 3, "Codec": "subrip", "Language": "fre",
                     "IsForced": True},
                    {"Type": "Subtitle", "Index": 4, "Codec": "subrip", "IsExternal": True,
                     "Language": "fre"},
                ]
            }
        ],
    }  # fmt: skip


@pytest.fixture
def jellyfin_mobland(monkeypatch: pytest.MonkeyPatch) -> dict[str, Any]:
    details = mobland()

    async def config(_db: Any) -> tuple[str, str]:
        return "http://jf", "key"

    async def item(_base: str, _key: str, _item_id: str) -> dict[str, Any]:
        return details

    monkeypatch.setattr(jellyfin, "get_config", config)
    monkeypatch.setattr(tv_playback, "_item_details", item)
    return details


# ── Langue originale : noms Radarr / Sonarr et codes des pistes ──────────────


def test_normalize_brings_names_and_codes_to_two_letters() -> None:
    n = title_language.normalize
    assert n("English") == n("eng") == n("en-GB") == "en"
    assert n("French") == n("fre") == n("fra") == n("fr:forced") == "fr"
    assert n("Korean") == n("kor") == "ko"
    assert n("Portuguese (Brazil)") == n("Portuguese (Portugal)") == "pt"
    assert n("Unknown") == n("und") == n(None) == n("") == ""
    assert n("xyz") == "xyz"  # langue rare : comparable avec elle-même


def test_from_arr_reads_the_original_language() -> None:
    assert title_language.from_arr({"originalLanguage": {"id": 1, "name": "English"}}) == "en"
    assert title_language.from_arr({"originalLanguage": {"id": 0, "name": "Unknown"}}) == ""
    assert title_language.from_arr({}) == "" and title_language.from_arr(None) == ""


async def test_original_language_asks_sonarr_by_tvdb(monkeypatch: pytest.MonkeyPatch) -> None:
    asked: dict[str, Any] = {}

    class Sonarr:
        async def get(self, path: str, params: dict[str, Any] | None = None) -> Any:
            asked.update(path=path, params=params)
            return [{"title": "MobLand", "originalLanguage": {"id": 1, "name": "English"}}]

        async def close(self) -> None:
            asked["closed"] = True

    async def sonarr(_db: Any) -> Sonarr:
        return Sonarr()

    from app.services.kodi import arr_clients

    monkeypatch.setattr(arr_clients, "_get_sonarr_client", sonarr)
    assert await title_language.original_language(None, "episode", "449190") == "en"
    assert asked == {"path": "/series", "params": {"tvdbId": 449190}, "closed": True}


async def test_original_language_never_blocks_the_cast(monkeypatch: pytest.MonkeyPatch) -> None:
    class Broken:
        async def get(self, *_a: Any, **_k: Any) -> Any:
            raise RuntimeError("Radarr en panne")

        async def close(self) -> None:
            pass

    async def radarr(_db: Any) -> Broken:
        return Broken()

    async def absent(_db: Any) -> None:
        return None

    from app.services.kodi import arr_clients

    monkeypatch.setattr(arr_clients, "_get_radarr_client", radarr)
    monkeypatch.setattr(arr_clients, "_get_sonarr_client", absent)
    assert await title_language.original_language(None, "movie", 1) == ""
    assert await title_language.original_language(None, "episode", 1) == ""
    assert await title_language.original_language(None, "movie", "pas-un-id") == ""


# ── Règle des pistes ─────────────────────────────────────────────────────────


def test_plan_finds_the_original_track_from_the_title_language() -> None:
    vf = {"index": 1, "language": "fr", "default": True, "original": False}
    vo = {"index": 2, "language": "en", "default": False, "original": False}
    full = {"url": f"/x/{ITEM}/4.srt", "label": "Français · fichier", "language": "fr"}
    # Langue originale connue : VO + sous-titres, même sans drapeau IsOriginal
    plan = appletv.plan_tracks([vf, vo], [full], "fr", "en")
    assert (plan["audio"], plan["subtitle"], plan["remux"]) == (vo, full, True)
    # Inconnue (Sonarr v3, Radarr absent) : comportement d'avant, la VF
    assert appletv.plan_tracks([vf, vo], [full], "fr")["audio"] is vf
    # Film français : la VO est la VF, pas de sous-titres complets
    assert appletv.plan_tracks([vf, vo], [full], "fr", "fr")["audio"] is vf
    # Langue originale absente du fichier (VF seule + anglais) : le drapeau, puis la VF
    assert appletv.plan_tracks([vf, vo], [full], "fr", "ja")["audio"] is vf


async def test_vlc_source_picks_the_original_track_of_a_multi_release(
    jellyfin_mobland: dict[str, Any],
) -> None:
    source = await tv_playback.vlc_source(None, ITEM, "en")
    assert source == {
        "suffix": ".mkv",
        "audio_index": 2,  # la VO n'est pas la piste par défaut : flux remuxé
        "chosen_audio": 2,
        "subtitle": {"index": 4, "ext": "srt"},  # le .srt complet, pas les forcés
    }
    # Sans langue originale : la VF par défaut + ses sous-titres forcés
    before = await tv_playback.vlc_source(None, ITEM)
    assert (before["audio_index"], before["chosen_audio"]) == (None, 1)
    assert before["subtitle"] == {"index": 3, "ext": "srt"}


# ── Chromecast ───────────────────────────────────────────────────────────────


def test_stream_url_asks_jellyfin_for_the_tracks() -> None:
    plain = parse_qs(urlsplit(jellyfin.stream_url("http://jf", "k", ITEM)).query)
    assert "AudioStreamIndex" not in plain and "SubtitleStreamIndex" not in plain
    url = jellyfin.stream_url("http://jf", "k", ITEM, audio_index=2, subtitle_index=4)
    query = parse_qs(urlsplit(url).query)
    assert query["AudioStreamIndex"] == ["2"] and query["SubtitleStreamIndex"] == ["4"]
    assert query["SubtitleMethod"] == ["Encode"]  # incrusté : le récepteur ignore un .srt


@contextlib.asynccontextmanager
async def _session() -> AsyncIterator[Any]:
    sessions = app.dependency_overrides[get_db]()
    try:
        yield await sessions.__anext__()
    finally:
        await sessions.aclose()


async def test_cast_to_chromecast_sends_original_audio_and_french_subtitles(
    client: AsyncClient,
    auth_headers: dict[str, str],
    jellyfin_mobland: dict[str, Any],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    async with _session() as db:
        device = CastDevice(
            uuid="5c1f3a52-7e0b-4c5e-9d0f-1a2b3c4d5e6f",
            name="Salon",
            ip="192.168.2.50",
            port=8009,
            model="Chromecast with Google TV",
            kind="chromecast",
        )
        db.add(device)
        await db.commit()
        device_id = device.id

    async def episode(_db: Any, tvdb_id: int, season: int, number: int) -> dict[str, Any]:
        return {
            "url": jellyfin.stream_url("http://jf", "key", ITEM),
            "content_type": "video/mp4",
            "title": f"MobLand · S{season:02d}E{number:02d} · Stick or Twist",
            "item_id": ITEM,
        }

    async def language(_db: Any, media_type: str, external_id: Any) -> str:
        assert (media_type, int(external_id)) == ("episode", 449190)
        return "en"

    cast: dict[str, Any] = {}

    async def cast_stream(_db: Any, _id: int, url: str, ctype: str, title: str | None) -> dict:
        cast.update(url=url, title=title)
        return {"status": "casting", "player_state": "PLAYING"}

    monkeypatch.setattr(jellyfin, "build_episode_stream", episode)
    monkeypatch.setattr(title_language, "original_language", language)
    monkeypatch.setattr(cast_service, "cast_stream", cast_stream)

    body = {"device_id": device_id, "tvdb_id": 449190, "season": 1, "episode": 1}
    result = (await client.post("/api/cast/play", json=body, headers=auth_headers)).json()
    assert result["status"] == "casting"
    query = parse_qs(urlsplit(cast["url"]).query)
    assert query["AudioStreamIndex"] == ["2"]  # la VO anglaise, pas la VF par défaut
    assert query["SubtitleStreamIndex"] == ["4"] and query["SubtitleMethod"] == ["Encode"]
