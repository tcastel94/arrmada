"""Ce que fait le copilote en ce moment, en un mot (voyant d'état).

Pour un afficheur extérieur (écran de bureau, widget) qui veut animer un
personnage : au repos, travaille, attend une validation, vient de finir.
Rien d'autre ne sort d'ici : ni question, ni réponse, ni nom d'outil.

Analogie exploitation : c'est le voyant en façade du serveur, pas la console.
On regarde passer les événements d'un tour (ceux déjà émis par ``agent``)
et on n'en retient que l'état.

En mémoire, comme les conversations : un redémarrage repart « au repos ».
"""

from __future__ import annotations

import contextlib
import time
from collections.abc import Iterator
from typing import Any, Literal

State = Literal["idle", "busy", "waiting", "done"]

LABELS: dict[State, str] = {
    "idle": "Au repos",
    "busy": "Travaille",
    "waiting": "Attend ta validation",
    "done": "Vient de finir",
}

# Durée d'affichage de « vient de finir ». Assez long pour qu'un programme qui
# interroge toutes les quelques secondes ne le rate pas.
DONE_SECONDS = 30


class Turn:
    """Un tour en cours : ``busy``, ou ``waiting`` tant qu'une action est à valider."""

    def __init__(self) -> None:
        self.state: State = "busy"
        self.since = time.time()
        self.succeeded = False

    def _set(self, state: State) -> None:
        if state != self.state:
            self.state = state
            self.since = time.time()

    def observe(self, name: str, data: dict[str, Any]) -> None:
        """Met l'état à jour d'après un événement de ``agent.run_turn``."""
        if name == "confirm" and not data.get("auto"):  # mode auto : personne n'est attendu
            self._set("waiting")
        elif name == "confirm_result":
            self._set("busy")
        elif name == "done":
            self.succeeded = bool(data.get("ok"))


_turns: set[Turn] = set()  # plusieurs conversations peuvent tourner en même temps
_finished_at: float | None = None  # fin du dernier tour réussi
_idle_since = time.time()


@contextlib.contextmanager
def track() -> Iterator[Turn]:
    """Suit un tour, du début à sa fin, même s'il échoue ou s'il est annulé."""
    global _finished_at, _idle_since
    turn = Turn()
    _turns.add(turn)
    try:
        yield turn
    finally:
        _turns.discard(turn)
        # Erreur, refus ou bouton « Arrêter » : retour direct au repos
        _finished_at = time.time() if turn.succeeded else None
        _idle_since = time.time()


def snapshot() -> dict[str, Any]:
    """État global : ``waiting`` l'emporte sur ``busy``, puis ``done``, puis ``idle``."""
    state: State
    for state in ("waiting", "busy"):
        started = [turn.since for turn in _turns if turn.state == state]
        if started:
            return _view(state, min(started))
    if _finished_at is None:
        return _view("idle", _idle_since)
    if time.time() - _finished_at < DONE_SECONDS:
        return _view("done", _finished_at)
    return _view("idle", _finished_at + DONE_SECONDS)


def _view(state: State, since: float) -> dict[str, Any]:
    return {"state": state, "label": LABELS[state], "since": int(since)}


def clear() -> None:
    """Remet tout au repos (tests)."""
    global _finished_at, _idle_since
    _turns.clear()
    _finished_at = None
    _idle_since = time.time()
