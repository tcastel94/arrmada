"""Journal de lecture envoyé par l'appli Android (lecteur natif, appli 2.14.0+).

Pourquoi : quand le son ou l'image lâche sur une TV, il ne restait aucune
trace. Impossible de savoir quel décodeur était en cause, ce que l'ampli
acceptait ou ce que l'appli avait tenté, sauf à brancher un câble sur la TV
(`adb logcat`). L'appli tient maintenant un journal de chaque lecture (pistes
du fichier, décodeurs ouverts, sortie son, erreurs, reprises) et l'envoie
ici : à chaque erreur, à chaque reprise réussie, et à la fin du titre.

C'est l'équivalent d'un `journalctl -u lecteur` pour chaque TV.

Rangement, comme les journaux de plantage de Kodi (kodi_crash) :
`data/player-logs/<date>-<appareil>.log`, un fichier par jour et par
appareil, monté sur l'hôte (`/mnt/user/appdata/arrmada/data/player-logs/`
sur l'Unraid). Les KEEP_FILES plus récents sont gardés.

Chaque rapport laisse aussi une ligne dans le journal du serveur
(`docker logs … | grep player-log`). Les erreurs, les reprises et les fins de
lecture avec accroc vont en plus dans le Journal d'activité de la web app
(catégorie « Lectures ») : une lecture sans histoire n'y ajoute rien.

Ce que la TV envoie est traité comme une donnée brute : champs bornés, une
ligne par ligne, nom de fichier fabriqué ici (jamais à partir du contenu).
"""

from __future__ import annotations

import asyncio
import re
import unicodedata
from datetime import datetime
from pathlib import Path
from typing import Any

from app.utils.logger import get_logger

logger = get_logger(__name__)

LOG_DIR = Path("data") / "player-logs"
KEEP_FILES = 30  # fichiers gardés (un par jour et par appareil)
MAX_FILE_BYTES = 5_000_000  # au-delà, le fichier du jour n'est plus rallongé
MAX_LINES = 250  # lignes par rapport (l'appli en envoie 200 au plus)
MAX_LINE_CHARS = 500
_NAME_RE = re.compile(r"^\d{8}-[a-z0-9-]{1,40}\.log$")

# Sortes de rapport → (titre dans le fichier, action et état du Journal d'activité)
EVENTS: dict[str, tuple[str, str, str]] = {
    "error": ("ERREUR", "player_error", "info"),
    "recovered": ("REPRISE", "player_recovered", "ok"),
    "gave_up": ("ABANDON", "player_gave_up", "ko"),
    "summary": ("FIN", "player_summary", "info"),
}


def _slug(text: str) -> str:
    """« Shield Salon » → « shield-salon » (nom de fichier sûr)."""
    ascii_text = unicodedata.normalize("NFKD", text or "").encode("ascii", "ignore").decode()
    slug = re.sub(r"[^a-z0-9]+", "-", ascii_text.lower()).strip("-")
    return slug[:40] or "tv"


def _clean(value: Any, limit: int = 200) -> str:
    """Champ texte : une seule ligne, sans caractère de contrôle, longueur bornée."""
    text = re.sub(r"[\x00-\x1f\x7f]+", " ", str(value if value is not None else ""))
    return text.strip()[:limit]


def _number(value: Any, maximum: int) -> int:
    """Entier positif borné (0 si ce n'en est pas un)."""
    try:
        return max(0, min(int(value), maximum))
    except (TypeError, ValueError):
        return 0


def clean(data: Any) -> dict:
    """Rapport envoyé par la TV → champs connus, bornés. Rien d'autre n'est gardé."""
    data = data if isinstance(data, dict) else {}
    event = _clean(data.get("event"), 20)
    lines = data.get("lines")
    lines = lines if isinstance(lines, list) else []
    return {
        "event": event if event in EVENTS else "summary",
        "play": re.sub(r"[^A-Za-z0-9]", "", str(data.get("play") or ""))[:12],
        "title": _clean(data.get("title"), 200),
        "kind": _clean(data.get("kind"), 12),
        "detail": _clean(data.get("detail"), 300),
        "position": _number(data.get("position"), 100 * 3600),
        "incidents": _number(data.get("incidents"), 10_000),
        "app": _clean(data.get("app"), 40),
        "model": _clean(data.get("model"), 120),
        # La fin compte : c'est là qu'est la panne
        "lines": [_clean(line, MAX_LINE_CHARS) for line in lines[-MAX_LINES:]],
    }


def clock(seconds: int) -> str:
    """Position dans le titre : « 12:05 », ou « 1:02:05 » au-delà d'une heure."""
    hours, rest = divmod(max(0, seconds), 3600)
    minutes, secs = divmod(rest, 60)
    return f"{hours}:{minutes:02d}:{secs:02d}" if hours else f"{minutes:02d}:{secs:02d}"


def headline(report: dict) -> str:
    """Une ligne qui résume le rapport (fichier et journal du serveur)."""
    label = EVENTS[report["event"]][0]
    play = report["play"] or "?"
    parts = [
        f"[{play}] {label}",
        report["title"] or "(titre inconnu)",
        report["detail"],
        f"à {clock(report['position'])}",
    ]
    context = ", ".join(
        text
        for text in (
            f"appli {report['app']}" if report["app"] else "",
            report["model"],
            f"{report['incidents']} accroc(s)" if report["incidents"] else "",
        )
        if text
    )
    return " — ".join(p for p in parts if p) + (f" ({context})" if context else "")


def noteworthy(report: dict) -> bool:
    """Le rapport mérite-t-il le Journal d'activité ? (pas une fin de lecture sans accroc)"""
    return report["event"] != "summary" or report["incidents"] > 0


def save(device_name: str, report: dict, now: datetime | None = None) -> dict:
    """Ajoute le rapport au fichier du jour de l'appareil, rend {name, size}.

    `now` : heure locale du serveur (celle du conteneur, fuseau TZ), avec son
    décalage : c'est l'heure qu'on a en tête quand on cherche « hier vers
    21 h 40 ».
    """
    now = now or datetime.now().astimezone()
    name = f"{now:%Y%m%d}-{_slug(device_name)}.log"
    LOG_DIR.mkdir(parents=True, exist_ok=True)
    path = LOG_DIR / name
    new_file = not path.exists()
    if not new_file and path.stat().st_size >= MAX_FILE_BYTES:
        return {"name": name, "size": path.stat().st_size, "full": True}
    block = [f"{now:%Y-%m-%d %H:%M:%S %z} {headline(report)}"]
    block += [f"    {line}" for line in report["lines"]]
    with path.open("a", encoding="utf-8") as handle:
        if new_file:
            handle.write(
                f"# Journal de lecture de « {_clean(device_name, 80) or '?'} » (appli Android)\n"
            )
        handle.write("\n".join(block) + "\n")
    if new_file:
        for old in list_logs()[KEEP_FILES:]:
            (LOG_DIR / old["name"]).unlink(missing_ok=True)
    return {"name": name, "size": path.stat().st_size, "full": False}


def list_logs() -> list[dict]:
    """Fichiers présents, du plus récent au plus ancien."""
    if not LOG_DIR.is_dir():
        return []
    files = [f for f in LOG_DIR.iterdir() if f.is_file() and _NAME_RE.match(f.name)]
    # Par date (début du nom), puis par dernière écriture
    files.sort(key=lambda f: (f.name[:8], f.stat().st_mtime), reverse=True)
    return [{"name": f.name, "size": f.stat().st_size} for f in files]


async def record(device_name: str, report: dict) -> dict:
    """Range un rapport (déjà passé par `clean`) : fichier, journal du serveur, Journal d'activité."""
    from app.services.activity_log import log_event

    saved = await asyncio.to_thread(save, device_name, report)
    logger.info("player-log %s : %s", device_name, headline(report))
    if noteworthy(report):
        _label, action, status = EVENTS[report["event"]]
        await log_event(
            category="playback",
            action=action,
            status=status,
            source="android",
            media_type=report["kind"] or None,
            title=report["title"] or None,
            detail=f"{report['detail']} (à {clock(report['position'])})".strip(),
            device=device_name,
            meta={
                "play": report["play"],
                "incidents": report["incidents"],
                "app": report["app"],
                "model": report["model"],
                "file": saved["name"],
                # Les dernières lignes suffisent ici : le déroulé complet est dans le fichier
                "lines": report["lines"][-40:],
            },
        )
    return saved
