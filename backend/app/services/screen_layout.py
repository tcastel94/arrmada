"""Affichage d'un écran d'appoint : quels widgets, à quelle heure (ADR-023).

Chaque écran d'appoint (tablette) a sa mise en page, réglée dans la web app
(Réglages → Kodi → Appareils → l'écran → Affichage) et rangée en JSON dans
`devices.screen_layout`. Sans réglage : l'affichage d'avant (tout).

    {
      "default": ["clock", "tonight", "upcoming", "downloads", "amp"],
      "slots": [
        {"start": "07:00", "end": "09:00", "widgets": ["clock", "weather", "home"]},
        {"start": "23:00", "end": "07:00", "widgets": ["clock"]}
      ],
      "weather_entity": "weather.maison",
      "home_entities": ["sensor.temperature_salon", "binary_sensor.porte_entree"]
    }

Un créneau qui finit avant de commencer (23:00 → 07:00) passe minuit. Le
premier créneau qui contient l'heure l'emporte ; hors de tout créneau,
c'est `default`.

POURQUOI LA TABLETTE CHOISIT LE CRÉNEAU, ET PAS LE SERVEUR
Le serveur tourne dans un conteneur dont le fuseau horaire n'est pas
forcément celui de la maison, et la page ne relit le serveur que toutes les
10 s. La tablette, elle, connaît l'heure locale à la seconde : elle reçoit
la mise en page entière et bascule d'elle-même à l'heure dite. Le serveur ne
fait que calculer les données des widgets utilisés dans AU MOINS un créneau
(inutile d'interroger Home Assistant si aucun créneau ne l'affiche).

Pendant une lecture, la séance (heure de fin, télécommande) passe toujours
devant : la mise en page ne concerne que l'écran « au repos ».
"""

from __future__ import annotations

import json
import re
from typing import Any

from pydantic import BaseModel, Field, field_validator, model_validator

from app.services.screen_decor import Decor

# Catalogue des widgets, dans l'ordre de l'affichage par défaut
WIDGETS = (
    "clock",
    "tonight",
    "upcoming",
    "downloads",
    "amp",
    "weather",
    "home",
    "tempo",
    "school",
)
DEFAULT_WIDGETS = ["clock", "tonight", "upcoming", "downloads", "amp"]

MAX_SLOTS = 12
MAX_HOME_ENTITIES = 8

_TIME = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
# Identifiant d'entité Home Assistant : domaine.objet (minuscules, chiffres, _)
ENTITY_ID = re.compile(r"^[a-z_]+\.[a-z0-9_]+$")


def _check_widgets(value: list[str]) -> list[str]:
    unknown = [w for w in value if w not in WIDGETS]
    if unknown:
        raise ValueError(f"Widget inconnu : {', '.join(unknown)}")
    if len(set(value)) != len(value):
        raise ValueError("Un widget ne peut figurer qu'une fois par créneau")
    return value


class Slot(BaseModel):
    """Un créneau : de `start` à `end` (heure locale de la tablette), ces widgets."""

    start: str
    end: str
    widgets: list[str] = Field(max_length=len(WIDGETS))

    @field_validator("start", "end")
    @classmethod
    def _time(cls, value: str) -> str:
        if not _TIME.match(value):
            raise ValueError("Heure attendue au format HH:MM (00:00 à 23:59)")
        return value

    @field_validator("widgets")
    @classmethod
    def _widgets(cls, value: list[str]) -> list[str]:
        return _check_widgets(value)

    @model_validator(mode="after")
    def _not_empty(self) -> Slot:
        if self.start == self.end:
            raise ValueError("Un créneau doit durer au moins une minute")
        return self


class ScreenLayout(BaseModel):
    """Mise en page complète d'un écran (validée à l'enregistrement)."""

    default: list[str] = Field(
        default_factory=lambda: list(DEFAULT_WIDGETS), max_length=len(WIDGETS)
    )
    slots: list[Slot] = Field(default_factory=list, max_length=MAX_SLOTS)
    weather_entity: str | None = None
    home_entities: list[str] = Field(default_factory=list, max_length=MAX_HOME_ENTITIES)
    # Noms à l'écran, quand celui de HA est trop long (« Voiture », « Véranda »)
    home_names: dict[str, str] = Field(default_factory=dict, max_length=MAX_HOME_ENTITIES)
    # Maison ou salle obscure (ADR-026) ; « classic » : pas de dessin
    decor: Decor = Field(default_factory=Decor)

    @field_validator("default")
    @classmethod
    def _default(cls, value: list[str]) -> list[str]:
        return _check_widgets(value)

    @field_validator("weather_entity")
    @classmethod
    def _weather(cls, value: str | None) -> str | None:
        value = (value or "").strip() or None
        if value is not None and not (ENTITY_ID.match(value) and value.startswith("weather.")):
            raise ValueError("Entité météo attendue (weather.…)")
        return value

    @field_validator("home_entities")
    @classmethod
    def _home(cls, value: list[str]) -> list[str]:
        cleaned = [v.strip() for v in value]
        bad = [v for v in cleaned if not ENTITY_ID.match(v)]
        if bad:
            raise ValueError(f"Entité Home Assistant invalide : {', '.join(bad)}")
        if len(set(cleaned)) != len(cleaned):
            raise ValueError("Une entité ne peut figurer qu'une fois")
        return cleaned

    @field_validator("home_names")
    @classmethod
    def _names(cls, value: dict[str, str]) -> dict[str, str]:
        return {k: v.strip()[:30] for k, v in value.items() if ENTITY_ID.match(k) and v.strip()}

    def used_widgets(self) -> set[str]:
        """Widgets affichés dans au moins un créneau (ou par défaut)."""
        used = set(self.default)
        for slot in self.slots:
            used.update(slot.widgets)
        return used


def load(raw: str | None) -> ScreenLayout:
    """Mise en page enregistrée ; illisible ou absente → celle par défaut.

    Une valeur abîmée en base ne doit jamais vider l'écran du salon : on
    retombe sur l'affichage d'avant.
    """
    if not raw:
        return ScreenLayout()
    try:
        return ScreenLayout.model_validate(json.loads(raw))
    except (ValueError, TypeError):
        return ScreenLayout()


def dump(layout: ScreenLayout) -> str:
    return json.dumps(layout.model_dump(), ensure_ascii=False, separators=(",", ":"))


def active_widgets(layout: ScreenLayout, hhmm: str) -> list[str]:
    """Widgets à afficher à l'heure `hhmm` (« 07:30 »).

    Même règle que la tablette (frontend/src/lib/ambient.ts, activeWidgets) :
    gardée ici pour les tests et pour la documentation de la règle.
    """
    for slot in layout.slots:
        if slot.start < slot.end:
            inside = slot.start <= hhmm < slot.end
        else:  # passe minuit : 23:00 → 07:00
            inside = hhmm >= slot.start or hhmm < slot.end
        if inside:
            return slot.widgets
    return layout.default


def public_view(layout: ScreenLayout) -> dict[str, Any]:
    """Ce que la tablette reçoit : créneaux et widgets, sans les entités HA.

    Les identifiants d'entités restent côté serveur : la tablette ne reçoit
    que les valeurs à afficher (widget « home »).
    """
    return {
        "default": layout.default,
        "slots": [slot.model_dump() for slot in layout.slots],
    }
