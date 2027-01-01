"""Annonce de lecture à Home Assistant (webhook) : contenu, filtres, pannes."""

import asyncio
import json

import httpx
import pytest

from app.services import playback_hook


def _run(data, handler, url="http://ha.test:8123"):
    async def find_url():
        return url

    def factory():
        return httpx.AsyncClient(transport=httpx.MockTransport(handler))

    return asyncio.run(
        playback_hook.announce("cinema", data, find_url=find_url, client_factory=factory)
    )


@pytest.mark.parametrize("event", ["play", "pause", "resume", "stop"])
def test_event_reaches_the_webhook(event):
    seen = []

    def handler(request):
        seen.append((request.method, str(request.url), json.loads(request.content)))
        return httpx.Response(200)

    assert _run({"event": event, "title": "Film privé", "media_type": "movie"}, handler)
    method, url, body = seen[0]
    assert (method, url) == ("POST", "http://ha.test:8123/api/webhook/arrmada_lecture")
    # Exactement ces champs : le titre ne sort pas d'ArrMada
    assert body == {"room": "cinema", "event": event, "media_type": "movie", "ended": False}


@pytest.mark.parametrize("data", [{"event": "progress"}, {}, {"event": "autre"}])
def test_nothing_sent_when_nothing_changes(data):
    def handler(request):
        raise AssertionError("aucun appel attendu")

    assert _run(data, handler) is False


@pytest.mark.parametrize(
    ("percentage", "ended"), [(100, True), (90, True), (42.5, False), (None, False), ("x", False)]
)
def test_stop_says_whether_the_video_was_finished(percentage, ended):
    body = playback_hook.message("cinema", {"event": "stop", "percentage": percentage})
    assert body["ended"] is ended


def test_pause_near_the_end_is_not_an_end():
    assert playback_hook.message("cinema", {"event": "pause", "percentage": 95})["ended"] is False


def test_without_home_assistant_nothing_is_sent():
    def handler(request):
        raise AssertionError("aucun appel attendu")

    assert _run({"event": "pause"}, handler, url=None) is False


def test_home_assistant_down_never_raises():
    def handler(request):
        raise httpx.ConnectError("injoignable")

    assert _run({"event": "pause"}, handler) is False
    assert _run({"event": "pause"}, lambda request: httpx.Response(500)) is False
