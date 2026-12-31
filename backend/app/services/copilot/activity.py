"""Ce que fait le copilote en ce moment, en un mot (voyant d'état).

Pour un afficheur extérieur (écran de bureau, widget) qui veut animer un
personnage : au repos, travaille, attend une validation, vient de finir.
S'y ajoute le type d'action en cours (« Cherche dans la bibliothèque »), pris
dans une liste fermée d'après l'outil appelé. Rien d'autre ne sort d'ici : ni
question, ni réponse, ni titre, ni argument d'outil.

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

from app.services.copilot import tools

State = Literal["idle", "busy", "waiting", "done"]

LABELS: dict[State, str] = {
    "idle": "Au repos",
    "busy": "Travaille",
    "waiting": "Attend ta validation",
    "done": "Vient de finir",
}

# Type d'action → libellé court. Liste fermée : l'afficheur associe une
# animation à chaque clé, en ajouter une se fait donc des deux côtés. Un libellé
# tient sur deux lignes de 15 caractères (petit écran).
ACTIONS: dict[str, str] = {
    "think": "Réfléchit",
    "write": "Rédige sa réponse",
    "library": "Cherche dans la bibliothèque",
    "downloads": "Regarde les téléchargements",
    "system": "Vérifie l'installation",
    "quality": "Compare la qualité vidéo",
    "docs": "Lit la documentation",
    "request": "Lance un téléchargement",
    "repair": "Débloque un téléchargement",
    "maintain": "Relance Radarr et compagnie",
    "slim": "Allège la bibliothèque",
    "tune": "Règle la qualité vidéo",
}

ACTION_OF_TOOL: dict[str, str] = {
    # Lecture
    "search_library": "library",
    "get_media_details": "library",
    "list_heavy_remux": "library",
    "get_download_queue": "downloads",
    "diagnose_download": "downloads",
    "get_overview": "system",
    "get_arr_health": "system",
    "get_arr_config": "system",
    "get_indexers": "system",
    "get_docker_logs": "system",
    "get_disk_space": "system",
    "get_activity_log": "system",
    "get_setup_checklist": "system",
    "get_quality_profiles": "quality",
    "get_custom_formats": "quality",
    "audit_trash_guides": "quality",
    "search_trash_guides": "quality",
    "search_arrmada_docs": "docs",
    "read_arrmada_doc": "docs",
    "web_search": "docs",
    "web_fetch": "docs",
    # Outils qui agissent
    "media_action": "request",
    "unblock_download": "repair",
    "import_download": "repair",
    "replace_download": "repair",
    "sabnzbd_action": "repair",
    "arr_command": "maintain",
    "replace_remux": "slim",
    "update_quality_profile": "tune",
    "clone_quality_profile": "tune",
    "assign_quality_profile": "tune",
    "apply_trash_profile": "tune",
}


def action_of(tool_name: str) -> str:
    """Type d'action d'un outil ; « think » pour un nom inconnu, jamais le nom lui-même."""
    tool = tools.resolve(tool_name)  # tolère la casse, comme l'exécution
    return ACTION_OF_TOOL.get(tool.name if tool else tool_name, "think")


# Durée d'affichage de « vient de finir ». Assez long pour qu'un programme qui
# interroge toutes les quelques secondes ne le rate pas.
DONE_SECONDS = 30


class Turn:
    """Un tour en cours : ``busy``, ou ``waiting`` tant qu'une action est à valider."""

    def __init__(self) -> None:
        self.state: State = "busy"
        self.since = time.time()
        self.succeeded = False
        # Reste sur le dernier outil pendant que le modèle en lit le résultat :
        # un outil dure souvent moins d'une seconde, l'afficheur le raterait.
        self.action = "think"
        self._action_by_tool_id: dict[str, str] = {}

    def _set(self, state: State) -> None:
        if state != self.state:
            self.state = state
            self.since = time.time()

    def observe(self, name: str, data: dict[str, Any]) -> None:
        """Met l'état à jour d'après un événement de ``agent.run_turn``."""
        if name == "text" and str(data.get("delta", "")).strip():
            self.action = "write"
        elif name == "tool_start":
            self.action = action_of(str(data.get("name", "")))
            self._action_by_tool_id[str(data.get("id"))] = self.action
        elif name == "confirm":
            # Plusieurs actions demandées d'un coup passent une par une : c'est celle-ci
            self.action = self._action_by_tool_id.get(str(data.get("tool_id")), self.action)
            if not data.get("auto"):  # mode auto : personne n'est attendu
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
        started = [turn for turn in _turns if turn.state == state]
        if started:
            oldest = min(started, key=lambda turn: turn.since)
            return _view(state, oldest.since, oldest.action)
    if _finished_at is None:
        return _view("idle", _idle_since)
    if time.time() - _finished_at < DONE_SECONDS:
        return _view("done", _finished_at)
    return _view("idle", _finished_at + DONE_SECONDS)


def _view(state: State, since: float, action: str | None = None) -> dict[str, Any]:
    # Au travail, le libellé dit à quoi ; en attente, il dit surtout qu'on t'attend
    label = ACTIONS[action] if state == "busy" and action else LABELS[state]
    return {"state": state, "label": label, "since": int(since), "action": action}


def clear() -> None:
    """Remet tout au repos (tests)."""
    global _finished_at, _idle_since
    _turns.clear()
    _finished_at = None
    _idle_since = time.time()
