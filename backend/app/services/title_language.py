"""Langue originale d'un film ou d'une série, vue par Radarr / Sonarr.

Le cast (Chromecast, Apple TV) choisit la piste audio d'office avec la même
règle que l'appli TV : VO + sous-titres français quand on a les deux. Pour
savoir quelle piste est la VO, il faut la langue originale du TITRE :

- Jellyfin ne la connaît pas. Son drapeau `IsOriginal` sur une piste audio
  n'existe pas en 10.10 et, dans les versions suivantes, ne recopie que la
  marque « original » posée dans le fichier, qu'aucune release MULTi ne pose.
- Radarr et Sonarr v4 la donnent (`originalLanguage: {id, name}`, « English »),
  c'est aussi ce que lit l'appli TV (fiche du titre).

Les pistes, elles, parlent en codes ISO (« eng », « fre », « kor ») : tout
est ramené au code à deux lettres (« en ») avant comparaison.
"""

from __future__ import annotations

from typing import Any

from sqlalchemy.ext.asyncio import AsyncSession

from app.utils.logger import get_logger

logger = get_logger(__name__)

# Nom anglais (Radarr / Sonarr) → code à deux lettres
_NAMES = {
    "english": "en", "french": "fr", "spanish": "es", "spanish (latino)": "es",
    "german": "de", "italian": "it", "japanese": "ja", "korean": "ko",
    "chinese": "zh", "mandarin": "zh", "cantonese": "zh", "portuguese": "pt",
    "portuguese (brazil)": "pt", "russian": "ru", "polish": "pl", "dutch": "nl",
    "flemish": "nl", "danish": "da", "swedish": "sv", "norwegian": "no",
    "finnish": "fi", "icelandic": "is", "czech": "cs", "slovak": "sk",
    "hungarian": "hu", "romanian": "ro", "greek": "el", "turkish": "tr",
    "arabic": "ar", "hebrew": "he", "hindi": "hi", "tamil": "ta", "telugu": "te",
    "thai": "th", "vietnamese": "vi", "indonesian": "id", "malay": "ms",
    "persian": "fa", "ukrainian": "uk", "bulgarian": "bg", "serbian": "sr",
    "croatian": "hr", "catalan": "ca", "tagalog": "tl", "latvian": "lv",
    "lithuanian": "lt", "estonian": "et", "bengali": "bn",
}  # fmt: skip

# Codes à trois lettres des pistes (bibliographiques et terminologiques) → deux lettres
_ISO3 = {
    "eng": "en", "fre": "fr", "fra": "fr", "spa": "es", "ger": "de", "deu": "de",
    "ita": "it", "jpn": "ja", "kor": "ko", "chi": "zh", "zho": "zh", "cmn": "zh",
    "yue": "zh", "por": "pt", "rus": "ru", "pol": "pl", "dut": "nl", "nld": "nl",
    "dan": "da", "swe": "sv", "nor": "no", "nob": "no", "nno": "no", "fin": "fi",
    "ice": "is", "isl": "is", "cze": "cs", "ces": "cs", "slo": "sk", "slk": "sk",
    "hun": "hu", "rum": "ro", "ron": "ro", "gre": "el", "ell": "el", "tur": "tr",
    "ara": "ar", "heb": "he", "hin": "hi", "tam": "ta", "tel": "te", "tha": "th",
    "vie": "vi", "ind": "id", "may": "ms", "msa": "ms", "per": "fa", "fas": "fa",
    "ukr": "uk", "bul": "bg", "srp": "sr", "hrv": "hr", "cat": "ca", "tgl": "tl",
    "lav": "lv", "lit": "lt", "est": "et", "ben": "bn",
}  # fmt: skip

# Valeurs qui ne disent rien de la langue réelle
_UNKNOWN = {"", "und", "mul", "zxx", "unknown", "any", "original"}


def normalize(value: Any) -> str:
    """« fre », « French », « fr-FR », « fr:forced » → « fr » ; « » si inconnu.

    Un code que les tables ne connaissent pas est rendu tel quel, en minuscules :
    deux pistes de la même langue rare restent comparables entre elles.
    """
    text = str(value or "").strip().casefold()
    if text in _NAMES:  # nom complet, parenthèse comprise (« portuguese (brazil) »)
        return _NAMES[text]
    text = text.split(":")[0].split("-")[0].split("_")[0].strip()
    if text in _UNKNOWN:
        return ""
    if text in _NAMES:
        return _NAMES[text]
    # « Portuguese (Portugal) », « Chinese (Simplified) » : le nom avant la parenthèse
    head = text.split("(")[0].strip()
    if head in _NAMES:
        return _NAMES[head]
    return _ISO3.get(text, text)


def from_arr(raw: dict[str, Any] | None) -> str:
    """Fiche Radarr / Sonarr → code de sa langue originale (« » si inconnue)."""
    lang = (raw or {}).get("originalLanguage")
    return normalize(lang.get("name") if isinstance(lang, dict) else "")


async def original_language(db: AsyncSession, media_type: str, external_id: Any) -> str:
    """Langue originale (« en ») d'un film (TMDB) ou d'une série (TVDB).

    `media_type` : « movie » ou « episode » / « series ». Rend « » quand on ne
    sait pas (service absent ou en panne, Sonarr v3 qui ne la donne pas) : la
    règle des pistes retombe alors sur l'ancien comportement. Ne lève jamais :
    une langue inconnue ne doit pas empêcher le cast.
    """
    from app.services.kodi.arr_clients import _get_radarr_client, _get_sonarr_client

    try:
        ident = int(external_id)
    except (TypeError, ValueError):
        return ""
    movie = media_type == "movie"
    client = await (_get_radarr_client(db) if movie else _get_sonarr_client(db))
    if client is None:
        return ""
    try:
        # Radarr : GET /movie?tmdbId= ; Sonarr : GET /series?tvdbId= (listes, 0 ou 1 titre)
        path, param = ("/movie", "tmdbId") if movie else ("/series", "tvdbId")
        found = await client.get(path, params={param: ident})
        first = found[0] if isinstance(found, list) and found else None
        return from_arr(first if isinstance(first, dict) else None)
    except Exception as exc:
        logger.info("Langue originale de %s %s illisible : %s", media_type, ident, exc)
        return ""
    finally:
        await client.close()
