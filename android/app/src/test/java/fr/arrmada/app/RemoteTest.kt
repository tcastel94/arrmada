package fr.arrmada.app

import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import fr.arrmada.app.data.AmpDevice
import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.FileInfo
import fr.arrmada.app.data.Quality
import fr.arrmada.app.data.QualityOption
import fr.arrmada.app.ui.player.AudioContext
import fr.arrmada.app.ui.player.PauseMenu
import fr.arrmada.app.ui.player.PlaybackMeta
import fr.arrmada.app.ui.player.QualityChoice
import fr.arrmada.app.ui.player.toMeta
import fr.arrmada.app.data.Images
import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.Person
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.data.Ratings
import fr.arrmada.app.data.Resume
import fr.arrmada.app.ui.detail.MovieContent
import fr.arrmada.app.ui.settings.ThemeSetting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.tv.material3.Text
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.CompositionLocalProvider
import fr.arrmada.app.ui.home.LocalWallClock
import fr.arrmada.app.data.Api
import fr.arrmada.app.data.Prefs
import fr.arrmada.app.data.Repository
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import fr.arrmada.app.data.FamilyProfile
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.QueueItem
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.data.WatchState
import fr.arrmada.app.ui.components.Motion
import fr.arrmada.app.ui.home.HomeActions
import fr.arrmada.app.ui.home.HomeContent
import fr.arrmada.app.ui.home.HomeState
import fr.arrmada.app.ui.theme.ArrMadaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import kotlin.math.abs

/*
 * Tests « télécommande » de l'accueil TV, sans appareil : Robolectric simule
 * Android, on envoie les touches du pavé directionnel (Haut, Bas, OK,
 * Retour) et on regarde quel élément a le focus. C'est l'équivalent d'un
 * test de bout en bout au clavier : il attrape ce qu'une capture d'écran ne
 * voit pas (télécommande bloquée, focus nulle part, Retour qui ferme tout).
 *
 * Limite : la fluidité et le rendu sur le téléviseur ne se vérifient que
 * sur la Shield.
 */

/** Écran TV 1080p et de quoi jouer l'accueil et lui envoyer des touches. */
@OptIn(ExperimentalTestApi::class)
abstract class RemoteHarness {

    /** L'activité vide des tests Compose n'est pas dans le manifeste de l'appli : on la déclare à Robolectric. */
    @get:Rule(order = 0)
    val declare = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            val info = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(info)
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    protected val evening: LocalDateTime = LocalDateTime.of(2026, 10, 21, 20, 47)

    /** Écrans demandés à la navigation (« queue », « settings »…) et titres dont la lecture a été lancée. */
    protected val went = mutableListOf<String>()
    protected val resumed = mutableListOf<String>()

    @Before
    fun setUp() {
        Motion.enabled = false // pas d'animation sans fin : l'écran doit pouvoir être « au repos »
        installFakeImages()
    }

    private fun movie(id: Int, title: String) = LibraryItem(
        externalId = id.toString(), tmdbId = 1000L + id, title = title, year = 2010 + id, genres = listOf("Science-fiction"),
        posterUrl = "https://img/p$id", fanartUrl = "https://img/f$id", hasFile = true, runtime = 85 + id * 9, overview = "Résumé de $title.",
    )

    private val library = listOf("Dune", "Oppenheimer", "Interstellar", "Arrival", "Tenet", "Gravity").mapIndexed { i, t -> movie(i + 1, t) }

    /** Accueil garni : deux titres à reprendre, des ajouts récents, un téléchargement, des idées pour ce soir. */
    protected fun fullState(): HomeState {
        val states = listOf(
            WatchState(mediaType = "movie", id = "1001", position = 2530, total = 9300, updatedAt = "2026-10-21T19:00:00"),
            WatchState(mediaType = "movie", id = "1003", position = 5000, total = 10140, updatedAt = "2026-10-20T19:00:00"),
        )
        return HomeState(
            loading = false,
            resume = listOf(ResumeEntry(states[0], library[0]), ResumeEntry(states[1], library[2])),
            recent = library,
            queue = listOf(QueueItem(id = 801, title = "Oppenheimer", progress = 41.0, timeLeft = "00:38:00", posterUrl = "https://img/p2")),
            tonight = TonightLogic.candidates(states, library, emptyList()),
        )
    }

    protected fun actions(rows: List<HomeLayoutLogic.Row> = HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT)) =
        HomeActions(go = { went += it }, resume = { resumed += it.title }, rows = rows)

    /** Thème imposé après coup (changement de thème accueil ouvert) ; null : celui donné à [show]. */
    protected var liveTheme by mutableStateOf<UiTheme?>(null)

    /** Heure imposée après coup (la minute qui passe, accueil ouvert) ; null : [evening]. */
    protected var liveNow by mutableStateOf<LocalDateTime?>(null)

    /** Vrai : l'accueil est quitté (une fiche est ouverte par-dessus, dans l'appli). */
    protected var away by mutableStateOf(false)

    /** Ce que dit l'élément au focus (textes et descriptions fusionnés), pour le retrouver après coup. */
    protected fun focusedLabel(): String {
        val node = focused().fetchSemanticsNode()
        val texts = node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        val descriptions = node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        return (texts + descriptions).joinToString(" | ")
    }

    /**
     * Part la plus « bleue » des lettres d'un texte : moyenne de (bleu − rouge)
     * sur les pixels les plus clairs du texte (le cœur des lettres, le fond est
     * sombre). Accent #8CC4FF : ≈ 115 ; blanc ou gris : ≈ 0.
     */
    protected fun blueness(text: String): Int {
        // Capture Roborazzi (celle des captures d'écran) : la copie de pixels de Compose n'existe pas sous Robolectric
        val file = File("build/tmp/couleur/${text.hashCode()}.png")
        rule.onAllNodes(hasText(text), useUnmergedTree = true).onFirst().captureRoboImage(file.path)
        val image = BitmapFactory.decodeFile(file.path)
        val pixels = buildList {
            for (x in 0 until image.width) for (y in 0 until image.height) add(image.getPixel(x, y))
        }
        val bright = pixels.sortedByDescending { Color.red(it) + Color.green(it) + Color.blue(it) }.take(maxOf(1, pixels.size / 50))
        return bright.map { Color.blue(it) - Color.red(it) }.average().toInt()
    }

    /**
     * Affiche l'accueil dans [theme], comme au lancement de l'appli.
     *
     * Le contenu de l'écran est décrit ici et pas dans les tests : un test
     * au nom accentué qui contiendrait ce bloc produirait un fichier de
     * classe au nom accentué, que la machine de build refuse d'écrire.
     */
    protected fun show(theme: UiTheme, state: HomeState = fullState(), actions: HomeActions = actions()) {
        rule.setContent {
            ArrMadaTheme(liveTheme ?: theme) {
                // Comme la navigation de l'appli : l'accueil quitté (fiche ouverte) sort de l'écran,
                // ce qu'il a mis de côté (rememberSaveable : défilement, élément au focus) l'attend
                val saved = rememberSaveableStateHolder()
                if (away) Text("Fiche ouverte") else saved.SaveableStateProvider("home") {
                    HomeContent(state, { it }, {}, actions, now = liveNow ?: evening)
                }
            }
        }
        rule.waitForIdle()
    }

    // ── Fiche film ──

    /** Positions de départ demandées au lecteur, et le reste de ce que la fiche a déclenché. */
    protected val played = mutableListOf<Int>()
    protected val persons = mutableListOf<Long>()
    protected var trailers = 0
    protected var downloads = 0

    protected val dune = MovieDetail(
        id = 1, title = "Dune", year = 2021, runtime = 155, certification = "Tous publics", tmdbId = 438631, hasFile = true,
        genres = listOf("Science-fiction", "Aventure"), overview = "Paul Atréides doit se rendre sur la planète la plus dangereuse de l’univers.",
        ratings = Ratings(tmdb = 7.8, imdb = 8.0, rottenTomatoes = 83.0),
        images = Images(fanart = "https://img/fanart-dune", poster = "https://img/poster-dune"),
        file = FileInfo(quality = "Bluray-2160p", dynamicRangeType = "DV HDR10", audioCodec = "TrueHD Atmos", audioChannels = 7.1),
        cast = listOf("Timothée Chalamet" to "Paul Atréides", "Rebecca Ferguson" to "Lady Jessica", "Zendaya" to "Chani")
            .mapIndexed { i, (name, role) -> Person(name = name, character = role, photo = "https://img/c$i", tmdbId = 500L + i) },
    )

    /** Dune commencé à 42 min 10 s, lisible. */
    protected val startedPlay = PlayInfo(status = "ok", itemId = "abc", title = "Dune", duration = 9300, resume = Resume(position = 2530, watched = false))

    /** Affiche la fiche de [movie] dans [theme], comme à son ouverture depuis l'accueil. */
    protected fun showMovie(theme: UiTheme, movie: MovieDetail = dune, play: PlayInfo? = startedPlay) {
        rule.setContent {
            ArrMadaTheme(theme) {
                MovieContent(
                    movie, play, { it },
                    onPlay = { _, start -> played += start },
                    onDownload = { downloads++ },
                    onTrailer = { trailers++ },
                    onPerson = { persons += it },
                    now = evening,
                )
            }
        }
        rule.waitForIdle()
    }

    // ── Menu pause ──

    /** Appuis sur Reprendre, et sauts demandés (secondes) depuis le menu pause. */
    protected var resumedPause = 0
    protected val seeks = mutableListOf<Double>()

    /** Dune en pause à 42:10, huit chapitres de 19 min 10 s. */
    protected val pausePlay = PlayInfo(
        status = "ok", itemId = "abc", title = "Dune", duration = 9300,
        chapters = listOf("Ouverture", "Caladan", "L’épreuve du Gom Jabbar", "Arrakis", "La moissonneuse", "Trahison", "Le désert", "Les Fremen")
            .mapIndexed { i, name -> Chapter(index = i, name = name, start = i * 1150.0, image = "https://img/ch$i") },
        resume = Resume(position = 2530, watched = false),
    )

    /** Qualités proposées : l'original lu, et les deux conversions 1080p. */
    protected val qualities = listOf(
        QualityOption(Quality.ORIGINAL, "Original", "2160p · Dolby Vision", url = "", hls = false),
        QualityOption(Quality.HD_HDR, "1080p HDR · 20 Mb/s", "Converti par Jellyfin, HDR10 gardé", url = "", hls = true),
        QualityOption(Quality.HD_SDR, "1080p SDR · 20 Mb/s", "Converti par Jellyfin, pour un réseau lent", url = "", hls = true),
    )

    /** Pistes d'un film (comme les captures) : Atmos anglais, DD+ 5.1 VFF lue, DTS-HD VFQ illisible ; sous-titres PGS forcés affichés, SRT anglais. */
    protected fun pauseTracks(): Tracks {
        fun audio(mime: String, lang: String, channels: Int, label: String? = null) =
            Format.Builder().setSampleMimeType(mime).setLanguage(lang).setChannelCount(channels).setLabel(label).build()
        fun text(mime: String, lang: String, forced: Boolean = false) =
            Format.Builder().setSampleMimeType(mime).setLanguage(lang)
                .setSelectionFlags(if (forced) C.SELECTION_FLAG_FORCED else 0).build()
        return Tracks(
            listOf(
                Tracks.Group(
                    TrackGroup(
                        audio(MimeTypes.AUDIO_TRUEHD, "en", 8, "Dolby Atmos"),
                        audio(MimeTypes.AUDIO_E_AC3, "fr", 6, "VFF"),
                        audio(MimeTypes.AUDIO_DTS_HD, "fr", 8, "VFQ"),
                    ),
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_UNSUPPORTED_SUBTYPE),
                    booleanArrayOf(false, true, false),
                ),
                Tracks.Group(
                    TrackGroup(text(MimeTypes.APPLICATION_PGS, "fr", forced = true), text(MimeTypes.APPLICATION_SUBRIP, "en")),
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(true, false),
                ),
            )
        )
    }

    /** Pistes sans langue, au nom long (commentaire, sous-titres SME) : les valeurs les plus longues du menu. */
    protected fun longTracks(): Tracks {
        val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6).setLabel("Commentaire audio du réalisateur").build()
        val text = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLabel("Sous-titres pour sourds et malentendants").build()
        return Tracks(
            listOf(
                Tracks.Group(TrackGroup(audio), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                Tracks.Group(TrackGroup(text), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
            )
        )
    }

    /**
     * Le menu pause de Dune dans [theme], comme à l'appui sur OK pendant la
     * lecture. [chapters] : fichier avec chapitres ; [quality] : plusieurs
     * qualités possibles (sinon pas de bouton Qualité).
     */
    protected fun showPause(
        theme: UiTheme,
        chapters: Boolean = true,
        quality: Boolean = true,
        meta: PlaybackMeta? = dune.toMeta(),
        audioOpen: Boolean = false,
        audio: AudioContext? = null,
        amp: AmpDevice? = null,
        wallClock: (() -> LocalDateTime)? = null,
        withRepository: Boolean = false, // OK sur un acteur ouvre sa filmographie (sans serveur : « indisponible »)
        tracks: Tracks = pauseTracks(),
        currentQuality: Quality = Quality.ORIGINAL,
    ) {
        val info = if (chapters) pausePlay else pausePlay.copy(chapters = emptyList())
        val repository = if (withRepository) Repository(Api(Prefs(RuntimeEnvironment.getApplication()))) else null
        rule.setContent {
            // wallClock : l'heure n'est plus imposée, le menu la lit à l'horloge (que le test fait avancer)
            CompositionLocalProvider(LocalWallClock provides (wallClock ?: { LocalDateTime.now() })) {
                ArrMadaTheme(theme) {
                    PauseMenu(
                        info = info,
                        meta = meta,
                        position = 2_530_000L,
                        duration = 9_300_000L,
                        tracks = tracks,
                        absolute = { it },
                        onResume = { resumedPause++ },
                        onSeek = { seeks += it },
                        onSelectTrack = { _, _ -> },
                        audio = audio,
                        amp = amp,
                        audioOpen = audioOpen,
                        quality = QualityChoice(if (quality) qualities else qualities.take(1), currentQuality) {},
                        repository = repository,
                        now = if (wallClock != null) null else evening,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    // ── Réglages › Thème ──

    /** Thème choisi dans le réglage (null : aucun choix encore). */
    protected var picked by mutableStateOf<UiTheme?>(null)

    protected fun showThemeSetting(current: UiTheme, touch: Boolean = false) {
        rule.setContent {
            ArrMadaTheme(current) {
                Column(Modifier.padding(48.dp)) { ThemeSetting(current = picked ?: current, touch = touch, onPick = { picked = it }) }
            }
        }
        rule.waitForIdle()
    }

    /** Appuie sur une touche de la télécommande (dans la fenêtre du dessus : un menu ouvert reçoit les touches). */
    protected fun press(key: Key, times: Int = 1) {
        repeat(times) {
            rule.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
    }

    /** Touche Retour de la télécommande. */
    protected fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** L'élément qui a le focus (il doit y en avoir un, et un seul). */
    protected fun focused() = rule.onNode(isFocused())

    /**
     * Mise en page du texte affiché (lignes, « … », débordement) : dit si un libellé est coupé.
     * Arbre non fusionné : le texte lui-même, même dans un bouton qui regroupe plusieurs textes.
     */
    protected fun textLayout(text: String): TextLayoutResult {
        val node = rule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    /**
     * Élément qui porte ce texte : son libellé, sa description, ou ceux de son
     * contenu. Sans tenir compte des capitales : un thème peut écrire « AUDIO »
     * en petites capitales, c'est toujours le bouton Audio pour la personne.
     */
    protected fun labelled(text: String): SemanticsMatcher {
        val own = hasText(text, substring = true, ignoreCase = true) or hasContentDescription(text, substring = true, ignoreCase = true)
        return own or hasAnyDescendant(own)
    }

    protected fun inMenu(): SemanticsMatcher = hasTestTag("menu") or hasAnyAncestor(hasTestTag("menu"))

    /** Répète [key] jusqu'à ce que le focus soit sur [target] ; échoue s'il ne l'atteint pas. */
    protected fun moveUntil(key: Key, target: SemanticsMatcher, max: Int = 12) {
        repeat(max) {
            if (rule.onAllNodes(isFocused() and target).fetchSemanticsNodes().isNotEmpty()) return
            press(key)
        }
        focused().assert(target)
    }

    /** Bord haut, en pixels, de l'élément étiqueté [tag]. */
    protected fun topOf(tag: String): Float = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
}

/** Ce que la télécommande doit permettre dans tous les thèmes. */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RemoteTest(private val theme: UiTheme) : RemoteHarness() {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(UiTheme.CINEMA, UiTheme.RAIL, UiTheme.MOSAIC, UiTheme.CLASSIC).map { arrayOf<Any>(it) }
    }

    /** Touche qui mène du premier titre à reprendre à la tuile « Ce soir », puis à « Téléchargements ». */
    private val toTiles: Key get() = if (theme == UiTheme.MOSAIC) Key.DirectionRight else Key.DirectionDown
    private val betweenTiles: Key get() = if (theme == UiTheme.MOSAIC) Key.DirectionDown else Key.DirectionRight

    @Test
    fun `au lancement, le focus est sur le premier titre à reprendre`() {
        show(theme)
        focused().assert(labelled("Dune"))
    }

    @Test
    fun `OK sur le premier titre lance sa lecture`() {
        show(theme)
        press(Key.DirectionCenter)
        assertEquals(listOf("Dune"), resumed)
    }

    @Test
    fun `les tuiles Ce soir et Téléchargements s'atteignent et s'ouvrent`() {
        show(theme)
        moveUntil(toTiles, hasTestTag("tile-tonight"), max = 3)
        press(betweenTiles)
        focused().assert(hasTestTag("tile-downloads"))
        press(Key.DirectionCenter)
        assertEquals(listOf("queue"), went)
    }

    @Test
    fun `Retour ramène au menu, un second Retour quitte`() {
        show(theme)
        press(toTiles) // n'importe où dans le contenu
        back()
        focused().assert(inMenu() and labelled("Accueil"))
        assertFalse("le premier Retour ne doit pas fermer l'appli", rule.activity.isFinishing)
        back()
        assertTrue("depuis le menu, Retour quitte", rule.activity.isFinishing)
    }

    @Test
    fun `du menu on atteint les Réglages`() {
        show(theme)
        openSettings()
    }

    @Test
    fun `accueil sans aucun titre, les Réglages restent atteignables`() {
        show(theme, state = HomeState(loading = false))
        openSettings()
    }

    @Test
    fun `toutes les rangées masquées, les Réglages restent atteignables`() {
        show(theme, actions = actions(rows = emptyList()))
        openSettings()
    }

    /**
     * Du focus de départ jusqu'à l'écran Réglages : Retour pour gagner le
     * menu (sauf si le focus y est déjà : Retour quitterait l'appli), puis le
     * chemin propre au menu du thème, puis OK.
     */
    private fun openSettings() {
        val inMenuNow = inMenu().matches(rule.onNode(isFocused()).fetchSemanticsNode())
        if (!inMenuNow) back() // focus sur « Accueil »
        when (theme) {
            // Barre complète : le pictogramme Réglages est au bout à droite
            UiTheme.CLASSIC -> moveUntil(Key.DirectionRight, labelled("Réglages"))
            // Menu latéral : Réglages est en bas
            UiTheme.RAIL -> moveUntil(Key.DirectionDown, labelled("Réglages"))
            // Menu court : Réglages est rangé sous « Plus »
            UiTheme.CINEMA, UiTheme.MOSAIC -> {
                moveUntil(Key.DirectionRight, labelled("Plus"))
                press(Key.DirectionCenter)
                rule.onNode(isDialog()).assertExists()
                moveUntil(Key.DirectionDown, labelled("Réglages") and hasAnyAncestor(isDialog()))
            }
        }
        press(Key.DirectionCenter)
        assertEquals(listOf("settings"), went)
    }

    @Test
    fun `accueil sans aucun titre, le focus va sur la tuile Ce soir`() {
        show(theme, state = HomeState(loading = false))
        focused().assert(hasTestTag("tile-tonight"))
    }

    @Test
    fun `toutes les rangées masquées, la télécommande garde un point d'appui`() {
        show(theme, actions = actions(rows = emptyList()))
        // Mosaïque garde ses tuiles du haut quoi qu'il arrive ; ailleurs il ne reste que le menu
        if (theme == UiTheme.MOSAIC) focused().assert(labelled("Dune")) else focused().assert(inMenu())
    }

    @Test
    fun `retour sur l'accueil après une fiche, le focus revient sur la carte quittée`() {
        show(theme)
        // Deux rangées plus bas, deuxième élément : ni la première carte, ni une rangée déjà à l'écran au départ
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight)
        val left = focusedLabel()
        assertFalse("le parcours doit quitter la première carte", left.contains("Dune"))
        away = true // OK : la fiche s'ouvre, l'accueil sort de l'écran
        rule.waitForIdle()
        away = false // Retour
        rule.waitForIdle()
        rule.onAllNodes(isFocused()).assertCountEquals(1)
        assertEquals(left, focusedLabel())
    }

    @Test
    fun `changer de thème accueil ouvert, le focus est reposé`() {
        show(theme)
        press(toTiles)
        liveTheme = if (theme == UiTheme.CLASSIC) UiTheme.CINEMA else UiTheme.CLASSIC
        rule.waitForIdle()
        rule.onAllNodes(isFocused()).assertCountEquals(1)
        focused().assert(labelled("Dune"))
    }
}

/** Ce qui est propre à un thème. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RemoteThemeTest : RemoteHarness() {

    @Test
    fun `Cinéma, Bas cale la rangée suivante à la place de la première`() {
        show(UiTheme.CINEMA)
        val top = topOf("row-resume")
        press(Key.DirectionDown)
        focused().assert(hasTestTag("tile-tonight"))
        assertTrue("« En ce moment » doit monter à la place de « Reprendre »", abs(topOf("row-now") - top) <= 2f)
        // Et Haut la redescend : « Reprendre » revient à sa place, focus sur un de ses titres
        press(Key.DirectionUp)
        focused().assert(hasAnyAncestor(hasTestTag("row-resume")))
        assertTrue("« Reprendre » doit revenir en haut de la zone", abs(topOf("row-resume") - top) <= 2f)
    }

    @Test
    fun `Cinéma, Haut depuis la première rangée monte au menu`() {
        show(UiTheme.CINEMA)
        press(Key.DirectionUp)
        focused().assert(inMenu())
    }

    @Test
    fun `Cinéma, la dernière rangée monte elle aussi en haut de la zone`() {
        show(UiTheme.CINEMA)
        val top = topOf("row-resume")
        // Reprendre, En ce moment, Ajouts récents : trois rangées garnies dans cet accueil
        press(Key.DirectionDown, times = 2)
        focused().assert(hasAnyAncestor(hasTestTag("row-recent")))
        assertTrue("la dernière rangée doit monter en haut de la zone", abs(topOf("row-recent") - top) <= 2f)
        // Bas sur la dernière rangée : le focus ne se perd pas
        press(Key.DirectionDown)
        focused().assert(hasAnyAncestor(hasTestTag("row-recent")))
    }

    /** Largeur du menu latéral, en dp (64 replié, 276 déplié). */
    private fun railWidth(): Float = rule.onNodeWithTag("menu").fetchSemanticsNode().boundsInRoot.width / rule.density.density

    @Test
    fun `Classique, le héros ne se refait pas quand la minute change`() {
        show(UiTheme.CLASSIC)
        // Titre en texte ou en logo (description) : chaque héros affiché compte une fois de plus
        val dune = hasText("Dune") or hasContentDescription("Dune")
        val before = rule.onAllNodes(dune, useUnmergedTree = true).fetchSemanticsNodes().size
        // « fini vers 22:40 » devient « 22:41 » : le héros ne doit pas repartir en fondu pour ça
        rule.mainClock.autoAdvance = false
        liveNow = evening.plusMinutes(1)
        Snapshot.sendApplyNotifications() // horloge de test figée : signaler l'écriture à Compose
        rule.mainClock.advanceTimeBy(100) // en plein fondu, s'il y en avait un
        val during = rule.onAllNodes(dune, useUnmergedTree = true).fetchSemanticsNodes().size
        rule.mainClock.autoAdvance = true
        assertEquals("un second héros « Dune » est apparu : fondu sans raison", before, during)
    }

    @Test
    fun `bleu réservé à ce qui est en cours, surtitres et étiquettes de tuiles en neutre`() {
        // Cinéma : surtitre du héros (nom de la rangée), étiquettes des tuiles
        show(UiTheme.CINEMA)
        assertTrue("surtitre du héros Cinéma en bleu", blueness("REPRENDRE") < 40)
        assertTrue("étiquette « Ce soir » en bleu", blueness("CE SOIR") < 40)
        assertTrue("étiquette « Téléchargements » en bleu", blueness("TÉLÉCHARGEMENTS") < 40)
    }

    @Test
    fun railKickerColour() {
        show(UiTheme.RAIL)
        assertTrue("surtitre de la carte à la une (Rail) en bleu", blueness("REPRENDRE") < 40)
    }

    @Test
    fun mosaicMovieKickerColour() {
        showMovie(UiTheme.MOSAIC)
        assertTrue("surtitre de la fiche Mosaïque en bleu", blueness("FILM  ·  SCIENCE-FICTION  ·  2021") < 40)
    }

    @Test
    fun `thème changé à chaud Cinéma, Rail, Mosaïque puis Classique, un élément a toujours le focus`() {
        show(UiTheme.CINEMA)
        press(Key.DirectionDown) // le focus quitte le premier titre : il ne doit pas se perdre au changement
        listOf(UiTheme.RAIL, UiTheme.MOSAIC, UiTheme.CLASSIC).forEach { next ->
            liveTheme = next
            rule.waitForIdle()
            rule.onAllNodes(isFocused()).assertCountEquals(1)
            focused().assert(labelled("Dune"))
            press(Key.DirectionRight) // et la télécommande répond encore
            rule.onAllNodes(isFocused()).assertCountEquals(1)
        }
    }

    @Test
    @OptIn(ExperimentalRoborazziApi::class)
    fun menuPlus() {
        // Capture du menu « Plus » de Cinéma ouvert à la télécommande : c'est une
        // fenêtre à part, la capture prend donc tout l'écran (accueil dessous compris)
        show(UiTheme.CINEMA)
        back()
        moveUntil(Key.DirectionRight, labelled("Plus"))
        press(Key.DirectionCenter)
        moveUntil(Key.DirectionDown, labelled("Réglages") and hasAnyAncestor(isDialog()))
        captureScreenRoboImage("build/outputs/roborazzi/50-menu-plus.png")
    }

    @Test
    fun `Rail, Gauche ouvre le menu sur Accueil, Droite revient sur la carte quittée`() {
        show(UiTheme.RAIL)
        assertTrue("menu replié au départ", railWidth() < 80f)
        press(Key.DirectionRight) // deuxième titre de « Reprendre »
        focused().assert(labelled("Interstellar"))
        press(Key.DirectionLeft, times = 2) // retour au premier titre, puis sortie par la gauche
        focused().assert(inMenu() and labelled("Accueil"))
        rule.mainClock.advanceTimeBy(600) // fin de l'ouverture du menu
        assertTrue("menu déplié quand il a le focus", railWidth() > 200f)
        // On descend dans le menu, puis Droite : retour à la carte d'où l'on venait
        press(Key.DirectionDown)
        focused().assert(labelled("Films"))
        press(Key.DirectionRight)
        focused().assert(labelled("Dune"))
        rule.mainClock.advanceTimeBy(600)
        assertTrue("menu replié quand le focus est dans le contenu", railWidth() < 80f)
    }

    @Test
    fun `Rail, Retour puis Droite revient sur la carte quittée et non sur la plus proche`() {
        show(UiTheme.RAIL)
        press(Key.DirectionRight) // deuxième titre de « Reprendre »
        focused().assert(labelled("Interstellar"))
        back() // Retour : le menu, sur « Accueil »
        // Tout en bas du menu : l'élément le plus proche à droite n'est plus la rangée quittée
        moveUntil(Key.DirectionDown, labelled("Réglages"))
        press(Key.DirectionRight)
        focused().assert(labelled("Interstellar"))
        // Même chose depuis la rangée des tuiles, sur la seconde tuile
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        focused().assert(hasTestTag("tile-downloads"))
        back()
        press(Key.DirectionRight)
        focused().assert(hasTestTag("tile-downloads"))
    }

    @Test
    fun railMenuOuvert() {
        // Capture du menu déplié (il ne l'est qu'avec le focus : impossible depuis ScreenshotTest)
        val viewer = FamilyProfile(2, "Thomas", "#34D399", "🎬")
        // 12 téléchargements (une saison entière) : « 12 en cours » doit tenir à côté de « Téléchargements »
        val queue = (1..12).map { QueueItem(id = 800L + it, title = "Épisode $it", progress = 10.0 * (it % 9), timeLeft = "00:20:00", posterUrl = "https://img/p2") }
        show(UiTheme.RAIL, state = fullState().copy(queue = queue), actions = HomeActions(go = { went += it }, viewer = viewer))
        press(Key.DirectionLeft)
        press(Key.DirectionDown) // « Films » : la pastille blanche du focus se distingue du trait bleu d'« Accueil »
        rule.mainClock.advanceTimeBy(600)
        focused().assert(inMenu() and labelled("Films"))
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/outputs/roborazzi/52-rail-menu-ouvert.png")
    }

    @Test
    fun `Rail, Bas cale la rangée suivante à la place de la première`() {
        show(UiTheme.RAIL)
        val top = topOf("row-resume")
        press(Key.DirectionDown)
        focused().assert(hasTestTag("tile-tonight"))
        assertTrue("« En ce moment » doit monter à la place de « Reprendre »", abs(topOf("row-now") - top) <= 2f)
    }

    @Test
    fun `Rail, OK sur une entrée du menu ouvre son écran`() {
        show(UiTheme.RAIL)
        press(Key.DirectionLeft)
        moveUntil(Key.DirectionDown, labelled("Ce soir"))
        press(Key.DirectionCenter)
        assertEquals(listOf("tonight"), went)
    }

    // ── Thème Mosaïque ──

    @Test
    fun `Mosaïque, Bas descend aux rangées sans répéter le titre de la grande tuile, Haut y revient`() {
        show(UiTheme.MOSAIC)
        val top = topOf("mosaic")
        focused().assert(hasTestTag("tile-featured") and labelled("Dune"))
        press(Key.DirectionDown)
        // « Reprendre » ne montre que les autres titres commencés : « Dune » est déjà dans la grande tuile
        focused().assert(labelled("Interstellar") and hasAnyAncestor(hasTestTag("row-resume")))
        press(Key.DirectionUp)
        focused().assert(hasTestTag("tile-featured"))
        assertTrue("la zone des tuiles doit reprendre sa place", abs(topOf("mosaic") - top) <= 2f)
    }

    @Test
    fun `Mosaïque, la tuile Téléchargements ne fait pas défiler la zone des tuiles`() {
        show(UiTheme.MOSAIC)
        val top = topOf("mosaic")
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        focused().assert(hasTestTag("tile-downloads"))
        assertTrue("les tuiles du haut ne bougent pas", abs(topOf("mosaic") - top) <= 2f)
        // Gauche : retour à la grande tuile
        press(Key.DirectionLeft)
        focused().assert(hasTestTag("tile-featured"))
    }

    @Test
    fun `Mosaïque, rien à reprendre, OK sur la grande tuile ouvre la fiche du dernier ajout`() {
        val opened = mutableListOf<String>()
        show(UiTheme.MOSAIC, state = fullState().copy(resume = emptyList()), actions = HomeActions(go = { went += it }, open = { opened += it.title }))
        focused().assert(hasTestTag("tile-featured") and labelled("Dune")) // premier des ajouts récents
        press(Key.DirectionCenter)
        assertEquals(listOf("Dune"), opened)
    }
}

/** La fiche film, dans les quatre thèmes : mêmes actions, même ordre, même focus de départ. */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MovieRemoteTest(private val theme: UiTheme) : RemoteHarness() {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = UiTheme.entries.map { arrayOf<Any>(it) }
    }

    @Test
    fun `film commencé, le focus est sur Reprendre, OK reprend où on en était`() {
        showMovie(theme)
        focused().assert(labelled("Reprendre à 42:10"))
        press(Key.DirectionCenter)
        assertEquals(listOf(2530), played)
    }

    @Test
    fun `Droite mène à Depuis le début puis à Bande-annonce`() {
        showMovie(theme)
        press(Key.DirectionRight)
        focused().assert(labelled("Depuis le début"))
        press(Key.DirectionCenter)
        assertEquals(listOf(0), played)
        moveUntil(Key.DirectionRight, labelled("Bande-annonce"), max = 3)
        press(Key.DirectionCenter)
        assertEquals(1, trailers)
    }

    @Test
    fun `Bas mène à la distribution, OK sur un acteur ouvre sa filmographie`() {
        showMovie(theme)
        moveUntil(Key.DirectionDown, labelled("Timothée Chalamet"), max = 4)
        press(Key.DirectionCenter)
        assertEquals(listOf(500L), persons)
    }

    @Test
    fun `film jamais commencé, le focus est sur Lire`() {
        showMovie(theme, play = startedPlay.copy(resume = Resume()))
        focused().assert(labelled("Lire"))
        press(Key.DirectionCenter)
        assertEquals(listOf(0), played)
    }

    @Test
    fun `film pas encore téléchargé, le focus est sur Télécharger`() {
        showMovie(theme, movie = dune.copy(hasFile = false, file = null), play = null)
        focused().assert(labelled("Télécharger"))
        press(Key.DirectionCenter)
        assertEquals(1, downloads)
        assertEquals(emptyList<Int>(), played)
    }
}

/** Réglages › Thème. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ThemeSettingTest : RemoteHarness() {

    @Test
    fun `une pastille par thème, la coche sur le thème actuel`() {
        showThemeSetting(UiTheme.RAIL)
        UiTheme.entries.forEach { rule.onNode(hasText(it.label, substring = true)).assertExists() }
        rule.onNode(hasText("✓", substring = true) and labelled("Rail")).assertExists()
        rule.onAllNodes(hasText("✓", substring = true)).assertCountEquals(1)
        // Sans focus : la description du thème actuel
        rule.onNode(hasText(UiTheme.RAIL.description)).assertExists()
    }

    @Test
    fun `au focus, la description du thème survolé, OK l'applique`() {
        showThemeSetting(UiTheme.CINEMA)
        moveUntil(Key.DirectionRight, labelled("Mosaïque"), max = 4)
        rule.onNode(hasText(UiTheme.MOSAIC.description)).assertExists()
        assertEquals(null, picked) // survoler ne change rien
        press(Key.DirectionCenter)
        assertEquals(UiTheme.MOSAIC, picked)
        rule.onNode(hasText("✓", substring = true) and labelled("Mosaïque")).assertExists()
    }

    @Test
    fun `sur la TV, pas de mise en garde, au tactile, la mise en page reste celle du téléphone`() {
        showThemeSetting(UiTheme.CINEMA, touch = false)
        rule.onAllNodes(hasText("pour la TV", substring = true)).assertCountEquals(0)
    }

    @Test
    fun themeSettingTouch() {
        showThemeSetting(UiTheme.CINEMA, touch = true)
        rule.onNode(hasText("pour la TV", substring = true)).assertExists()
    }
}
