"""« Ce soir » : ce que la tablette propose quand rien ne passe sur la TV.

Entre deux films, l'écran d'appoint n'affiche plus seulement l'heure : il
aide à choisir quoi regarder, et lance le titre sur la TV de SA pièce d'un
simple toucher. Six rangées :

  - **Reprendre** : films et épisodes commencés (vu partagé « Famille »,
    celui des TV), le plus récent d'abord ;
  - **Ma liste** : les titres de la liste « À voir » du profil Famille déjà
    sur le NAS ;
  - **Nouveaux films** : films arrivés ces 14 derniers jours, pas encore vus ;
  - **Nouveaux épisodes** : arrivés dans la même période, pas encore vus, une
    vignette par série (voir services/episode_arrivals.py) ;
  - **En famille** : films du genre « Famille » pas encore vus, un tirage
    différent chaque jour (sinon toujours les mêmes huit) ;
  - **Suggestions** : films et séries de la médiathèque jamais commencés,
    choisis d'après les genres déjà regardés et la note, renouvelés chaque
    jour. Une série n'y est que si sa saison 1 est complète : elle se lance
    alors à S01E01.

Un titre n'est proposé que dans une rangée, à une exception près : une série
de « Reprendre » ou de « Ma liste » figure aussi dans « Nouveaux épisodes »
quand un AUTRE épisode vient d'arriver. C'est justement l'information attendue.

Chaque vignette porte sa demande de lecture (`play`), au format de « Lire
sur la TV » (watch_summary.play_request). Une série de « Ma liste » jamais
commencée n'en a pas : sans Sonarr, on ne sait pas quel épisode est sur le
disque — elle se lance depuis la TV.

Le calcul est une fonction pure (`build`) : testable sans base ni *arr.
"""

from __future__ import annotations

from collections import Counter
from datetime import UTC, datetime, timedelta
from hashlib import sha256
from typing import Any

MAX_PER_ROW = 8
FRESH_DAYS = 14  # « Nouveaux films », « Nouveaux épisodes » : moins de deux semaines
# Genre de Radarr (TMDB, en anglais). « Animation » seul ne suffit pas : il
# compte aussi des films pour adultes.
FAMILY_GENRES = {"family", "familial", "famille"}
MAX_SUGGESTIONS = 12  # moitié films, moitié séries quand il y a de quoi
SERIES_LIKED = 3  # épisodes vus à partir desquels une série compte dans les goûts


def _web(value: Any) -> str:
    """Image affichable par le navigateur de la tablette (http/https), sinon ""."""
    text = str(value or "").strip()
    return text if text.startswith(("http://", "https://")) else ""


def _parse(value: Any) -> datetime | None:
    """Date ISO 8601 de Radarr (« 2026-10-20T18:03:11Z ») → datetime UTC."""
    try:
        moment = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except (TypeError, ValueError):
        return None
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def play_key(play: dict[str, Any]) -> tuple[str, str, int, int]:
    """Identité d'une demande de lecture (pour vérifier ce que la tablette envoie)."""
    return (
        str(play.get("media_type") or ""),
        str(play.get("id") or ""),
        int(play.get("season") or 0),
        int(play.get("episode") or 0),
    )


def _movie_play(tmdb: Any, title: str, resume: bool) -> dict[str, Any]:
    return {"media_type": "movie", "id": str(tmdb), "season": None, "episode": None,
            "title": title, "resume": resume}  # fmt: skip


def _episode_play(tvdb: Any, season: int, episode: int, title: str) -> dict[str, Any]:
    return {"media_type": "episode", "id": str(tvdb), "season": int(season),
            "episode": int(episode), "title": title, "resume": True}  # fmt: skip


def _resume_row(row: dict[str, Any]) -> dict[str, Any] | None:
    """Ligne « Reprendre » du vu partagé → vignette ; None si la TV ne la trouverait pas."""
    if not row.get("media_id"):
        return None  # plus dans Radarr / Sonarr : la TV ne la retrouverait pas
    title = str(row.get("title") or "")
    if row.get("media_type") == "movie":
        play = _movie_play(row["id"], title, True)
        subtitle = str(row.get("year") or "")
        kind = "movie"
    else:
        season, episode = row.get("season"), row.get("episode")
        if not isinstance(season, int) or not isinstance(episode, int):
            return None
        play = _episode_play(row["id"], season, episode, title)
        subtitle = f"S{season:02d}E{episode:02d}"
        kind = "episode"
    return {
        "kind": kind,
        "title": title,
        "subtitle": subtitle,
        "poster": _web(row.get("poster_url")),
        "fanart": _web(row.get("fanart_url")),
        "progress": row.get("progress"),
        "play": play,
    }


def _movie_tile(item: dict[str, Any]) -> dict[str, Any]:
    """Film de la médiathèque, jamais commencé → vignette qui le lance du début."""
    title = str(item.get("title") or "")
    return {
        "kind": "movie",
        "title": title,
        "subtitle": str(item.get("year") or ""),
        "poster": _web(item.get("poster_url")),
        "fanart": _web(item.get("fanart_url")),
        "progress": None,
        "play": _movie_play(item["tmdb_id"], title, False),
    }


def _draw(day: str, item: dict[str, Any]) -> float:
    """Tirage du jour entre 0 et 1 : le même toute la journée, un autre demain."""
    digest = sha256(f"{day}:{item['tmdb_id']}".encode()).digest()
    return int.from_bytes(digest[:4], "big") / 2**32


def _genres(item: dict[str, Any]) -> set[str]:
    return {str(g).lower() for g in item.get("genres") or []}


def _tastes(
    library: list[dict[str, Any]], movies: dict[str, Any], series: dict[str, Any]
) -> dict[str, float]:
    """Genres regardés par la famille → poids de 0 à 1 (1 : le plus regardé)."""
    counts: Counter[str] = Counter()
    for item in library:
        ext = str(item.get("tmdb_id") or "")
        if item.get("type") == "movie":
            liked = bool((movies.get(ext) or {}).get("watched"))
        else:
            liked = int((series.get(ext) or {}).get("watched_episodes") or 0) >= SERIES_LIKED
        if liked:
            counts.update(_genres(item))
    top = max(counts.values(), default=0)
    return {genre: n / top for genre, n in counts.items()} if top else {}


def _suggestions(
    library: list[dict[str, Any]],
    movies: dict[str, Any],
    series: dict[str, Any],
    seen: set[str],
    day: str,
) -> list[dict[str, Any]]:
    """Films et séries jamais commencés, en alternance, au goût de la famille."""
    tastes = _tastes(library, movies, series)

    def score(item: dict[str, Any]) -> float:
        genres = _genres(item)
        taste = sum(tastes.get(g, 0.0) for g in genres) / len(genres) if genres else 0.0
        rating = item.get("rating")
        note = float(rating) / 10 if isinstance(rating, int | float) else 0.5
        # Le tirage pèse autant que le goût : sinon toujours les mêmes titres
        return taste + 0.5 * note + _draw(day, item)

    films: list[dict[str, Any]] = []
    shows: list[dict[str, Any]] = []
    for item in library:
        ext, kind = str(item.get("tmdb_id") or ""), item.get("type")
        if not ext or not item.get("has_file") or f"{kind}:{ext}" in seen:
            continue
        if kind == "movie":
            state = movies.get(ext) or {}
            if not state.get("watched") and not state.get("position"):
                films.append(item)
        elif kind == "series" and item.get("first_season_complete") and ext not in series:
            shows.append(item)
    films.sort(key=score, reverse=True)
    shows.sort(key=score, reverse=True)

    # Moitié-moitié ; quand l'un des deux manque, l'autre prend la place
    half = MAX_SUGGESTIONS // 2
    n_shows = min(len(shows), max(half, MAX_SUGGESTIONS - len(films)))
    films, shows = films[: MAX_SUGGESTIONS - n_shows], shows[:n_shows]
    tiles = []
    for i in range(max(len(films), len(shows))):
        if i < len(films):
            tiles.append(_movie_tile(films[i]))
        if i < len(shows):
            tiles.append(_series_tile(shows[i]))
    return tiles


def _series_tile(item: dict[str, Any]) -> dict[str, Any]:
    """Série jamais commencée, saison 1 complète → vignette qui lance S01E01."""
    title = str(item.get("title") or "")
    play = {**_episode_play(item["tmdb_id"], 1, 1, title), "resume": False}
    return {
        "kind": "series",
        "title": title,
        "subtitle": "Série",
        "poster": _web(item.get("poster_url")),
        "fanart": _web(item.get("fanart_url")),
        "progress": None,
        "play": play,
    }


def _new_episodes(
    arrivals: list[dict[str, Any]],
    library: list[dict[str, Any]],
    seen_episodes: set[tuple[str, int, int]],
) -> list[dict[str, Any]]:
    """Épisodes arrivés, pas encore vus → une vignette par série, la plus récente d'abord."""
    # Numéro interne d'un Sonarr → série : deux Sonarr ont chacun leur n° 7
    shows = {
        (item.get("source_service"), str(item.get("external_id") or "")): item
        for item in library
        if item.get("type") == "series" and item.get("tmdb_id")
    }
    groups: dict[str, tuple[dict[str, Any], list[dict[str, Any]]]] = {}
    for arrival in arrivals:
        show = shows.get((arrival["service"], arrival["series_id"]))
        if show is None:
            continue  # plus dans la médiathèque : la TV ne la retrouverait pas
        tvdb = str(show["tmdb_id"])
        if (tvdb, arrival["season"], arrival["episode"]) not in seen_episodes:
            groups.setdefault(tvdb, (show, []))[1].append(arrival)

    tiles = []
    newest_first = sorted(
        groups.items(), key=lambda group: max(a["added"] for a in group[1][1]), reverse=True
    )
    for tvdb, (show, episodes) in newest_first[:MAX_PER_ROW]:
        # Le même épisode chez deux Sonarr (HD et 4K) ne compte qu'une fois
        numbers = sorted({(a["season"], a["episode"]) for a in episodes})
        season, episode = numbers[0]
        if len(numbers) == 1:
            subtitle = f"S{season:02d}E{episode:02d}"
        elif season == numbers[-1][0]:
            subtitle = f"S{season:02d} · {len(numbers)} ép."
        else:
            subtitle = f"{len(numbers)} ép."
        title = str(show.get("title") or "")
        tiles.append({
            "kind": "episode", "title": title, "subtitle": subtitle,
            "poster": _web(show.get("poster_url")), "fanart": _web(show.get("fanart_url")),
            "progress": None,
            # Le premier des épisodes arrivés : dans l'ordre de l'histoire
            "play": {**_episode_play(tvdb, season, episode, title), "resume": False},
        })  # fmt: skip
    return tiles


def build(
    summary: dict[str, Any],
    library: list[dict[str, Any]],
    watchlist: list[dict[str, Any]],
    now: datetime,
    arrivals: list[dict[str, Any]] | None = None,
    seen_episodes: set[tuple[str, int, int]] | None = None,
) -> dict[str, list[dict[str, Any]]]:
    """Vu partagé (`watch_summary.summarize`) + médiathèque + liste Famille → 6 rangées.

    `arrivals` (episode_arrivals.load) et `seen_episodes`
    (watch_summary.load_seen_episodes) servent à « Nouveaux épisodes ».
    """
    seen: set[str] = set()  # « movie:<tmdb> » / « series:<tvdb> » déjà proposés

    resume: list[dict[str, Any]] = []
    for row in summary.get("continue") or []:
        tile = _resume_row(row)
        if tile is None:
            continue
        ref = f"{'movie' if tile['kind'] == 'movie' else 'series'}:{row['id']}"
        if ref in seen:
            continue  # deux épisodes commencés de la même série : le plus récent
        seen.add(ref)
        resume.append(tile)
        if len(resume) >= MAX_PER_ROW:
            break

    movies = summary.get("movies") or {}
    series = summary.get("series") or {}
    mine: list[dict[str, Any]] = []
    for item in watchlist or []:
        if not item.get("has_file"):
            continue  # pas encore sur le NAS : rien à lancer ce soir
        ext = str(item.get("external_id") or "")
        ref = f"{item.get('media_type')}:{ext}"
        if ref in seen:
            continue
        title = str(item.get("title") or "")
        if item.get("media_type") == "movie":
            if (movies.get(ext) or {}).get("watched"):
                continue  # déjà vu : il n'a plus sa place dans « à voir » ce soir
            play: dict[str, Any] | None = _movie_play(ext, title, True)
            subtitle = str(item.get("year") or "")
            kind = "movie"
        else:
            last = (series.get(ext) or {}).get("last")
            # Série déjà commencée : l'épisode en cours ; sinon lancée depuis la TV
            play = (
                _episode_play(ext, last["season"], last["episode"], title)
                if last and not last.get("watched")
                and isinstance(last.get("season"), int) and isinstance(last.get("episode"), int)
                else None
            )  # fmt: skip
            subtitle = "Série"
            kind = "series"
        seen.add(ref)
        mine.append({
            "kind": kind, "title": title, "subtitle": subtitle,
            "poster": _web(item.get("poster_url")), "fanart": _web(item.get("fanart_url")),
            "progress": None, "play": play,
        })  # fmt: skip
        if len(mine) >= MAX_PER_ROW:
            break

    since = now - timedelta(days=FRESH_DAYS)
    candidates = []
    for item in library or []:
        if item.get("type") != "movie" or not item.get("has_file") or not item.get("tmdb_id"):
            continue
        added = _parse(item.get("added"))
        tmdb = str(item["tmdb_id"])
        state = movies.get(tmdb) or {}
        if added is None or added < since or state.get("watched") or state.get("position"):
            continue  # ancien, déjà vu ou commencé (il est alors dans « Reprendre »)
        if f"movie:{tmdb}" in seen:
            continue
        candidates.append((added, item))
    candidates.sort(key=lambda pair: pair[0], reverse=True)
    fresh = [_movie_tile(item) for _added, item in candidates[:MAX_PER_ROW]]
    seen.update(f"movie:{item['tmdb_id']}" for _added, item in candidates[:MAX_PER_ROW])

    episodes = _new_episodes(arrivals or [], library or [], seen_episodes or set())
    seen.update(f"series:{tile['play']['id']}" for tile in episodes)

    family = []
    for item in library or []:
        if item.get("type") != "movie" or not item.get("has_file") or not item.get("tmdb_id"):
            continue
        state = movies.get(str(item["tmdb_id"])) or {}
        if (
            _genres(item) & FAMILY_GENRES
            and f"movie:{item['tmdb_id']}" not in seen
            and not state.get("watched")
            and not state.get("position")
        ):
            family.append(item)
    day = now.date().isoformat()
    family.sort(key=lambda item: _draw(day, item))
    seen.update(f"movie:{item['tmdb_id']}" for item in family[:MAX_PER_ROW])
    return {
        "resume": resume,
        "watchlist": mine,
        "fresh": fresh,
        "episodes": episodes,
        "family": [_movie_tile(item) for item in family[:MAX_PER_ROW]],
        "suggestions": _suggestions(library or [], movies, series, seen, day),
    }


def offered(tonight: dict[str, list[dict[str, Any]]]) -> set[tuple[str, str, int, int]]:
    """Toutes les lectures proposées : la tablette ne peut lancer que celles-là."""
    return {play_key(tile["play"]) for row in tonight.values() for tile in row if tile.get("play")}
