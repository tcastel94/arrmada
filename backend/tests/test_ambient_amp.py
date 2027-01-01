"""Écran d'appoint : un ampli débranché ne doit pas ralentir chaque relevé."""

from __future__ import annotations

import pytest

from app.api import ambient
from app.services import yamaha
from app.utils.cache import cache


@pytest.fixture(autouse=True)
def _clean_cache():
    cache.invalidate_pattern("ambient:amp*")
    yield
    cache.invalidate_pattern("ambient:amp*")


def _fake_state(monkeypatch: pytest.MonkeyPatch, online: bool) -> list[int | None]:
    calls: list[int | None] = []

    async def get_state(_db, service_id=None):
        calls.append(service_id)
        return {"devices": [{"name": "Ampli", "online": online, "power": "on"}]}

    monkeypatch.setattr(yamaha, "get_state", get_state)
    return calls


async def test_silent_amp_is_not_asked_again_at_each_poll(monkeypatch: pytest.MonkeyPatch) -> None:
    calls = _fake_state(monkeypatch, online=False)
    assert await ambient._amp(None, 16) is None
    cache.invalidate("ambient:amp:16")  # le cache de 5 s a expiré : relevé suivant
    assert await ambient._amp(None, 16) is None
    assert calls == [16]


async def test_silent_amp_is_retried_later_and_other_amps_still_answer(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    _fake_state(monkeypatch, online=False)
    assert await ambient._amp(None, 16) is None

    _fake_state(monkeypatch, online=True)
    assert (await ambient._amp(None, 17))["power"] == "on"  # l'autre pièce n'est pas touchée

    monkeypatch.setattr(ambient, "AMP_RETRY_SECONDS", 0)
    cache.invalidate("ambient:amp:16")
    assert (await ambient._amp(None, 16))["power"] == "on"  # rebranché : il revient
