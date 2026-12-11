package fr.arrmada.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import fr.arrmada.app.data.Api
import fr.arrmada.app.data.CalendarEntry
import fr.arrmada.app.data.FamilyProfile
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.LocalSeriesLogic
import fr.arrmada.app.data.MenuTarget
import fr.arrmada.app.data.QueueItem
import fr.arrmada.app.data.Repository
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.Saga
import fr.arrmada.app.data.TmdbItem
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.data.WatchlistItem
import fr.arrmada.app.data.WatchlistLogic
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.MessageScreen
import fr.arrmada.app.ui.theme.layoutTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/*
 * Accueil : ses données (état, chargement) et l'aiguillage vers le gabarit
 * du thème choisi. Le dessin de chaque thème est dans son fichier
 * (HomeCinema.kt, HomeClassic.kt…) ; ce qu'ils affichent tous est dans
 * HomeRows.kt, leurs pièces communes dans HomeParts.kt.
 */

data class HomeState(
    val loading: Boolean = true,
    val error: String? = null,
    val resume: List<ResumeEntry> = emptyList(),
    val watchlist: List<WatchlistItem> = emptyList(), // « Ma liste » du profil qui regarde
    val recent: List<LibraryItem> = emptyList(),
    val forYou: List<TmdbItem> = emptyList(),
    val upcoming: List<CalendarEntry> = emptyList(),
    val sagas: List<Saga> = emptyList(), // sagas commencées, pas finies (ADR-016)
    val queue: List<QueueItem> = emptyList(), // file de téléchargements (Radarr / Sonarr) : tuile et pastille
    val tonight: List<TonightLogic.Row> = emptyList(), // candidats de « Ce soir » (tuile de l'accueil)
) {
    /** Téléchargements en cours : pastille de la barre du haut. */
    val downloads: Int get() = queue.size
}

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
            val queue = async { runCatching { repository.board().queue } }
            // Sagas à terminer : le serveur interroge Radarr (lent sur une grosse
            // médiathèque) ; l'accueil s'affiche sans attendre, la rangée arrive ensuite
            val sagas = async { runCatching { repository.sagasInProgress().sagas.take(20) } }
            // « Reprendre » et la tuile « Ce soir » partent des mêmes lectures
            // (états de lecture + médiathèque) : aucun appel de plus pour la tuile
            val watching = async {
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
                    val resume = (repository.resumeRow(states, movies.await(), series.await()) + local.await())
                        .sortedByDescending { it.state.updatedAt }
                        .take(20)
                    resume to TonightLogic.candidates(states, movies.await(), series.await())
                }
            }
            val recentItems = recent.await()
            val recos = forYou.await().getOrNull()
            val watched = watching.await().getOrNull()
            _state.value = HomeState(
                loading = false,
                // Erreur bloquante seulement si même la médiathèque ne répond pas
                error = recentItems.exceptionOrNull()?.message,
                resume = watched?.first.orEmpty(),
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
                // File illisible cette fois-ci : on garde la dernière connue plutôt que d'annoncer « Rien en cours »
                queue = queue.await().getOrDefault(_state.value.queue),
                tonight = watched?.second.orEmpty(),
            )
            sagas.await().getOrNull()?.let { list -> _state.value = _state.value.copy(sagas = list) }
        }
    }

    /**
     * Relit seulement la file de téléchargements (tuile et pastille) : elle
     * bouge toute seule, contrairement au reste de l'accueil. Serveur muet :
     * la dernière file connue reste affichée.
     */
    fun refreshQueue() {
        viewModelScope.launch {
            runCatching { repository.board().queue }.onSuccess { queue ->
                if (queue != _state.value.queue) _state.value = _state.value.copy(queue = queue)
            }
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
    val viewer: FamilyProfile? = null,
    val showMenu: Boolean = true, // téléphone / tablette : la barre de navigation le remplace
    val menu: (MenuTarget) -> Unit = {}, // appui long sur une carte : menu du titre
    val rows: List<HomeLayoutLogic.Row> = HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT), // Réglages › Rangées de l'accueil
)

/** La file de téléchargements est relue à ce rythme tant que l'accueil est à l'écran. */
private const val QUEUE_REFRESH_MS = 30_000L

@Composable
fun HomeScreen(viewModel: HomeViewModel, api: Api, actions: HomeActions) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Seulement au premier plan : pas de requêtes pendant un film ou sous une
    // autre appli (repeatOnLifecycle arrête la boucle, puis la relance au retour)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(QUEUE_REFRESH_MS)
                viewModel.refreshQueue()
            }
        }
    }
    HomeContent(state, api::absolute, viewModel::load, actions)
}

/**
 * Menu de l'accueil des thèmes Classique et Rail, en deux groupes : les
 * sections de contenu (les mêmes que dans le menu pause)…
 */
val TOP_SECTIONS = listOf(
    "home" to "Accueil", "movies" to "Films", "series" to "Séries", "music" to "Musique", "tonight" to "Ce soir",
    "videos" to "Vidéos", "discover" to "Découvrir",
)

/** Outil du menu : écran (nom utilisé par `go`), nom affiché, pictogramme. */
data class TopTool(val route: String, val label: String, val icon: ImageVector)

/** …et les outils, en pictogrammes (leur nom s'affiche au focus). */
val TOP_TOOLS = listOf(
    TopTool("search", "Rechercher", GlassIcons.Search),
    TopTool("queue", "Téléchargements", GlassIcons.Download),
    TopTool("apps", "Applis", GlassIcons.Apps),
    TopTool("settings", "Réglages", GlassIcons.Settings),
)

/**
 * Affichage de l'accueil à partir d'un état (séparé pour les captures
 * d'écran de test) : écrans d'attente et d'erreur communs, puis le gabarit
 * du thème. [now] : heure imposée (tests) ; null : l'heure qu'il est.
 */
@Composable
fun HomeContent(state: HomeState, absolute: (String?) -> String?, onRetry: () -> Unit, actions: HomeActions, now: LocalDateTime? = null) {
    if (state.loading && state.recent.isEmpty()) {
        MessageScreen("Chargement…")
        return
    }
    if (state.error != null && state.recent.isEmpty() && state.resume.isEmpty()) {
        MessageScreen("Serveur ArrMada injoignable", state.error, "Réessayer", onRetry)
        return
    }

    val theme = layoutTheme() // téléphone / tablette : toujours le gabarit Classique
    val clock = rememberNow(now)
    val model = remember(state, actions, clock, theme) {
        HomeModel.of(state, absolute, actions, clock, hours = theme != UiTheme.CLASSIC)
    }
    // key : changer de thème repart d'un écran neuf (focus de départ compris),
    // au lieu de recycler l'état d'un gabarit dans un autre
    key(theme) {
        when (theme) {
            UiTheme.CLASSIC -> HomeClassic(model, state, absolute, actions)
            UiTheme.RAIL -> HomeRail(model, state, absolute, actions, clock)
            UiTheme.MOSAIC -> HomeMosaic(model, state, absolute, actions, clock)
            UiTheme.CINEMA -> HomeCinema(model, state, absolute, actions, clock)
        }
    }
}
