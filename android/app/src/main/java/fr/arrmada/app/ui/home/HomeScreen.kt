package fr.arrmada.app.ui.home

import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.SagaRules
import fr.arrmada.app.data.Api
import fr.arrmada.app.data.CalendarEntry
import fr.arrmada.app.data.CardTagLogic
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.LocalSeriesLogic
import fr.arrmada.app.data.Repository
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.TmdbItem
import fr.arrmada.app.data.RatingLogic
import fr.arrmada.app.data.MediaMenuLogic
import fr.arrmada.app.data.WatchlistItem
import fr.arrmada.app.data.WatchlistLogic
import fr.arrmada.app.ui.components.Glass
import fr.arrmada.app.ui.components.GlassIconButton
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.GlassTab
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.ContentRow
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.LandscapeCard
import fr.arrmada.app.ui.components.MessageScreen
import fr.arrmada.app.ui.components.PosterCard
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.theme.ArrColors
import kotlinx.coroutines.async
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Ce que le héros (haut de l'écran) montre de l'élément sélectionné. */
data class Hero(
    val backdrop: String?,
    val logo: String?,
    val title: String,
    val meta: String,
    val overview: String?,
    val note: String? = null,
)

data class HomeState(
    val loading: Boolean = true,
    val error: String? = null,
    val resume: List<ResumeEntry> = emptyList(),
    val watchlist: List<WatchlistItem> = emptyList(), // « Ma liste » du profil qui regarde
    val recent: List<LibraryItem> = emptyList(),
    val forYou: List<TmdbItem> = emptyList(),
    val upcoming: List<CalendarEntry> = emptyList(),
    val sagas: List<fr.arrmada.app.data.Saga> = emptyList(), // sagas commencées, pas finies (ADR-016)
    val downloads: Int = 0, // téléchargements en cours (file Radarr / Sonarr) : pastille de la barre du haut
)

/**
 * Données de l'accueil. Les rangées sont chargées en parallèle et
 * indépendamment : une rangée en erreur (TMDB absent…) n'empêche pas les
 * autres de s'afficher, comme les flux en cache de l'add-on.
 */
class HomeViewModel(private val repository: Repository) : ViewModel() {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state

    init {
        load()
        // « Ma liste » change ailleurs (bouton d'une fiche, appui long) : la
        // rangée suit tout de suite, sans recharger tout l'accueil
        viewModelScope.launch {
            repository.watchlistFlow.collect { list ->
                if (list != null) _state.value = _state.value.copy(watchlist = WatchlistLogic.ordered(list))
            }
        }
        // « Marquer comme vu » depuis l'appui long : « Reprendre » relu
        viewModelScope.launch { repository.watchChanges.collect { load() } }
    }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val recent = async { runCatching { repository.recent() } }
            val forYou = async { runCatching { repository.recommendations() } }
            val upcoming = async { runCatching { repository.upcoming() } }
            val watchlist = async { runCatching { WatchlistLogic.ordered(repository.watchlist()) } }
            val downloads = async { runCatching { repository.board().queue.size } }
            // Sagas à terminer : le serveur interroge Radarr (lent sur une grosse
            // médiathèque) ; l'accueil s'affiche sans attendre, la rangée arrive ensuite
            val sagas = async { runCatching { repository.sagasInProgress().sagas.take(20) } }
            val resume = async {
                runCatching {
                    val states = repository.watchStates()
                    val movies = async { repository.allLibrary("movie") }
                    val series = async { repository.allLibrary("series") }
                    // Séries maison commencées (Naruto Kai…) : dans la même rangée, par date
                    val local = async {
                        runCatching {
                            val index = repository.localIndex()
                            if (index.isEmpty()) emptyList() else LocalSeriesLogic.resume(states, index, repository.localSeries())
                        }.getOrDefault(emptyList())
                    }
                    (repository.resumeRow(states, movies.await(), series.await()) + local.await())
                        .sortedByDescending { it.state.updatedAt }
                        .take(20)
                }
            }
            val recentItems = recent.await()
            val recos = forYou.await().getOrNull()
            _state.value = HomeState(
                loading = false,
                // Erreur bloquante seulement si même la médiathèque ne répond pas
                error = recentItems.exceptionOrNull()?.message,
                resume = resume.await().getOrDefault(emptyList()),
                watchlist = watchlist.await().getOrDefault(emptyList()),
                recent = recentItems.getOrDefault(emptyList()),
                forYou = recos?.let { r ->
                    (r.trendingMovies + r.becauseYouHave.flatMap { it.recommendations })
                        .filter { !it.inLibrary }
                        .distinctBy { it.tmdbId }
                        .take(20)
                } ?: emptyList(),
                upcoming = upcoming.await().getOrNull()?.items.orEmpty().take(20),
                sagas = _state.value.sagas, // celles du chargement précédent, en attendant
                downloads = downloads.await().getOrDefault(0),
            )
            sagas.await().getOrNull()?.let { list -> _state.value = _state.value.copy(sagas = list) }
        }
    }
}

/**
 * Ce que l'accueil peut demander à la navigation. [go] reçoit le nom d'un
 * écran du menu : « movies », « series », « discover », « search », « settings ».
 */
class HomeActions(
    val open: (LibraryItem) -> Unit = {}, // fiche film ou écran Série
    val openMovieId: (Int) -> Unit = {}, // fiche film par identifiant Radarr
    val openSeriesId: (Int) -> Unit = {}, // écran Série par identifiant Sonarr
    val openSaga: (Int) -> Unit = {}, // une saga (« Sagas à terminer »)
    val resume: (ResumeEntry) -> Unit = {},
    val openWatchlist: (WatchlistItem) -> Unit = {}, // « Ma liste » : fiche, ou feuille « Télécharger »
    val request: (TmdbItem) -> Unit = {}, // titre absent : feuille « Télécharger »
    val go: (String) -> Unit = {},
    val prefetch: (LibraryItem) -> Unit = {}, // carte survolée : fiche préchargée
    // Profil qui regarde (ADR-008), à droite du menu ; null : pas de profils dans la maison
    val viewer: fr.arrmada.app.data.FamilyProfile? = null,
    val showMenu: Boolean = true, // téléphone / tablette : la barre de navigation le remplace
    val menu: (fr.arrmada.app.data.MenuTarget) -> Unit = {}, // appui long sur une carte : menu du titre
    val rows: List<HomeLayoutLogic.Row> = HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT), // Réglages › Rangées de l'accueil
)

@Composable
fun HomeScreen(viewModel: HomeViewModel, api: Api, actions: HomeActions) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeContent(state, api::absolute, viewModel::load, actions)
}

/**
 * Barre du haut de l'accueil TV, en deux groupes, tout visible sur une
 * ligne et sans sous-menu : à gauche les sections de contenu en onglets
 * texte (les mêmes que dans le menu pause)…
 */
val TOP_SECTIONS = listOf(
    "home" to "Accueil", "movies" to "Films", "series" to "Séries", "music" to "Musique", "tonight" to "Ce soir",
    "videos" to "Vidéos", "discover" to "Découvrir",
)

/** Outil de la barre du haut : écran (nom utilisé par `go`), nom affiché au focus, pictogramme. */
data class TopTool(val route: String, val label: String, val icon: ImageVector)

/** …et à droite les outils, en pictogrammes (leur nom s'affiche au focus). */
val TOP_TOOLS = listOf(
    TopTool("search", "Rechercher", GlassIcons.Search),
    TopTool("queue", "Téléchargements", GlassIcons.Download),
    TopTool("apps", "Applis", GlassIcons.Apps),
    TopTool("settings", "Réglages", GlassIcons.Settings),
)

/** Affichage de l'accueil à partir d'un état (séparé pour les captures d'écran de test). */
@Composable
fun HomeContent(state: HomeState, absolute: (String?) -> String?, onRetry: () -> Unit, actions: HomeActions) {
    var hero by remember { mutableStateOf<Hero?>(null) }
    val firstFocus = remember { FocusRequester() }

    if (state.loading && state.recent.isEmpty()) {
        MessageScreen("Chargement…")
        return
    }
    if (state.error != null && state.recent.isEmpty() && state.resume.isEmpty()) {
        MessageScreen("Serveur ArrMada injoignable", state.error, "Réessayer", onRetry)
        return
    }

    // Héros par défaut : le premier titre à reprendre, sinon le dernier ajout
    val shown = hero ?: state.resume.firstOrNull()?.let { heroOf(it, absolute) } ?: state.recent.firstOrNull()?.let { heroOf(it, absolute) }

    KenBurnsBackdrop(url = shown?.backdrop) {
        Column(Modifier.fillMaxSize()) {
            // ── Barre du haut : sections en texte à gauche, outils en pictogrammes à droite ──
            // zIndex : le nom d'un outil au focus déborde sous la barre, par-dessus le héros
            if (actions.showMenu) {
                Row(
                    Modifier.fillMaxWidth().zIndex(1f).padding(top = 20.dp).padding(horizontal = gutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Onglets : défilent si la place manque (le focus amène l'onglet à l'écran)
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TOP_SECTIONS.forEach { (route, label) ->
                            // OK ouvre la section ; on est sur l'accueil : son onglet est le « choisi »
                            GlassTab(label, selected = route == "home", current = route == "home", onClick = { if (route != "home") actions.go(route) })
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TOP_TOOLS.forEach { tool ->
                            GlassIconButton(
                                tool.icon,
                                tool.label,
                                onClick = { actions.go(tool.route) },
                                badge = if (tool.route == "queue") state.downloads else null,
                            )
                        }
                        actions.viewer?.let { viewer ->
                            Spacer(Modifier.width(6.dp))
                            ViewerChip(viewer) { actions.go("profiles") }
                        }
                    }
                }
            } else {
                // Tactile : le profil en haut à droite seulement
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, end = gutter), horizontalArrangement = Arrangement.End) {
                    actions.viewer?.let { viewer -> ViewerChip(viewer) { actions.go("profiles") } }
                }
            }

            // ── Héros : l'élément sélectionné ──
            AnimatedContent(
                targetState = shown,
                transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) },
                label = "hero",
                modifier = Modifier.padding(start = gutter, top = 22.dp).height(178.dp),
            ) { current ->
                if (current != null) HeroBlock(current)
            }

            // ── Rangées, dans l'ordre choisi dans Réglages (rangées masquées absentes) ──
            // Le focus de départ va sur la première carte de la première rangée non vide
            val firstRow = actions.rows.firstOrNull { !rowIsEmpty(it, state) }
            val today = remember { LocalDate.now() }
            LazyColumn(
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                actions.rows.forEach { row ->
                    item(key = row.id) {
                        val focusFirst = row == firstRow
                        when (row) {
                            HomeLayoutLogic.Row.RESUME -> ContentRow(row.label, state.resume, key = { it.state.mediaType + it.state.id + it.state.season + it.state.episode }) { entry ->
                                LandscapeCard(
                                    imageUrl = absolute(entry.item?.fanartUrl ?: entry.item?.posterUrl),
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    progress = entry.progress,
                                    onClick = { actions.resume(entry) },
                                    onFocus = { hero = heroOf(entry, absolute) },
                                    onLongClick = { actions.menu(MediaMenuLogic.of(entry)) },
                                    modifier = if (focusFirst && entry == state.resume.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                            HomeLayoutLogic.Row.NOW -> Unit // tuiles « Ce soir » et « Téléchargements » : dessinées avec les gabarits de thème
                            HomeLayoutLogic.Row.SAGAS -> ContentRow(row.label, state.sagas, key = { "s" + it.id }) { saga ->
                                // Affiche du prochain film à voir, « 3 vus sur 8 » en étiquette
                                PosterCard(
                                    imageUrl = saga.next?.poster ?: saga.poster,
                                    title = saga.title,
                                    onClick = { actions.openSaga(saga.id) },
                                    onFocus = { hero = heroOf(saga) },
                                    tag = SagaRules.seenLine(saga),
                                    progress = SagaRules.progress(saga.copy(available = saga.seen)),
                                    modifier = if (focusFirst && saga == state.sagas.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                            HomeLayoutLogic.Row.WATCHLIST -> ContentRow(row.label, state.watchlist, key = { "w" + it.key }) { item ->
                                PosterCard(
                                    imageUrl = absolute(item.posterUrl),
                                    title = item.title,
                                    onClick = { actions.openWatchlist(item) },
                                    onFocus = { hero = heroOf(item, absolute) },
                                    onLongClick = { actions.menu(MediaMenuLogic.of(item)) },
                                    modifier = if (focusFirst && item == state.watchlist.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                            HomeLayoutLogic.Row.RECENT -> ContentRow(row.label, state.recent, key = { it.type + it.externalId }) { item ->
                                PosterCard(
                                    imageUrl = absolute(item.posterUrl),
                                    title = item.title,
                                    onClick = { actions.open(item) },
                                    onFocus = {
                                        hero = heroOf(item, absolute)
                                        actions.prefetch(item)
                                    },
                                    onLongClick = { actions.menu(MediaMenuLogic.of(item)) },
                                    tag = CardTagLogic.added(item.added, today), // « Hier », « Il y a 3 j »
                                    modifier = if (focusFirst && item == state.recent.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                            HomeLayoutLogic.Row.FOR_YOU -> ContentRow(row.label, state.forYou, key = { "t" + it.tmdbId }) { item ->
                                PosterCard(
                                    imageUrl = item.posterUrl,
                                    title = item.title,
                                    onClick = { actions.request(item) },
                                    onFocus = { hero = heroOf(item) },
                                    modifier = if (focusFirst && item == state.forYou.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                            HomeLayoutLogic.Row.UPCOMING -> ContentRow(row.label, state.upcoming, key = { it.id }) { entry ->
                                PosterCard(
                                    imageUrl = absolute(entry.posterUrl),
                                    title = entry.title,
                                    onClick = {
                                        entry.movieId?.let(actions.openMovieId) ?: entry.seriesId?.let(actions.openSeriesId)
                                    },
                                    onFocus = { hero = heroOf(entry, absolute) },
                                    modifier = if (focusFirst && entry == state.upcoming.first()) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Focus de départ sur la première carte (sinon la télécommande ne « voit » rien)
    LaunchedEffect(actions.rows.any { !rowIsEmpty(it, state) }) {
        runCatching { firstFocus.requestFocus() }
    }
}

/** Rangée sans carte : elle ne s'affiche pas (et ne peut pas prendre le focus de départ). */
private fun rowIsEmpty(row: HomeLayoutLogic.Row, state: HomeState): Boolean = when (row) {
    HomeLayoutLogic.Row.RESUME -> state.resume.isEmpty()
    HomeLayoutLogic.Row.NOW -> true // pas encore dessinée : ne prend pas le focus de départ
    HomeLayoutLogic.Row.SAGAS -> state.sagas.isEmpty()
    HomeLayoutLogic.Row.WATCHLIST -> state.watchlist.isEmpty()
    HomeLayoutLogic.Row.RECENT -> state.recent.isEmpty()
    HomeLayoutLogic.Row.FOR_YOU -> state.forYou.isEmpty()
    HomeLayoutLogic.Row.UPCOMING -> state.upcoming.isEmpty()
}

@Composable
fun HeroBlock(hero: Hero) {
    Column(Modifier.widthIn(max = 520.dp)) {
        if (hero.logo != null) {
            AsyncImage(
                model = hero.logo,
                contentDescription = hero.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.heightIn(max = 64.dp).widthIn(max = 280.dp),
            )
        } else {
            Text(hero.title, style = MaterialTheme.typography.displayMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hero.meta.isNotBlank()) {
            Text(hero.meta, style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
        }
        if (hero.note != null) {
            Text(hero.note, style = MaterialTheme.typography.labelLarge, color = ArrColors.AccentText, modifier = Modifier.padding(top = 4.dp))
        }
        if (!hero.overview.isNullOrBlank()) {
            Text(
                hero.overview,
                style = MaterialTheme.typography.bodyMedium,
                color = ArrColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

private fun meta(vararg parts: Any?): String = parts.filterNotNull().map { it.toString() }.filter { it.isNotBlank() }.joinToString("  ·  ")

private fun heroOf(item: LibraryItem, absolute: (String?) -> String?) = Hero(
    backdrop = absolute(item.fanartUrl ?: item.posterUrl),
    logo = absolute(item.clearlogoUrl),
    title = item.title,
    meta = meta(item.year, item.genres.take(2).joinToString(", ").ifBlank { null }, item.runtime?.let { "$it min" }, if (item.isMovie) RatingLogic.label(item.rating, item.ratingSource) else null),
    overview = item.overview,
)

private fun heroOf(entry: ResumeEntry, absolute: (String?) -> String?) = Hero(
    backdrop = absolute(entry.item?.fanartUrl ?: entry.item?.posterUrl),
    logo = absolute(entry.item?.clearlogoUrl),
    title = entry.title,
    meta = meta(entry.item?.year, entry.item?.genres?.take(2)?.joinToString(", ")?.ifBlank { null }),
    overview = entry.item?.overview,
    note = if (entry.isEpisode) entry.subtitle + "  ·  reprendre à " + formatClock(entry.state.position.toLong()) else entry.subtitle,
)

/** Saga commencée : son fond, ce qui reste à voir. */
private fun heroOf(saga: fr.arrmada.app.data.Saga) = Hero(
    backdrop = saga.fanart ?: saga.next?.poster ?: saga.poster,
    logo = null,
    title = saga.title,
    meta = SagaRules.facts(saga),
    overview = saga.overview,
    note = SagaRules.nextLabel(saga)?.let { "Prochain film · " + it.substringAfter(": ") },
)

private fun heroOf(item: WatchlistItem, absolute: (String?) -> String?) = Hero(
    backdrop = absolute(item.fanartUrl ?: item.posterUrl),
    logo = null,
    title = item.title,
    meta = meta(item.year, if (item.isMovie) "Film" else "Série"),
    overview = item.overview.ifBlank { null },
    note = WatchlistLogic.note(item),
)

fun heroOf(item: TmdbItem) = Hero(
    backdrop = item.backdropUrl,
    logo = null,
    title = item.title,
    meta = meta(item.year, RatingLogic.label(item.rating, item.ratingSource)),
    overview = item.overview,
    note = if (item.inLibrary) "Dans la médiathèque" else "Pas encore dans la médiathèque",
)

private fun heroOf(entry: CalendarEntry, absolute: (String?) -> String?) = Hero(
    backdrop = absolute(entry.posterUrl),
    logo = null,
    title = entry.title,
    meta = meta(entry.label, entry.subtitle.ifBlank { null }),
    overview = entry.overview,
    note = entry.airDate?.take(10)?.let { "Sortie le " + it.split("-").reversed().joinToString("/") },
)

/** Avatar et nom du profil qui regarde : OK ramène à « Qui regarde ? ». */
@Composable
private fun ViewerChip(viewer: fr.arrmada.app.data.FamilyProfile, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        modifier = Modifier.height(34.dp).tapToClick(onClick),
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(17.dp)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Glass,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
        ),
    ) {
        Row(
            Modifier.padding(start = 4.dp, end = 12.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fr.arrmada.app.ui.profiles.ProfileAvatar(viewer, 26.dp)
            Text(viewer.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
