"""Décor d'un écran d'appoint : la maison (salon) ou la salle obscure (cinéma).

UNE SEULE APPLI, PLUSIEURS VISAGES (ADR-026)
Chaque écran appairé a déjà sa pièce et sa mise en page (ADR-023). Le décor
s'y ajoute : « house » dessine la maison, dont les fenêtres suivent les vraies
lumières ; « cinema » dessine une salle, dont les spots suivent les ampoules,
avec les ambiances (scènes) de la pièce. « classic » : l'affichage d'avant.

Tout ce que le décor montre se CHOISIT dans la web app : aucune entité n'est
écrite dans le code, l'appli sert à d'autres maisons.

CE QUE LA TABLETTE PEUT DÉCLENCHER
Les ambiances choisies par l'administrateur, et l'extinction de LA lampe de la
pièce. Elle envoie un RANG (« la 2e ambiance »), jamais un identifiant
d'entité : elle ne peut donc rien demander d'autre à Home Assistant.

Une ampoule injoignable (interrupteur mural coupé) est « unavailable », pas
« off » : la nuance est gardée jusqu'à l'écran, sinon on croirait la lampe
éteinte et l'ambiance sans effet inexpliqué.

LA PAGE INTÉGRÉE
Une adresse du réseau local que l'écran ouvre par-dessus son affichage (plan de
la maison, Grafana…). Elle peut contenir une clé d'accès : seul l'écran qui la
porte la reçoit, et ArrMada ne la contacte jamais.

LE DESSIN VENU D'UNE PAGE
La maison dessinée par ArrMada est la même pour tous. Une page du réseau local
peut la remplacer par la vraie (`scene_url`) : l'écran la pose dans le cadre du
dessin, et garde le sien tant qu'elle ne s'est pas annoncée prête.
"""

from __future__ import annotations

from datetime import date
from typing import Any, Literal
from urllib.parse import urlsplit

from pydantic import BaseModel, Field, field_validator

# Emplacements dessinés (mêmes noms dans frontend/src/lib/screen-decor.ts)
HOUSE_SPOTS = (
    "etage_gauche",
    "etage_centre",
    "etage_droite",
    "rdc_gauche",
    "rdc_centre",
    "rdc_droite",
    "veranda",
    "sous_sol_gauche",
    "sous_sol_droite",
)
CINEMA_SPOTS = ("spot_1", "spot_2", "spot_3", "spot_4", "spot_5")
SPOTS = HOUSE_SPOTS + CINEMA_SPOTS

TEMPO = ("bleu", "blanc", "rouge")
UNAVAILABLE = ("unavailable", "unknown", "none", "")


def _entity(value: str | None, *domains: str) -> str | None:
    """Identifiant HA nettoyé, vérifié (forme et domaine) ; None s'il est vide."""
    from app.services.screen_layout import ENTITY_ID

    value = (value or "").strip() or None
    if value is None:
        return None
    if not ENTITY_ID.match(value) or value.split(".", 1)[0] not in domains:
        raise ValueError(f"Entité Home Assistant attendue : {' ou '.join(domains)}")
    return value


class DecorLight(BaseModel):
    """Une lampe et la fenêtre (ou le spot) qui la représente."""

    spot: Literal[SPOTS]  # type: ignore[valid-type]
    name: str = Field(max_length=30)
    entity: str

    @field_validator("entity")
    @classmethod
    def _light(cls, value: str) -> str:
        found = _entity(value, "light")
        if found is None:
            raise ValueError("Lampe manquante")
        return found


class DecorBin(BaseModel):
    """Un bac : date de la prochaine collecte, et témoin « déjà sorti »."""

    name: str = Field(max_length=30)
    entity: str
    done: str | None = None

    @field_validator("entity")
    @classmethod
    def _date(cls, value: str) -> str:
        found = _entity(value, "sensor", "input_datetime")
        if found is None:
            raise ValueError("Capteur de date manquant")
        return found

    @field_validator("done")
    @classmethod
    def _done(cls, value: str | None) -> str | None:
        return _entity(value, "input_boolean", "binary_sensor")


class DecorSchool(BaseModel):
    """Premier cours d'un enfant (capteur dont l'état est l'heure)."""

    name: str = Field(max_length=30)
    entity: str

    @field_validator("entity")
    @classmethod
    def _sensor(cls, value: str) -> str:
        found = _entity(value, "sensor")
        if found is None:
            raise ValueError("Capteur manquant")
        return found


class DecorScene(BaseModel):
    """Une ambiance que l'écran peut lancer."""

    name: str = Field(max_length=30)
    entity: str

    @field_validator("entity")
    @classmethod
    def _scene(cls, value: str) -> str:
        found = _entity(value, "scene")
        if found is None:
            raise ValueError("Scène manquante")
        return found


def _web_address(value: str) -> str:
    """Adresse http(s) nettoyée ; ValueError sinon."""
    value = value.strip()
    parts = urlsplit(value)
    # « javascript: » ou « file: » s'exécuteraient avec les droits de l'écran
    if parts.scheme not in ("http", "https") or not parts.hostname:
        raise ValueError("Adresse attendue : http://… ou https://…")
    if parts.username or parts.password:
        raise ValueError("Pas d'identifiants dans l'adresse")
    return value


class DecorPage(BaseModel):
    """Page web que l'écran ouvre par-dessus la maison."""

    name: str = Field(min_length=1, max_length=30)
    url: str = Field(max_length=500)

    @field_validator("url")
    @classmethod
    def _http(cls, value: str) -> str:
        return _web_address(value)


class Decor(BaseModel):
    """Décor complet d'un écran ; tout est facultatif."""

    kind: Literal["classic", "house", "cinema"] = "classic"
    lights: list[DecorLight] = Field(default_factory=list, max_length=len(SPOTS))
    alarm: str | None = None
    car: str | None = None
    tempo_today: str | None = None
    tempo_tomorrow: str | None = None
    bins: list[DecorBin] = Field(default_factory=list, max_length=5)
    school: list[DecorSchool] = Field(default_factory=list, max_length=4)
    holidays: str | None = None
    scenes: list[DecorScene] = Field(default_factory=list, max_length=6)
    # Lampe éteinte par le bouton « Éteindre »
    scene_light: str | None = None
    page: DecorPage | None = None
    # Page posée à la place du dessin de la maison
    scene_url: str | None = Field(default=None, max_length=500)

    @field_validator("scene_url")
    @classmethod
    def _scene_url(cls, value: str | None) -> str | None:
        return _web_address(value) if (value or "").strip() else None

    @field_validator("lights")
    @classmethod
    def _one_light_per_spot(cls, value: list[DecorLight]) -> list[DecorLight]:
        spots = [light.spot for light in value]
        if len(set(spots)) != len(spots):
            raise ValueError("Une seule lampe par emplacement")
        return value

    @field_validator("alarm")
    @classmethod
    def _alarm(cls, value: str | None) -> str | None:
        return _entity(value, "alarm_control_panel")

    @field_validator("car")
    @classmethod
    def _car(cls, value: str | None) -> str | None:
        return _entity(value, "device_tracker", "binary_sensor")

    @field_validator("tempo_today", "tempo_tomorrow")
    @classmethod
    def _tempo(cls, value: str | None) -> str | None:
        return _entity(value, "sensor")

    @field_validator("holidays")
    @classmethod
    def _holidays(cls, value: str | None) -> str | None:
        return _entity(value, "binary_sensor")

    @field_validator("scene_light")
    @classmethod
    def _scene_light(cls, value: str | None) -> str | None:
        return _entity(value, "light")

    def entities(self) -> list[str]:
        """Entités à lire dans Home Assistant (les scènes n'ont pas d'état utile)."""
        found = [light.entity for light in self.lights]
        found += [self.alarm, self.car, self.tempo_today, self.tempo_tomorrow, self.holidays]
        for item in self.bins:
            found += [item.entity, item.done]
        found += [row.entity for row in self.school]
        return list(dict.fromkeys(entity for entity in found if entity))


# ── Mise en forme (sans réseau : testée seule) ────────────────


def _value(state: dict[str, Any] | None) -> str | None:
    """État lisible, None si absent ou indisponible."""
    raw = str((state or {}).get("state", ""))
    return None if raw.lower() in UNAVAILABLE else raw


def _light_view(light: DecorLight, state: dict[str, Any] | None) -> dict[str, Any]:
    raw = _value(state)
    attrs = (state or {}).get("attributes") or {}
    rgb = attrs.get("rgb_color")
    color = (
        [int(c) for c in rgb]
        if isinstance(rgb, (list, tuple))
        and len(rgb) == 3
        and all(isinstance(c, (int, float)) and 0 <= c <= 255 for c in rgb)
        else None
    )
    level = attrs.get("brightness")
    return {
        "spot": light.spot,
        "name": light.name,
        "state": "unavailable" if raw is None else ("on" if raw == "on" else "off"),
        "color": color if raw == "on" else None,
        "level": round(level / 255, 2) if raw == "on" and isinstance(level, (int, float)) else None,
    }


def _days_until(raw: str | None, today: date) -> int | None:
    """« 2026-12-22 » (ou date et heure) → nombre de jours ; None si illisible."""
    try:
        return (date.fromisoformat(str(raw)[:10]) - today).days
    except ValueError:
        return None


def decor_view(
    decor: Decor, states: dict[str, dict[str, Any] | None], today: date
) -> dict[str, Any]:
    """Ce que la tablette reçoit : des valeurs, jamais les identifiants d'entités."""

    def read(entity: str | None) -> str | None:
        return _value(states.get(entity)) if entity else None

    def tempo(entity: str | None) -> str | None:
        value = (read(entity) or "").lower()
        return value if value in TEMPO else None

    bins = []
    for item in decor.bins:
        days = _days_until(read(item.entity), today)
        if days is not None and days >= 0:
            # Date et non nombre de jours : l'écran reste juste après minuit
            bins.append(
                {
                    "name": item.name,
                    "date": str(read(item.entity))[:10],
                    "done": read(item.done) == "on",
                }
            )
    car = read(decor.car)
    holidays = read(decor.holidays)
    return {
        "kind": decor.kind,
        "lights": [_light_view(light, states.get(light.entity)) for light in decor.lights],
        "alarm": read(decor.alarm),
        "car": None if car is None else car in ("home", "on"),
        "tempo_today": tempo(decor.tempo_today),
        "tempo_tomorrow": tempo(decor.tempo_tomorrow),
        "bins": bins,
        "holidays": None if holidays is None else holidays == "on",
        "school": [{"name": row.name, "value": read(row.entity)} for row in decor.school],
        "scenes": [scene.name for scene in decor.scenes],
        "can_turn_off": decor.scene_light is not None,
        "page": decor.page.model_dump() if decor.page else None,
        "scene_url": decor.scene_url if decor.kind == "house" else None,
    }


def scene_order(decor: Decor, data: dict[str, Any]) -> tuple[str, str]:
    """Demande de la tablette → (« domaine/service », entité). ValueError si non permise.

    `{"scene": 1}` : la 2e ambiance de CET écran ; `{"off": true}` : éteindre.
    """
    if data.get("off") is True:
        if decor.scene_light is None:
            raise ValueError("Aucune lampe à éteindre sur cet écran")
        return "light/turn_off", decor.scene_light
    rank = data.get("scene")
    if isinstance(rank, bool) or not isinstance(rank, int) or not 0 <= rank < len(decor.scenes):
        raise ValueError("Ambiance inconnue sur cet écran")
    return "scene/turn_on", decor.scenes[rank].entity
