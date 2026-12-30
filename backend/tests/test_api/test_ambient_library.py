"""Bloc « library » de l'écran d'appoint : nombres de titres et espace libre."""

from __future__ import annotations

import pytest
from httpx import AsyncClient

from app.api import system
from app.services import watchlist

GB = 1024**3
MEDIA = [
    {"type": "movie", "title": "Dune", "has_file": True},
    {"type": "movie", "title": "Pas là", "has_file": False},
    {"type": "series", "title": "The Bear", "has_file": True, "episodes_have": 28},
    {"type": "series", "title": "Severance", "has_file": True, "episodes_have": 19},
    {"type": "series", "title": "Vide", "has_file": False, "episodes_have": 0},
]
# Le même volume vu deux fois, plus la petite partition de configuration
DISKS = [
    {"path": "/config", "total_bytes": 100 * GB, "free_bytes": 90 * GB},
    {"path": "/movies", "total_bytes": 40_000 * GB, "free_bytes": 3_000 * GB},
    {"path": "/tv", "total_bytes": 40_000 * GB, "free_bytes": 3_000 * GB},
]


def _fake(monkeypatch: pytest.MonkeyPatch, media, disks) -> None:
    async def library(_db):
        return media

    async def disk_space(_db):
        if isinstance(disks, Exception):
            raise disks
        return disks

    monkeypatch.setattr(watchlist, "_library", library)
    monkeypatch.setattr(system, "_fetch_disk_space", disk_space)


async def _read(client: AsyncClient, headers: dict) -> dict | None:
    reply = await client.get("/api/ambient", headers=headers)
    assert reply.status_code == 200
    return reply.json()["library"]


@pytest.mark.asyncio
async def test_only_titles_on_disk_and_one_volume(client, auth_headers, monkeypatch) -> None:
    _fake(monkeypatch, MEDIA, DISKS)
    assert await _read(client, auth_headers) == {
        "movies": 1,
        "series": 2,
        "episodes": 47,
        "free_bytes": 3_000 * GB,  # pas 6 000 : /movies et /tv sont le même volume
        "total_bytes": 40_000 * GB,
    }


@pytest.mark.asyncio
async def test_services_down_is_null_not_zero(client, auth_headers, monkeypatch) -> None:
    _fake(monkeypatch, [], DISKS)
    assert await _read(client, auth_headers) is None


@pytest.mark.asyncio
async def test_unreadable_disk_keeps_the_counts(client, auth_headers, monkeypatch) -> None:
    _fake(monkeypatch, MEDIA, RuntimeError("diskspace"))
    shown = await _read(client, auth_headers)
    assert (shown["movies"], shown["series"], shown["total_bytes"]) == (1, 2, 0)
