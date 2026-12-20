"""Dates comparées à ActivityEvent.ts : heure UTC SANS fuseau.

La colonne est un TIMESTAMP WITHOUT TIME ZONE. PostgreSQL (asyncpg) refuse une
date avec fuseau (DataError), alors que SQLite, la base des tests, l'accepte :
le bug ne se voyait qu'en production. On inspecte donc les valeurs envoyées.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

import pytest
from sqlalchemy import DateTime
from sqlalchemy.ext.asyncio import AsyncSession

from app.services import subtitle_guardian as sg
from app.services.activity_log import query_events
from app.tasks.kodi_playback_task import _recent_arrmada_play


@pytest.fixture
def naive_binds(monkeypatch: pytest.MonkeyPatch) -> list[datetime]:
    """Valeurs envoyées aux colonnes DateTime sans fuseau."""
    seen: list[datetime] = []
    execute = AsyncSession.execute

    async def spy(self: AsyncSession, statement: Any, *args: Any, **kwargs: Any) -> Any:
        for bind in statement.compile().bind_names:
            if isinstance(bind.type, DateTime) and not bind.type.timezone:
                seen.append(bind.value)
        return await execute(self, statement, *args, **kwargs)

    monkeypatch.setattr(AsyncSession, "execute", spy)
    return seen


async def test_activity_dates_are_sent_without_timezone(naive_binds: list[datetime]) -> None:
    await sg._interest([])
    async with sg.session_factory() as db:  # base de test (conftest)
        await _recent_arrmada_play(db, 438631)
        await query_events(db, since_ts=int(datetime.now(UTC).timestamp()))
    assert len(naive_binds) == 3
    assert [d for d in naive_binds if d.tzinfo is not None] == []
