package fr.arrmada.app.ui.home

import fr.arrmada.app.data.CalendarEntry
import fr.arrmada.app.data.CardTagLogic
import fr.arrmada.app.data.FileInfo
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.data.HomeTilesLogic
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.MediaMenuLogic
import fr.arrmada.app.data.RatingLogic
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.Saga
import fr.arrmada.app.data.SagaRules
import fr.arrmada.app.data.TmdbItem
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.WatchlistItem
import fr.arrmada.app.data.WatchlistLogic
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.detail.techBadges
import java.time.LocalDateTime

/*
 * Données de l'accueil, communes à tous les thèmes.
 *
 * Un thème (Cinéma, Rail, Mosaïque, Classique) n'est qu'un gabarit
 * d'affichage : il reçoit d'ici les mêmes rangées, les mêmes cartes et le
 * même « héros », et choisit seulement où et comment les dessiner. C'est la
 * séparation données / gabarit d'un moteur de templates : on change le
 * gabarit sans toucher à ce qui le remplit, donc aucun thème ne peut
 * montrer autre chose que les autres.
 */

/** Ce que le héros (grande zone de l'écran) montre de l'élément au focus. */
data class Hero(
    val backdrop: String?,
    val logo: String?,
    val title: String,
    val meta: String, // « 2021  ·  Science-fiction  ·  2 h 35  ·  IMDb 8,0 »
    val overview: String?,
    val note: String? = null, // ligne d'état : « S04E03 · La traque », « Pas encore sur le NAS »…
    val kicker: String? = null, // d'où vient le titre : le nom de sa rangée (« Reprendre »)
    val badges: List<String> = emptyList(), // « 4K », « Dolby Vision », « Atmos »
    val progress: Float? = null, // 0 à 1 : titre commencé, téléchargement en cours
    val remaining: String? = null, // « Reste 1 h 12 · fini vers 22:01 », « prêt vers 21:02 »
)

/**
 * Une carte d'une rangée, quel que soit ce qu'elle représente (film à
 * reprendre, saga, titre de « Ma liste »…). Les gabarits ne connaissent que
 * cette forme : ajouter une rangée ne demande de toucher à aucun thème.
 */
class HomeCard(
    val key: String, // unique dans sa rangée
    val title: String,
    val subtitle: String?, // sous le titre : « Reste 1 h 52 », « S04E03 · La traque », « 2021 · 2 h 35 »
    val poster: String?, // affiche 2:3
    val landscape: String?, // image large 16:9 ; null : il n'y en a pas, l'affiche est recadrée
    val progress: Float?,
    val tag: String?, // étiquette sur l'image : « Hier », « 3 vus sur 8 »
    val hero: Hero,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)?, // appui long : menu du titre
    val onFocus: () -> Unit = {}, // en plus du héros (préchargement de la fiche…)
)

/** Une rangée affichée. [cards] est vide pour « En ce moment » : ce sont les deux tuiles. */
class HomeRow(val row: HomeLayoutLogic.Row, val cards: List<HomeCard>)

/**
 * Rangées à afficher, dans l'ordre choisi dans Réglages : les rangées sans
 * carte sautent, « En ce moment » reste toujours (ses tuiles disent « Rien
 * en cours » plutôt que de disparaître).
 *
 * [hours] : présentation des nouveaux thèmes (durées « 2 h 35 », « Reste
 * 1 h 52 » sous un film commencé). false : les textes de l'accueil
 * d'origine, que le thème Classique garde tels quels.
 */
fun homeRows(state: HomeState, absolute: (String?) -> String?, actions: HomeActions, now: LocalDateTime, hours: Boolean): List<HomeRow> =
    actions.rows.mapNotNull { row ->
        if (row == HomeLayoutLogic.Row.NOW) return@mapNotNull HomeRow(row, emptyList())
        cardsOf(row, state, absolute, actions, now, hours).takeIf { it.isNotEmpty() }?.let { HomeRow(row, it) }
    }

/**
 * Cartes d'une rangée, qu'elle soit affichée ou masquée dans Réglages (la
 * grande tuile du thème Mosaïque s'en sert sans passer par les rangées).
 */
private fun cardsOf(
    row: HomeLayoutLogic.Row,
    state: HomeState,
    absolute: (String?) -> String?,
    actions: HomeActions,
    now: LocalDateTime,
    hours: Boolean,
): List<HomeCard> {
    val kicker = row.label
    return when (row) {
        HomeLayoutLogic.Row.NOW -> emptyList() // ses deux tuiles ne sont pas des cartes
        HomeLayoutLogic.Row.RESUME -> state.resume.map { entry ->
            val left = entry.state.total - entry.state.position
            HomeCard(
                key = entry.state.mediaType + entry.state.id + entry.state.season + entry.state.episode,
                title = entry.title,
                // Film : ce qu'il reste à voir (l'endroit où reprendre est déjà dit par la barre)
                subtitle = if (hours && !entry.isEpisode && entry.state.total > 0 && left > 0) "Reste " + TonightLogic.duration(left) else entry.subtitle,
                poster = absolute(entry.item?.posterUrl),
                landscape = absolute(entry.item?.fanartUrl),
                progress = entry.progress,
                tag = null,
                hero = heroOf(entry, absolute, kicker, now, hours),
                onClick = { actions.resume(entry) },
                onLongClick = { actions.menu(MediaMenuLogic.of(entry)) },
            )
        }
        HomeLayoutLogic.Row.SAGAS -> state.sagas.map { saga ->
            // Affiche du prochain film à voir, « 3 vus sur 8 » en étiquette
            HomeCard(
                key = "s" + saga.id,
                title = saga.title,
                subtitle = SagaRules.seenLine(saga),
                poster = saga.next?.poster ?: saga.poster,
                landscape = saga.fanart,
                progress = SagaRules.progress(saga.copy(available = saga.seen)),
                tag = SagaRules.seenLine(saga),
                hero = heroOf(saga, kicker),
                onClick = { actions.openSaga(saga.id) },
                onLongClick = null,
            )
        }
        HomeLayoutLogic.Row.WATCHLIST -> state.watchlist.map { item ->
            HomeCard(
                key = "w" + item.key,
                title = item.title,
                subtitle = WatchlistLogic.note(item),
                poster = absolute(item.posterUrl),
                landscape = absolute(item.fanartUrl),
                progress = null,
                tag = null,
                hero = heroOf(item, absolute, kicker),
                onClick = { actions.openWatchlist(item) },
                onLongClick = { actions.menu(MediaMenuLogic.of(item)) },
            )
        }
        HomeLayoutLogic.Row.RECENT -> state.recent.map { item ->
            HomeCard(
                key = item.type + item.externalId,
                title = item.title,
                subtitle = listOfNotNull(item.year?.toString(), item.runtime?.takeIf { item.isMovie }?.let { runtime(it, hours) }).joinToString(" · ").ifBlank { null },
                poster = absolute(item.posterUrl),
                landscape = absolute(item.fanartUrl),
                progress = null,
                tag = CardTagLogic.added(item.added, now.toLocalDate()), // « Hier », « Il y a 3 j »
                hero = heroOf(item, absolute, kicker, hours),
                onClick = { actions.open(item) },
                onLongClick = { actions.menu(MediaMenuLogic.of(item)) },
                onFocus = { actions.prefetch(item) },
            )
        }
        HomeLayoutLogic.Row.FOR_YOU -> state.forYou.map { item ->
            HomeCard(
                key = "t" + item.tmdbId,
                title = item.title,
                subtitle = item.year,
                poster = item.posterUrl,
                landscape = item.backdropUrl,
                progress = null,
                tag = null,
                hero = heroOf(item).copy(kicker = kicker),
                onClick = { actions.request(item) },
                onLongClick = null,
            )
        }
        HomeLayoutLogic.Row.UPCOMING -> state.upcoming.map { entry ->
            HomeCard(
                key = entry.id,
                title = entry.title,
                subtitle = releaseDate(entry) ?: entry.label.ifBlank { null },
                poster = absolute(entry.posterUrl),
                landscape = null, // le calendrier n'a que des affiches
                progress = null,
                tag = null,
                hero = heroOf(entry, absolute, kicker),
                onClick = { entry.movieId?.let(actions.openMovieId) ?: entry.seriesId?.let(actions.openSeriesId) },
                onLongClick = null,
            )
        }
    }
}

// ── Héros de chaque sorte de carte ──

private const val SEPARATOR = "  ·  "

private fun meta(vararg parts: Any?): String = parts.filterNotNull().map { it.toString() }.filter { it.isNotBlank() }.joinToString(SEPARATOR)

/** 155 → « 2 h 35 » (nouveaux thèmes) ou « 155 min » (accueil d'origine). */
private fun runtime(minutes: Int, hours: Boolean): String = if (hours) TonightLogic.duration(minutes * 60) else "$minutes min"

/** Année, genres, durée, note : la ligne d'un film ou d'une série de la médiathèque. */
private fun facts(item: LibraryItem, hours: Boolean): String = meta(
    item.year,
    item.genres.take(2).joinToString(", ").ifBlank { null },
    item.runtime?.let { runtime(it, hours) },
    if (item.isMovie) RatingLogic.label(item.rating, item.ratingSource) else null,
)

/** Pastilles « 4K », « Dolby Vision », « Atmos » d'un titre de la médiathèque (mêmes règles que la fiche). */
private fun badgesOf(item: LibraryItem?): List<String> = item
    ?.takeIf { it.hasFile }
    ?.let { techBadges(FileInfo(quality = it.quality, resolution = it.resolution, dynamicRange = it.dynamicRange, audioCodec = it.audioCodec)) }
    .orEmpty()

private fun heroOf(item: LibraryItem, absolute: (String?) -> String?, kicker: String?, hours: Boolean) = Hero(
    backdrop = absolute(item.fanartUrl ?: item.posterUrl),
    logo = absolute(item.clearlogoUrl),
    title = item.title,
    meta = facts(item, hours),
    overview = item.overview,
    kicker = kicker,
    badges = badgesOf(item),
)

private fun heroOf(entry: ResumeEntry, absolute: (String?) -> String?, kicker: String?, now: LocalDateTime, hours: Boolean): Hero {
    val item = entry.item
    return Hero(
        backdrop = absolute(item?.fanartUrl ?: item?.posterUrl),
        logo = absolute(item?.clearlogoUrl),
        title = entry.title,
        // Série : sa durée totale n'a pas de sens ici, on reprend un épisode
        meta = if (hours && item != null && !entry.isEpisode) facts(item, true) else meta(item?.year, item?.genres?.take(2)?.joinToString(", ")?.ifBlank { null }),
        overview = item?.overview,
        note = when {
            // Nouveaux thèmes : la barre et « Reste… » disent déjà où on en est
            hours -> entry.subtitle.takeIf { entry.isEpisode }
            entry.isEpisode -> entry.subtitle + SEPARATOR + "reprendre à " + formatClock(entry.state.position.toLong())
            else -> entry.subtitle
        },
        kicker = kicker,
        badges = badgesOf(item),
        progress = entry.progress.takeIf { it > 0f },
        remaining = HomeTilesLogic.remaining(entry.state.position, entry.state.total, now),
    )
}

/** Saga commencée : son fond, ce qui reste à voir. */
private fun heroOf(saga: Saga, kicker: String?) = Hero(
    backdrop = saga.fanart ?: saga.next?.poster ?: saga.poster,
    logo = null,
    title = saga.title,
    meta = SagaRules.facts(saga),
    overview = saga.overview,
    note = SagaRules.nextLabel(saga)?.let { "Prochain film · " + it.substringAfter(": ") },
    kicker = kicker,
)

private fun heroOf(item: WatchlistItem, absolute: (String?) -> String?, kicker: String?) = Hero(
    backdrop = absolute(item.fanartUrl ?: item.posterUrl),
    logo = null,
    title = item.title,
    meta = meta(item.year, if (item.isMovie) "Film" else "Série"),
    overview = item.overview.ifBlank { null },
    note = WatchlistLogic.note(item),
    kicker = kicker,
)

/** Titre TMDB (« Pour toi », Découvrir) : pas forcément dans la médiathèque. */
fun heroOf(item: TmdbItem) = Hero(
    backdrop = item.backdropUrl,
    logo = null,
    title = item.title,
    meta = meta(item.year, RatingLogic.label(item.rating, item.ratingSource)),
    overview = item.overview,
    note = if (item.inLibrary) "Dans la médiathèque" else "Pas encore dans la médiathèque",
)

/** « Sortie le 01/11/2026 » ; null : date inconnue. */
private fun releaseDate(entry: CalendarEntry): String? =
    entry.airDate?.take(10)?.takeIf { it.length == 10 }?.let { "Sortie le " + it.split("-").reversed().joinToString("/") }

private fun heroOf(entry: CalendarEntry, absolute: (String?) -> String?, kicker: String?) = Hero(
    backdrop = absolute(entry.posterUrl),
    logo = null,
    title = entry.title,
    meta = meta(entry.label, entry.subtitle.ifBlank { null }),
    overview = entry.overview,
    note = releaseDate(entry),
    kicker = kicker,
)

// ── Héros des deux tuiles « En ce moment » ──

/**
 * Tuile « Ce soir » au focus : le premier titre qui tient avant l'heure
 * dite. Rien ne tient : le héros le dit, au lieu de rester sur le titre
 * d'avant.
 */
fun heroOf(tile: HomeTilesLogic.Tonight, absolute: (String?) -> String?): Hero {
    val first = tile.picks.firstOrNull() ?: return Hero(null, null, "Ce soir", "", tile.line, kicker = HomeLayoutLogic.Row.NOW.label)
    val item = first.item
    return Hero(
        backdrop = absolute(item?.fanartUrl ?: item?.posterUrl),
        logo = absolute(item?.clearlogoUrl),
        title = first.title,
        meta = item?.let { facts(it, true) }.orEmpty(),
        overview = item?.overview,
        // « Dune · fini vers 22:14 » → « Fini vers 22:14 » (durée inconnue : pas d'heure à annoncer)
        note = tile.line.substringAfter(" · ", "").ifBlank { null }?.replaceFirstChar { it.uppercase() },
        kicker = "Ce soir · " + tile.slot.replaceFirstChar { it.lowercase() },
        badges = badgesOf(item),
    )
}

/** Tuile « Téléchargements » au focus : le premier de la file, celui qui arrivera d'abord. */
fun heroOf(tile: HomeTilesLogic.Downloads, absolute: (String?) -> String?): Hero {
    val first = tile.first ?: return Hero(null, null, "Téléchargements", "", tile.headline, kicker = HomeLayoutLogic.Row.NOW.label)
    return Hero(
        backdrop = absolute(first.fanartUrl ?: first.posterUrl),
        logo = null,
        title = tile.title ?: "Téléchargements",
        meta = meta(first.quality, first.downloadClient),
        overview = null,
        kicker = "Téléchargements · " + tile.headline,
        progress = tile.progress,
        remaining = tile.ready,
    )
}

/**
 * Tout ce qu'un gabarit d'accueil affiche, calculé une fois pour l'état du
 * moment : les rangées, les deux tuiles et leurs héros.
 *
 * Le gabarit ne retient que la *clé* de l'élément au focus ([cardKey],
 * [TONIGHT], [DOWNLOADS]) et redemande son héros ici : quand l'heure avance
 * ou que la file bouge, « fini vers… » et « prêt vers… » suivent, au lieu
 * de rester figés à l'instant où le focus est arrivé.
 */
class HomeModel(
    val rows: List<HomeRow>,
    val tonight: HomeTilesLogic.Tonight,
    val downloads: HomeTilesLogic.Downloads,
    absolute: (String?) -> String?,
    /**
     * Grande tuile du thème Mosaïque : le premier titre à reprendre, sinon
     * le dernier ajout ; null si la médiathèque est vide. Elle ne dépend pas
     * des rangées affichées. [featuredRow] : la rangée d'où vient ce titre
     * (le gabarit ne le répète pas dans cette rangée).
     */
    val featured: HomeCard? = null,
    val featuredRow: HomeLayoutLogic.Row? = null,
) {
    val tonightHero: Hero = heroOf(tonight, absolute)
    val downloadsHero: Hero = heroOf(downloads, absolute)

    private val heroes: Map<String, Hero> = buildMap {
        rows.forEach { row -> row.cards.forEach { card -> put(cardKey(row, card), card.hero) } }
        put(TONIGHT, tonightHero)
        put(DOWNLOADS, downloadsHero)
    }

    /** Héros tant que rien n'a le focus : la première carte de la première rangée qui en a. */
    val default: Hero? = rows.firstOrNull { it.cards.isNotEmpty() }?.cards?.first()?.hero

    /** Héros de l'élément au focus ; clé inconnue (carte disparue au rechargement) : le héros par défaut. */
    fun hero(focus: String?): Hero? = focus?.let { heroes[it] } ?: default

    /** La carte ou la tuile [key] est-elle toujours à l'accueil ? (focus rendu au retour d'une fiche) */
    fun has(key: String): Boolean = key in heroes

    companion object {
        const val TONIGHT = "now/tonight"
        const val DOWNLOADS = "now/downloads"

        fun cardKey(row: HomeRow, card: HomeCard): String = row.row.id + "/" + card.key

        fun of(state: HomeState, absolute: (String?) -> String?, actions: HomeActions, now: LocalDateTime, hours: Boolean): HomeModel {
            // Grande tuile : première rangée, dans cet ordre, qui a un titre à montrer
            val source = listOf(HomeLayoutLogic.Row.RESUME, HomeLayoutLogic.Row.RECENT)
                .firstNotNullOfOrNull { row -> cardsOf(row, state, absolute, actions, now, hours).firstOrNull()?.let { row to it } }
            return HomeModel(
                rows = homeRows(state, absolute, actions, now, hours),
                tonight = HomeTilesLogic.tonight(state.tonight, now),
                downloads = HomeTilesLogic.downloads(state.queue, now),
                absolute = absolute,
                featured = source?.second,
                featuredRow = source?.first,
            )
        }
    }
}
