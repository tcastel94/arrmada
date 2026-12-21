"""Home Assistant : météo, entités et décor des écrans d'appoint (lecture, sauf ambiances).

Home Assistant s'ajoute comme les autres services (Réglages → Services) :
son adresse (http://192.168.x.x:8123) et un jeton d'accès longue durée
(profil HA → Sécurité → Jetons d'accès longue durée), chiffré en base comme
les clés API (Fernet).

CE QU'ARRMADA FAIT AVEC CE JETON, ET RIEN D'AUTRE
  - GET /api/            test de connexion (« API running. ») ;
  - GET /api/config      version de HA (page Services) ;
  - GET /api/states      liste des entités, pour les choisir dans la web app
                         (administrateur seulement) ;
  - GET /api/states/<id> valeur des entités choisies pour une tablette ;
  - POST /api/services/weather/get_forecasts?return_response
                         prévisions de l'entité météo. C'est un « service »
                         au sens de HA, mais il ne fait que RÉPONDRE : aucun
                         état n'est modifié, rien n'est allumé ni éteint.
  - POST /api/services/scene/turn_on et /light/turn_off
                         SEULES ÉCRITURES (ADR-026) : les ambiances et la lampe
                         choisies par l'administrateur pour un écran, quand on
                         les touche sur cet écran. Aucune par défaut.
Aucune autre route n'est appelée : pas d'alarme, pas de serrure. La tablette,
elle, ne parle jamais à HA : elle reçoit des valeurs déjà mises en forme par
le serveur, et seulement celles des entités choisies.

PIÈGE : un jeton longue durée a les droits de l'utilisateur HA qui l'a créé.
Le mieux est un utilisateur HA dédié, non administrateur (« arrmada »), pour
que ce jeton ne puisse pas modifier la configuration de HA s'il fuyait.
"""

from __future__ import annotations

import asyncio
import time
from datetime import date, datetime
from typing import Any

import httpx
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.services.arr_client import ArrBaseClient, HealthStatus
from app.services.screen_decor import Decor, decor_view
from app.utils.logger import get_logger

logger = get_logger(__name__)

SERVICE_TYPE = "homeassistant"

# Conditions météo de HA (weather.*) → libellé et pictogramme de la tablette
CONDITIONS: dict[str, tuple[str, str]] = {
    "clear-night": ("Nuit claire", "moon"),
    "cloudy": ("Couvert", "cloud"),
    "exceptional": ("Exceptionnel", "alert"),
    "fog": ("Brouillard", "fog"),
    "hail": ("Grêle", "hail"),
    "lightning": ("Orage", "storm"),
    "lightning-rainy": ("Orage et pluie", "storm"),
    "partlycloudy": ("Éclaircies", "partly"),
    "pouring": ("Averses", "rain"),
    "rainy": ("Pluie", "rain"),
    "snowy": ("Neige", "snow"),
    "snowy-rainy": ("Pluie et neige", "snow"),
    "sunny": ("Ensoleillé", "sun"),
    "windy": ("Venteux", "wind"),
    "windy-variant": ("Venteux et nuageux", "wind"),
}

UNAVAILABLE = ("unavailable", "unknown", "none", "")

# Seuls services de HA qu'un écran peut déclencher (voir screen_decor.scene_order)
ORDERS = ("scene/turn_on", "light/turn_off")


class HomeAssistantClient(ArrBaseClient):
    """Client REST de Home Assistant (jeton « Bearer »)."""

    API_PREFIX: str = "/api"

    @property
    def client(self) -> httpx.AsyncClient:
        """En-tête Authorization: Bearer (HA n'accepte pas X-Api-Key)."""
        if self._client is None or self._client.is_closed:
            self._client = httpx.AsyncClient(
                base_url=self.base_url,
                headers={"Authorization": f"Bearer {self.api_key}"},
                timeout=self.timeout,
            )
        return self._client

    async def health_check(self) -> HealthStatus:
        start = time.monotonic()
        try:
            await self.get("/")  # {"message": "API running."}
            version = None
            try:
                config = await self.get("/config")
                version = str(config.get("version") or "") or None
            except Exception:  # version facultative
                version = None
            return HealthStatus(
                status="online", latency_ms=int((time.monotonic() - start) * 1000), version=version
            )
        except httpx.HTTPStatusError as exc:
            error = (
                "Jeton refusé"
                if exc.response.status_code == 401
                else f"HTTP {exc.response.status_code}"
            )
            return HealthStatus(
                status="offline", latency_ms=int((time.monotonic() - start) * 1000), error=error
            )
        except Exception as exc:
            return HealthStatus(
                status="offline",
                latency_ms=int((time.monotonic() - start) * 1000),
                error=type(exc).__name__ if isinstance(exc, httpx.TimeoutException) else str(exc),
            )

    async def states(self) -> list[dict[str, Any]]:
        data = await self.get("/states")
        return data if isinstance(data, list) else []

    async def state(self, entity_id: str) -> dict[str, Any] | None:
        try:
            data = await self.get(f"/states/{entity_id}")
        except httpx.HTTPStatusError as exc:
            if exc.response.status_code == 404:  # entité supprimée ou renommée dans HA
                return None
            raise
        return data if isinstance(data, dict) else None

    async def order(self, service: str, entity_id: str) -> None:
        """Lance une ambiance ou éteint une lampe ; tout autre service est refusé ici."""
        if service not in ORDERS:
            raise ValueError(f"Service Home Assistant non permis : {service}")
        resp = await self.client.post(f"/api/services/{service}", json={"entity_id": entity_id})
        resp.raise_for_status()

    async def forecast(self, entity_id: str, kind: str = "daily") -> list[dict[str, Any]]:
        """Prévisions par jour ou par heure (HA 2023.9+). Aucun état modifié."""
        resp = await self.client.post(
            "/api/services/weather/get_forecasts",
            params={"return_response": ""},
            json={"entity_id": entity_id, "type": kind},
        )
        resp.raise_for_status()
        body = resp.json()
        response = body.get("service_response", body) if isinstance(body, dict) else {}
        forecast = (
            (response.get(entity_id) or {}).get("forecast") if isinstance(response, dict) else None
        )
        return forecast if isinstance(forecast, list) else []


async def find_client(db: AsyncSession) -> HomeAssistantClient | None:
    """Client du premier service Home Assistant actif ; None si aucun."""
    from app.models.service import Service
    from app.services.encryption import decrypt_api_key

    row = (
        (
            await db.execute(
                select(Service)
                .where(Service.type == SERVICE_TYPE, Service.is_enabled.is_(True))
                .order_by(Service.id)
            )
        )
        .scalars()
        .first()
    )
    if row is None:
        return None
    return HomeAssistantClient(url=row.url, api_key=decrypt_api_key(row.api_key), timeout=8)


# ── Mise en forme (sans réseau : testée seule) ────────────────


def _number(value: Any) -> float | None:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return number if number == number else None  # NaN écarté


def _short(value: float | None) -> str:
    """21.46 → « 21,5 » ; 21.0 → « 21 » (virgule française)."""
    if value is None:
        return "—"
    text = f"{value:.1f}".rstrip("0").rstrip(".")
    return text.replace(".", ",")


def weather_view(
    state: dict[str, Any] | None,
    forecast: list[dict[str, Any]],
    hourly: list[dict[str, Any]] | None = None,
) -> dict[str, Any] | None:
    """Météo du moment, des prochaines heures et des 3 prochains jours."""
    if not state or str(state.get("state", "")).lower() in UNAVAILABLE:
        return None
    attrs = state.get("attributes") or {}
    label, icon = CONDITIONS.get(str(state.get("state")), (str(state.get("state")), "cloud"))
    days = []
    for item in forecast[:4]:
        when = str(item.get("datetime") or "")
        try:
            day = datetime.fromisoformat(when.replace("Z", "+00:00")).date().isoformat()
        except ValueError:
            continue
        cond = CONDITIONS.get(str(item.get("condition")), ("", "cloud"))
        days.append(
            {
                "date": day,
                "icon": cond[1],
                "label": cond[0],
                "high": _number(item.get("temperature")),
                "low": _number(item.get("templow")),
                "rain": _number(item.get("precipitation_probability")),
            }
        )
    hours = [
        {
            # Heure telle quelle (avec son décalage) : la tablette la met à l'heure locale
            "at": str(item["datetime"]),
            "icon": CONDITIONS.get(str(item.get("condition")), ("", "cloud"))[1],
            "temperature": _number(item.get("temperature")),
        }
        for item in (hourly or [])[:24]
        if item.get("datetime")
    ]
    return {
        "name": str(attrs.get("friendly_name") or ""),
        "condition": label,
        "icon": icon,
        "temperature": _number(attrs.get("temperature")),
        "unit": str(attrs.get("temperature_unit") or "°C"),
        "humidity": _number(attrs.get("humidity")),
        "wind": _number(attrs.get("wind_speed")),
        "wind_unit": str(attrs.get("wind_speed_unit") or "km/h"),
        "days": days,
        "hours": hours,
    }


# États binaires lisibles selon la sorte de capteur (device_class de HA)
_BINARY_WORDS: dict[str, tuple[str, str]] = {
    "door": ("Ouverte", "Fermée"),
    "garage_door": ("Ouverte", "Fermée"),
    "window": ("Ouverte", "Fermée"),
    "opening": ("Ouvert", "Fermé"),
    "motion": ("Mouvement", "Calme"),
    "occupancy": ("Occupé", "Libre"),
    "presence": ("Présent", "Absent"),
    "moisture": ("Fuite !", "Sec"),
    "smoke": ("Fumée !", "Rien"),
    "gas": ("Gaz !", "Rien"),
    "battery": ("Pile faible", "Pile OK"),
    "problem": ("Problème", "OK"),
    "connectivity": ("Connecté", "Déconnecté"),
    "plug": ("Branché", "Débranché"),
    "lock": ("Déverrouillé", "Verrouillé"),
}
# Classes dont l'état « on » mérite l'attention (couleur ambre sur la tablette)
_BINARY_ALERT = {
    "door",
    "garage_door",
    "window",
    "opening",
    "moisture",
    "smoke",
    "gas",
    "battery",
    "problem",
    "lock",
}

_DOMAIN_WORDS: dict[str, dict[str, tuple[str, str]]] = {
    # domaine → état → (texte, ton)
    "light": {"on": ("Allumée", "on"), "off": ("Éteinte", "off")},
    "switch": {"on": ("Allumé", "on"), "off": ("Éteint", "off")},
    "fan": {"on": ("En marche", "on"), "off": ("Arrêté", "off")},
    "lock": {
        "locked": ("Verrouillée", "off"),
        "unlocked": ("Déverrouillée", "alert"),
        "jammed": ("Bloquée", "alert"),
    },
    "cover": {
        "open": ("Ouvert", "on"),
        "closed": ("Fermé", "off"),
        "opening": ("S'ouvre", "on"),
        "closing": ("Se ferme", "on"),
    },
    "person": {"home": ("À la maison", "on"), "not_home": ("Absent", "off")},
    "device_tracker": {"home": ("À la maison", "on"), "not_home": ("Absent", "off")},
    "alarm_control_panel": {
        "disarmed": ("Désarmée", "off"),
        "armed_home": ("Armée (présence)", "on"),
        "armed_away": ("Armée (absence)", "on"),
        "armed_night": ("Armée (nuit)", "on"),
        "triggered": ("DÉCLENCHÉE", "alert"),
        "pending": ("En attente", "alert"),
        "arming": ("S'arme", "on"),
    },
    "media_player": {
        "playing": ("En lecture", "on"),
        "paused": ("En pause", "off"),
        "off": ("Éteint", "off"),
        "idle": ("Inactif", "off"),
        "standby": ("En veille", "off"),
    },
}


def entity_view(entity_id: str, state: dict[str, Any] | None) -> dict[str, Any]:
    """Une ligne du widget « Maison » : nom, valeur lisible, unité, ton.

    ton : « on » (actif, bleu), « off » (au repos, gris), « alert » (à
    regarder, ambre), « value » (une mesure : 21,5 °C).
    """
    if state is None:
        return {"name": entity_id, "value": "Introuvable", "unit": "", "tone": "alert"}
    attrs = state.get("attributes") or {}
    name = str(attrs.get("friendly_name") or entity_id)[:60]
    raw = str(state.get("state", ""))
    if raw.lower() in UNAVAILABLE:
        return {"name": name, "value": "Indisponible", "unit": "", "tone": "off"}
    domain = entity_id.split(".", 1)[0]

    if domain == "binary_sensor":
        on_word, off_word = _BINARY_WORDS.get(str(attrs.get("device_class") or ""), ("Oui", "Non"))
        on = raw == "on"
        alert = on and str(attrs.get("device_class") or "") in _BINARY_ALERT
        return {
            "name": name,
            "value": on_word if on else off_word,
            "unit": "",
            "tone": "alert" if alert else ("on" if on else "off"),
        }
    if domain == "climate":
        current = _number(attrs.get("current_temperature"))
        target = _number(attrs.get("temperature"))
        value = _short(current) + (f" → {_short(target)}" if target is not None else "")
        return {
            "name": name,
            "value": value,
            "unit": "°C",
            "tone": "off" if raw == "off" else "value",
        }
    words = _DOMAIN_WORDS.get(domain, {}).get(raw)
    if words:
        return {"name": name, "value": words[0], "unit": "", "tone": words[1]}

    number = _number(raw)
    if number is not None:
        return {
            "name": name,
            "value": _short(number),
            "unit": str(attrs.get("unit_of_measurement") or "")[:12],
            "tone": "value",
        }
    return {"name": name, "value": raw[:40], "unit": "", "tone": "value"}


def entity_choice(state: dict[str, Any]) -> dict[str, Any] | None:
    """Entrée de la liste de choix de la web app (administrateur)."""
    entity_id = str(state.get("entity_id") or "")
    if "." not in entity_id:
        return None
    attrs = state.get("attributes") or {}
    return {
        "entity_id": entity_id,
        "name": str(attrs.get("friendly_name") or entity_id),
        "domain": entity_id.split(".", 1)[0],
        "state": str(state.get("state", ""))[:40],
        "unit": str(attrs.get("unit_of_measurement") or ""),
    }


# ── Données de la tablette ────────────────────────────────────


async def screen_data(
    db: AsyncSession,
    weather_entity: str | None,
    home_entities: list[str],
    want_weather: bool,
    want_home: bool,
    decor: Decor | None = None,
) -> dict[str, Any]:
    """Météo, entités et décor d'une tablette. Panne de HA → None, le reste de l'écran vit.

    Les erreurs sont journalisées sans le jeton (httpx ne le met pas dans ses
    messages : seule l'adresse y figure).
    """
    out: dict[str, Any] = {"weather": None, "home": None, "home_error": None, "decor": None}
    want_decor = decor is not None and decor.kind != "classic"
    if want_decor:
        # Sans HA, l'écran garde son dessin : lampes « injoignables », rien d'inventé
        out["decor"] = decor_view(decor, {}, date.today())
    if (
        not (want_weather and weather_entity)
        and not (want_home and home_entities)
        and not (want_decor and decor.entities())
    ):
        return out
    client = await find_client(db)
    if client is None:
        out["home_error"] = "Home Assistant n'est pas configuré (Réglages → Services)"
        return out
    try:
        if want_weather and weather_entity:
            try:
                state, forecast = await asyncio.gather(
                    client.state(weather_entity), client.forecast(weather_entity)
                )
            except httpx.HTTPStatusError:
                # Prévisions refusées (HA ancien) : la météo du moment suffit
                state, forecast = await client.state(weather_entity), []
            hourly: list[dict[str, Any]] = []
            if want_decor:
                try:
                    hourly = await client.forecast(weather_entity, "hourly")
                except httpx.HTTPStatusError:
                    hourly = []  # toutes les météos ne donnent pas l'heure par heure
            out["weather"] = weather_view(state, forecast, hourly)
        if want_home and home_entities:
            states = await asyncio.gather(*(client.state(e) for e in home_entities))
            out["home"] = [entity_view(e, s) for e, s in zip(home_entities, states, strict=True)]
        if want_decor and decor.entities():
            wanted = decor.entities()
            found = await asyncio.gather(*(client.state(e) for e in wanted))
            out["decor"] = decor_view(decor, dict(zip(wanted, found, strict=True)), date.today())
    except Exception as exc:
        logger.warning("[HA] lecture impossible : %s", type(exc).__name__)
        out["home_error"] = "Home Assistant ne répond pas"
    finally:
        await client.close()
    return out
