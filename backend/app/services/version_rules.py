"""Versions automatiques : « genre → version », appliquées dès l'ajout d'un titre.

Besoin : « quand je lance le téléchargement d'un film d'animation pour les
enfants, cherche directement une release MULTi avec la VFF et la VO », sans
devoir ouvrir la fiche ensuite pour changer la version à la main.

Analogie système : c'est une règle de « placement » appliquée à la création,
comme un ``umask`` ou une règle udev. Le titre naît directement avec la bonne
politique (profil qualité). Inutile de le corriger après coup : la toute
première recherche de Radarr/Sonarr utilise déjà le bon profil, donc pas de
double téléchargement (une VO, puis la VF qui la remplace).

Deux points d'application
-------------------------
1. **Avant l'ajout**, pour tout ce qu'ArrMada ajoute lui-même (demandes de la
   web app, sagas, appli TV, Kodi) : ``apply_to_add`` change le
   ``qualityProfileId`` du titre avant l'envoi à Radarr/Sonarr.
2. **Filet de sécurité** : webhook « MovieAdded » / « SeriesAdd », pour les
   titres ajoutés hors d'ArrMada (directement dans Radarr, Jellyseerr, saga
   suivie que Radarr complète seul…). Le titre est basculé sur le bon profil
   et une recherche est relancée. Ici, Radarr a pu lancer sa première
   recherche avec l'ancien profil : un premier téléchargement « pas idéal »
   reste possible, puis il est remplacé par la bonne version.

Un choix explicite gagne toujours : si l'utilisateur a choisi un profil
précis (Kodi, demande avec profil), aucune règle ne passe par-dessus, et le
webhook ne revient pas dessus (registre « déjà décidé » en mémoire).

Stockage : un petit fichier JSON dans ``DATA_DIR`` (``version_rules.json``),
lisible et sauvegardable comme un fichier de conf. Sans fichier, la règle par
défaut s'applique : Animation / Famille / Enfants (hors Anime) → VF
obligatoire, MULTi (VFF + VO) en priorité.
"""

from __future__ import annotations

import asyncio
import json
import os
import time
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any

from app.config import settings
from app.services import media_version as mv
from app.services.trash_guides import TrashGuidesCache, get_trash_cache
from app.utils.logger import get_logger

logger = get_logger(__name__)

RULES_FILENAME = "version_rules.json"
MAX_RULES = 20

# Registre « ArrMada a déjà décidé du profil de ce titre » : le webhook d'ajout
# arrive juste après notre propre ajout et ne doit pas repasser derrière.
# Clé « movie:tmdb:123 » / « series:tvdb:456 » → instant de l'ajout.
_RECENT_TTL = 15 * 60
_recent: dict[str, float] = {}
# Tâches de fond lancées par le webhook (référence gardée : sinon le ramasse-
# miettes de Python peut les détruire en cours de route).
_jobs: set[asyncio.Task[Any]] = set()


@dataclass
class Rule:
    """Une règle : « si le titre a l'un de ces genres → cette version »."""

    id: str
    name: str
    language: str
    dub: str = "any"
    #: None = garder la qualité habituelle (1080p reste 1080p, 4K reste 4K)
    quality: str | None = None
    enabled: bool = True
    media_types: list[str] = field(default_factory=lambda: ["movie", "series"])
    genres: list[str] = field(default_factory=list)
    exclude_genres: list[str] = field(default_factory=list)

    def matches(self, media_type: str, genres: list[str]) -> bool:
        if not self.enabled or media_type not in self.media_types:
            return False
        have = {g.strip().lower() for g in genres if isinstance(g, str)}
        wanted = {g.strip().lower() for g in self.genres}
        excluded = {g.strip().lower() for g in self.exclude_genres}
        return bool(have & wanted) and not (have & excluded)


@dataclass
class RulesConfig:
    #: interrupteur général
    enabled: bool = True
    #: appliquer aussi aux titres ajoutés hors d'ArrMada (webhook)
    external: bool = True
    rules: list[Rule] = field(default_factory=list)

    def as_dict(self) -> dict[str, Any]:
        return asdict(self)

    def match(self, media_type: str, genres: list[str]) -> Rule | None:
        """Première règle qui correspond (l'ordre de la liste fait foi)."""
        if not self.enabled:
            return None
        return next((r for r in self.rules if r.matches(media_type, genres)), None)


def default_config() -> RulesConfig:
    """Règle livrée d'office : les films et séries pour enfants en VF, MULTi d'abord.

    Pourquoi « VF (VFF) » et pas « MULTi » ? Dans les profils TRaSH :
      - « MULTi.VF » refuse toute release SANS français (-10000) et donne +500
        à une release qui a le français ET la VO → MULTi d'abord, VF seule en
        secours, jamais de VO seule (un enfant ne lit pas les sous-titres) ;
      - « MULTi.VO » fait l'inverse : la VO est obligatoire, le français
        facultatif → il accepterait une VOSTFR. Mauvais choix pour des enfants.
    Le bonus VFF (+200, VFQ -200) départage ensuite les doublages.

    « Anime » est exclu : un anime pour ados/adultes se regarde souvent en
    VOSTFR, et Sonarr lui met aussi le genre « Animation ».
    """
    return RulesConfig(
        rules=[
            Rule(
                id="enfants",
                name="Animation & famille",
                language="vf",
                dub="france",
                quality=None,
                genres=["Animation", "Family", "Children", "Kids"],
                exclude_genres=["Anime"],
            )
        ]
    )


# ── Fichier de règles ────────────────────────────────────────────────────────


def rules_path() -> Path:
    return Path(settings.DATA_DIR) / RULES_FILENAME


def _rule_from(raw: dict[str, Any]) -> Rule:
    """Règle relue du fichier, vérifiée (une valeur inconnue lève VersionError)."""
    rule = Rule(
        id=str(raw.get("id") or "").strip()[:40],
        name=str(raw.get("name") or "").strip()[:60],
        language=str(raw.get("language") or ""),
        dub=str(raw.get("dub") or "any"),
        quality=raw.get("quality") or None,
        enabled=bool(raw.get("enabled", True)),
        media_types=[t for t in raw.get("media_types") or [] if t in ("movie", "series")],
        genres=[str(g).strip() for g in raw.get("genres") or [] if str(g).strip()],
        exclude_genres=[str(g).strip() for g in raw.get("exclude_genres") or [] if str(g).strip()],
    )
    # Même contrôle que pour un choix manuel (langue, doublage, qualité)
    mv.Version(rule.language, rule.quality or "1080p", rule.dub)
    if not rule.id or not rule.name:
        raise mv.VersionError("Chaque règle a besoin d'un identifiant et d'un nom.")
    if not rule.media_types:
        raise mv.VersionError(f"Règle « {rule.name} » : choisis films et/ou séries.")
    if not rule.genres:
        raise mv.VersionError(f"Règle « {rule.name} » : indique au moins un genre.")
    if rule.language != "vf":
        rule.dub = "any"  # le doublage n'a de sens que pour la VF
    return rule


def parse_config(raw: dict[str, Any]) -> RulesConfig:
    rules = [_rule_from(r) for r in raw.get("rules") or []]
    if len(rules) > MAX_RULES:
        raise mv.VersionError(f"{MAX_RULES} règles au maximum.")
    ids = [r.id for r in rules]
    if len(ids) != len(set(ids)):
        raise mv.VersionError("Deux règles ont le même identifiant.")
    return RulesConfig(
        enabled=bool(raw.get("enabled", True)),
        external=bool(raw.get("external", True)),
        rules=rules,
    )


def load_config() -> RulesConfig:
    """Règles en vigueur ; fichier absent → règle par défaut ; fichier abîmé → aucune règle.

    Fichier illisible : on n'applique RIEN plutôt que des règles devinées
    (principe de moindre surprise), et on le dit dans les logs.
    """
    path = rules_path()
    if not path.exists():
        return default_config()
    try:
        return parse_config(json.loads(path.read_text(encoding="utf-8")))
    except (OSError, ValueError, mv.VersionError) as exc:
        logger.error("Règles de version illisibles (%s) : %s — aucune règle appliquée", path, exc)
        return RulesConfig(enabled=False, rules=[])


def save_config(config: RulesConfig) -> None:
    """Écriture atomique (fichier temporaire puis renommage), comme un ``mv`` sur le même FS."""
    path = rules_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".json.tmp")
    tmp.write_text(json.dumps(config.as_dict(), ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, path)


# ── Registre « déjà décidé » ─────────────────────────────────────────────────


def _key(media_type: str, item: dict[str, Any]) -> str | None:
    if media_type == "movie" and item.get("tmdbId"):
        return f"movie:tmdb:{item['tmdbId']}"
    if media_type == "series" and item.get("tvdbId"):
        return f"series:tvdb:{item['tvdbId']}"
    return None


def remember(media_type: str, item: dict[str, Any]) -> None:
    now = time.monotonic()
    for k in [k for k, t in _recent.items() if now - t > _RECENT_TTL]:
        _recent.pop(k, None)
    key = _key(media_type, item)
    if key:
        _recent[key] = now


def forget(media_type: str, item: dict[str, Any]) -> None:
    key = _key(media_type, item)
    if key:
        _recent.pop(key, None)


def decided_recently(media_type: str, item: dict[str, Any]) -> bool:
    key = _key(media_type, item)
    stamp = _recent.get(key) if key else None
    return stamp is not None and time.monotonic() - stamp <= _RECENT_TTL


# ── Application ──────────────────────────────────────────────────────────────


async def fresh_trash_cache() -> TrashGuidesCache:
    """Données TRaSH, resynchronisées si périmées ; une panne GitHub ne bloque pas."""
    cache = get_trash_cache()
    if cache.is_stale:
        try:
            await cache.sync()
        except Exception as exc:  # noqa: BLE001
            logger.warning("Synchronisation TRaSH impossible : %s", exc)
    return cache


async def resolve_profile(
    client: Any,
    cache: TrashGuidesCache,
    media_type: str,
    rule: Rule,
    base_profile_id: int | None,
    profiles: list[dict[str, Any]] | None = None,
) -> tuple[dict[str, Any], mv.Version, list[str]] | None:
    """Profil *arr d'une règle (créé si besoin) → (profil, version, avertissements).

    ``base_profile_id`` : le profil que le titre aurait eu sans règle. On lui
    reprend la qualité (si la règle n'en impose pas) et les réglages d'écran /
    de son (Dolby Vision, HDR10+, formats audio), comme pour un choix manuel.
    """
    service = mv.service_of(media_type)
    if profiles is None:
        profiles = await client.get("/qualityprofile")
    base = next((p for p in profiles if p.get("id") == base_profile_id), None)
    known = mv.detect_version(cache, service, base.get("name") if base else None)
    quality = rule.quality or (known.quality if known else mv.guess_quality(base))
    version = mv.Version(rule.language, quality, rule.dub).normalized()
    plan = mv.build_version_plan(cache, service, version, mv.infer_groups(cache, service, base))
    if plan is None:
        logger.warning(
            "Règle « %s » : version %s absente des données TRaSH", rule.name, version.as_dict()
        )
        return None
    profile, _created = await mv.ensure_profile(client, service, plan, profiles)
    return profile, version, list(plan.warnings)


async def apply_to_add(
    client: Any,
    media_type: str,
    payload: dict[str, Any],
    item: dict[str, Any],
    *,
    explicit: bool = False,
) -> dict[str, Any] | None:
    """À appeler juste AVANT d'envoyer ``payload`` à Radarr/Sonarr (POST /movie, /series).

    ``item`` : la fiche du lookup Radarr/Sonarr (porte les genres).
    ``explicit`` : l'utilisateur a choisi un profil précis → on n'y touche pas.
    Modifie ``payload["qualityProfileId"]`` si une règle correspond, et rend
    ``{"rule", "version", "profile"}`` (ou None). Ne lève JAMAIS : une règle
    qui échoue ne doit pas empêcher un téléchargement.
    """
    genres = item.get("genres")
    # Fiche sans genres (rare) : on laisse le webhook décider avec la fiche complète
    if genres is not None or explicit:
        remember(media_type, item)
    if explicit or not genres:
        return None
    try:
        config = load_config()
        rule = config.match(media_type, list(genres))
        if rule is None:
            return None
        cache = await fresh_trash_cache()
        resolved = await resolve_profile(
            client, cache, media_type, rule, payload.get("qualityProfileId")
        )
        if resolved is None:
            return None
        profile, version, _warnings = resolved
        payload["qualityProfileId"] = profile["id"]
    except Exception as exc:  # noqa: BLE001 — jamais bloquant
        logger.warning("Règle de version non appliquée à « %s » : %s", item.get("title"), exc)
        forget(media_type, item)  # le webhook retentera avec la fiche complète
        return None

    logger.info(
        "Règle « %s » : « %s » ajouté avec le profil « %s »",
        rule.name,
        item.get("title"),
        profile["name"],
    )
    await _log(media_type, None, item.get("title"), version, f"À l'ajout · règle « {rule.name} »")
    return {"rule": rule.name, "version": version.as_dict(), "profile": profile["name"]}


#: Message renvoyé à l'interface quand le choix fait à l'ajout n'a pas pu s'appliquer
CHOICE_FALLBACK = "Version choisie non appliquée : ajouté avec le profil habituel."


async def apply_choice(
    client: Any,
    media_type: str,
    payload: dict[str, Any],
    item: dict[str, Any],
    choice: dict[str, Any],
) -> dict[str, Any]:
    """Version choisie À LA MAIN au moment de l'ajout (prime sur les règles).

    À appeler juste avant le POST /movie ou /series, à la place de
    ``apply_to_add``. ``choice`` = ``{"language", "dub", "quality"}`` ;
    ``quality`` None = la qualité habituelle du titre.

    Ne lève jamais : si la version ne peut pas s'appliquer (données TRaSH
    absentes, Radarr qui répond mal), le titre part avec le profil habituel
    et ``warning`` le dit à l'interface. Rend ``{"applied", "version",
    "profile", "rule", "warning"}``.
    """
    # Le webhook d'ajout ne doit pas repasser derrière ce choix
    remember(media_type, item)
    chosen = Rule(
        id="choix",
        name="choix à l'ajout",
        language=str(choice.get("language") or ""),
        dub=str(choice.get("dub") or "any"),
        quality=choice.get("quality") or None,
        genres=["*"],
    )
    try:
        mv.Version(chosen.language, chosen.quality or "1080p", chosen.dub)  # contrôle
        cache = await fresh_trash_cache()
        resolved = await resolve_profile(
            client, cache, media_type, chosen, payload.get("qualityProfileId")
        )
    except Exception as exc:  # noqa: BLE001 — jamais bloquant
        logger.warning("Version choisie non appliquée à « %s » : %s", item.get("title"), exc)
        return {
            "applied": False,
            "rule": None,
            "version": None,
            "profile": None,
            "warning": CHOICE_FALLBACK,
        }
    if resolved is None:
        return {
            "applied": False,
            "rule": None,
            "version": None,
            "profile": None,
            "warning": "Cette version n'est pas dans les données TRaSH : "
            "ajouté avec le profil habituel.",
        }
    profile, version, _warnings = resolved
    payload["qualityProfileId"] = profile["id"]
    logger.info("« %s » ajouté avec la version choisie « %s »", item.get("title"), profile["name"])
    await _log(media_type, None, item.get("title"), version, "À l'ajout · choisie à la main")
    return {
        "applied": True,
        "rule": None,
        "version": version.as_dict(),
        "profile": profile["name"],
        "warning": None,
    }


async def on_added(media_type: str, media_id: int, client: Any | None = None) -> str | None:
    """Filet de sécurité : titre ajouté hors d'ArrMada (webhook *arr).

    Rend ce qui a été fait (« switched », « already », « skipped »…), pour les
    tests et les logs. ``client`` : injecté par les tests ; sinon construit
    depuis le service Radarr/Sonarr actif.
    """
    config = load_config()
    if not config.enabled or not config.external:
        return "disabled"
    own_client = client is None
    if client is None:
        client = await _service_client(media_type)
        if client is None:
            return "no-service"
    try:
        kind = "movie" if media_type == "movie" else "series"
        media = await client.get(f"/{kind}/{media_id}")
        if decided_recently(media_type, media):
            return "skipped"
        rule = config.match(media_type, list(media.get("genres") or []))
        if rule is None:
            return "no-rule"
        cache = await fresh_trash_cache()
        resolved = await resolve_profile(
            client, cache, media_type, rule, media.get("qualityProfileId")
        )
        if resolved is None:
            return "unavailable"
        profile, version, _warnings = resolved
        remember(media_type, media)
        if media.get("qualityProfileId") == profile["id"]:
            return "already"
        media["qualityProfileId"] = profile["id"]
        await client.put(f"/{kind}/{media_id}", media)
        if media.get("monitored"):
            if media_type == "movie":
                await client.post("/command", {"name": "MoviesSearch", "movieIds": [media_id]})
            else:
                await client.post("/command", {"name": "SeriesSearch", "seriesId": media_id})
        logger.info(
            "Règle « %s » : « %s » (ajouté hors ArrMada) basculé sur « %s »",
            rule.name,
            media.get("title"),
            profile["name"],
        )
        await _log(
            media_type,
            media_id,
            media.get("title"),
            version,
            f"Après l'ajout · règle « {rule.name} »",
        )
        return "switched"
    finally:
        if own_client:
            await client.close()


def schedule_on_added(media_type: str, media_id: int) -> None:
    """Lance ``on_added`` en tâche de fond : le webhook répond tout de suite à Radarr."""

    async def _run() -> None:
        try:
            await on_added(media_type, media_id)
        except Exception as exc:  # noqa: BLE001
            logger.warning(
                "Règle de version après ajout impossible (%s %s) : %s", media_type, media_id, exc
            )

    task = asyncio.get_running_loop().create_task(_run())
    _jobs.add(task)
    task.add_done_callback(_jobs.discard)


# ── Utilitaires ──────────────────────────────────────────────────────────────


async def _service_client(media_type: str) -> Any | None:
    """Client /api/v3 du Radarr (film) ou Sonarr (série) actif ; None s'il n'y en a pas."""
    from sqlalchemy import select

    from app.database import async_session_factory
    from app.models.service import Service
    from app.services.arr_client import ArrBaseClient
    from app.services.encryption import decrypt_api_key

    target = mv.service_of(media_type)
    async with async_session_factory() as session:
        result = await session.execute(
            select(Service).where(Service.is_enabled == True, Service.type == target)  # noqa: E712
        )
        service = result.scalars().first()
    if service is None:
        return None
    client = ArrBaseClient(url=service.url, api_key=decrypt_api_key(service.api_key), timeout=60)
    client.API_PREFIX = "/api/v3"
    return client


async def _log(
    media_type: str,
    media_id: int | None,
    title: str | None,
    version: mv.Version,
    detail: str,
) -> None:
    from app.services.activity_log import log_event

    await log_event(
        category="library",
        action="version",
        media_type=media_type,
        media_id=media_id,
        title=title,
        subtitle=mv.version_label(version.as_dict()),
        detail=detail,
    )
