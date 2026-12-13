package fr.arrmada.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import fr.arrmada.app.data.AmpDevice
import fr.arrmada.app.data.SoundAdvisor
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.data.EpisodeInfo
import fr.arrmada.app.data.Recap
import fr.arrmada.app.data.TraktStep
import fr.arrmada.app.ui.player.PlayRequest
import fr.arrmada.app.ui.player.RatingCard
import fr.arrmada.app.ui.player.RecapScreen
import fr.arrmada.app.ui.player.UpNext
import fr.arrmada.app.ui.player.UpNextCard
import fr.arrmada.app.data.Quality
import fr.arrmada.app.ui.theme.ArrMadaTheme
import fr.arrmada.app.ui.player.AudioContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/*
 * Menu pause à la télécommande, dans les quatre thèmes : seul l'habillage
 * change d'un thème à l'autre, les touches et l'ordre du focus restent ceux
 * d'aujourd'hui (focus de départ sur Reprendre, Bas vers les onglets puis la
 * rangée, Retour qui referme un panneau sans quitter la lecture).
 */

/** Ce que la télécommande doit permettre dans le menu pause, quel que soit le thème. */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PauseRemoteTest(private val theme: UiTheme) : RemoteHarness() {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = UiTheme.entries.map { arrayOf<Any>(it) }
    }

    @Test
    fun `au départ le focus est sur Reprendre, OK reprend`() {
        showPause(theme)
        focused().assert(labelled("Reprendre"))
        press(Key.DirectionCenter)
        assertEquals(1, resumedPause)
    }

    @Test
    fun `Bas mène aux onglets puis aux chapitres, OK saute au chapitre`() {
        showPause(theme)
        press(Key.DirectionDown)
        focused().assert(labelled("Chapitres"))
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(1, seeks.size)
        assertTrue("saut au début d'un chapitre, pas ${seeks.single()}", seeks.single() in pausePlay.chapters.map { it.start })
    }

    @Test
    fun `Sous-titres ouvre son panneau avec le focus dedans, Retour rend le focus au bouton`() {
        showPause(theme)
        moveUntil(Key.DirectionRight, labelled("Sous-titres"), max = 4)
        press(Key.DirectionCenter)
        // Premier choix du panneau : « Aucun · Sous-titres désactivés »
        focused().assert(labelled("Sous-titres désactivés"))
        back()
        focused().assert(labelled("Sous-titres"))
        rule.onNode(labelled("Sous-titres désactivés")).assertDoesNotExist()
        rule.onAllNodes(labelled("Reprendre")).fetchSemanticsNodes().isNotEmpty().let { assertTrue("le menu pause reste affiché", it) }
    }

    @Test
    fun `Audio ouvre les Réglages audio, Retour revient sur le bouton Audio`() {
        showPause(theme)
        moveUntil(Key.DirectionRight, labelled("Audio"), max = 3)
        press(Key.DirectionCenter)
        rule.onNode(hasText("Piste audio", ignoreCase = true)).assertExists()
        back()
        focused().assert(labelled("Audio"))
        rule.onNode(hasText("Piste audio", ignoreCase = true)).assertDoesNotExist()
    }

    @Test
    fun `Haut depuis les onglets revient sur les réglages`() {
        showPause(theme)
        press(Key.DirectionDown)
        focused().assert(labelled("Chapitres"))
        press(Key.DirectionUp)
        focused().assert(labelled("Reprendre"))
    }

    @Test
    fun `Haut depuis la rangée revient sur les onglets`() {
        showPause(theme)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        // Trois chapitres plus à droite : plus aucun onglet juste au-dessus (ils sont à gauche)
        press(Key.DirectionRight, times = 3)
        press(Key.DirectionUp)
        focused().assert(labelled("Chapitres"))
    }

    @Test
    fun `sans chapitres, le premier onglet est Infos`() {
        showPause(theme, chapters = false)
        press(Key.DirectionDown)
        focused().assert(labelled("Infos"))
    }

    @Test
    fun `une seule qualité, pas de bouton Qualité`() {
        showPause(theme, quality = false)
        rule.onAllNodes(labelled("Qualité")).assertCountEquals(0)
        focused().assert(labelled("Reprendre"))
    }

    /** Panneau ouvert, Retour le referme sans quitter la lecture : le rappel en haut le dit. */
    @Test
    fun `panneau ouvert, le rappel de Retour dit qu'il ferme le panneau`() {
        showPause(theme)
        val quit = hasText("quitter la lecture", substring = true, ignoreCase = true)
        val close = hasText("fermer le panneau", substring = true, ignoreCase = true)
        rule.onNode(quit).assertExists()
        moveUntil(Key.DirectionRight, labelled("Sous-titres"), max = 4)
        press(Key.DirectionCenter)
        rule.onNode(close).assertExists()
        rule.onAllNodes(quit).assertCountEquals(0)
        back()
        rule.onNode(quit).assertExists()
        rule.onAllNodes(close).assertCountEquals(0)
    }

    @Test
    fun `Qualité ouvre son panneau sur la qualité lue, Retour rend le focus au bouton`() {
        showPause(theme)
        moveUntil(Key.DirectionRight, labelled("Qualité"), max = 5)
        press(Key.DirectionCenter)
        focused().assert(labelled("Original"))
        back()
        focused().assert(labelled("Qualité"))
    }

    @Test
    fun `Haut depuis un choix du panneau revient sur son bouton`() {
        showPause(theme)
        moveUntil(Key.DirectionRight, labelled("Sous-titres"), max = 4)
        press(Key.DirectionCenter)
        focused().assert(labelled("Sous-titres désactivés"))
        press(Key.DirectionUp)
        focused().assert(labelled("Sous-titres"))
    }

    @Test
    fun `Haut depuis la distribution revient sur l'onglet Distribution`() {
        showPause(theme)
        press(Key.DirectionDown) // Reprendre → onglets
        moveUntil(Key.DirectionRight, labelled("Distribution"), max = 4)
        press(Key.DirectionDown) // l'acteur le plus proche à l'écran
        // Le premier acteur, loin sous l'onglet : Haut doit quand même y remonter
        moveUntil(Key.DirectionLeft, labelled("Timothée Chalamet"), max = 3)
        focused().assert(labelled("Timothée Chalamet"))
        press(Key.DirectionUp)
        focused().assert(labelled("Distribution"))
    }

    @Test
    fun `OK sur un acteur ouvre sa filmographie, Retour revient sur l'acteur`() {
        showPause(theme, withRepository = true)
        press(Key.DirectionDown)
        moveUntil(Key.DirectionRight, labelled("Distribution"), max = 4)
        press(Key.DirectionDown) // l'acteur le plus proche à l'écran
        // Deuxième acteur : au retour, le focus doit revenir sur lui, pas sur celui du départ
        moveUntil(Key.DirectionLeft, labelled("Rebecca Ferguson"), max = 3)
        focused().assert(labelled("Rebecca Ferguson"))
        press(Key.DirectionCenter)
        rule.onAllNodes(labelled("Reprendre")).assertCountEquals(0) // le menu laisse place à la filmographie
        back()
        focused().assert(labelled("Rebecca Ferguson"))
    }
}

/**
 * Habillage des thèmes refaits (Cinéma, Rail, Mosaïque) : ce que les
 * maquettes validées promettent et qu'une capture ne prouve pas seule.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PauseThemeTest(private val theme: UiTheme) : RemoteHarness() {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(UiTheme.CINEMA, UiTheme.RAIL, UiTheme.MOSAIC).map { arrayOf<Any>(it) }
    }

    /**
     * Menu ouvert longtemps (pause thé) : l'heure en haut, « fini vers » et
     * « Fin à » suivent la pendule au lieu de rester sur l'heure d'ouverture.
     */
    @Test
    fun `l'heure et la fin avancent pendant la pause`() {
        var wall = evening // 20:47
        showPause(theme, wallClock = { wall })
        rule.onNode(hasText("20:47")).assertExists()
        wall = evening.plusMinutes(18) // 21:05
        rule.mainClock.advanceTimeBy(16_000) // la pendule se relit toutes les 15 s
        rule.waitForIdle()
        rule.onNode(hasText("21:05")).assertExists()
        rule.onNode(hasText("20:47")).assertDoesNotExist()
        // 21:05 + 1 h 52 min 50 s restantes : fin vers 22:58 (et plus 22:40)
        rule.onAllNodes(hasText("22:58", substring = true)).fetchSemanticsNodes().let {
            assertTrue("fin pas recalculée en ${theme.label}", it.isNotEmpty())
        }
        rule.onAllNodes(hasText("22:40", substring = true)).assertCountEquals(0)
    }

    /** Onglet Distribution : le nom de chaque acteur se lit en entier (deux lignes au besoin), sans « … ». */
    @Test
    fun `distribution, les noms des acteurs en entier`() {
        showPause(theme)
        press(Key.DirectionDown) // Reprendre → onglets
        moveUntil(Key.DirectionRight, labelled("Distribution"), max = 4)
        press(Key.DirectionDown) // dans la distribution
        listOf("Timothée Chalamet", "Rebecca Ferguson").forEach { name ->
            val layout = textLayout(name)
            val cut = (0 until layout.lineCount).any { layout.isLineEllipsized(it) } || layout.didOverflowHeight
            assertTrue("« $name » coupé en ${theme.label}", !cut)
        }
    }

    /**
     * Trois valeurs longues à la fois : chaque pastille garde son nom entier et
     * le début de sa valeur ; la dernière n'est plus écrasée par les autres.
     */
    @Test
    fun `cinéma, des valeurs longues n'écrasent pas la dernière pastille`() {
        assumeTrue("pastilles : Cinéma seulement", theme == UiTheme.CINEMA)
        showPause(theme, tracks = longTracks(), currentQuality = Quality.HD_HDR)
        val width = rule.onRoot().fetchSemanticsNode().size.width
        val minValue = with(rule.density) { 48.dp.toPx() } // six ou sept lettres avant « … »
        listOf("Commentaire audio du réalisateur", "Sous-titres pour sourds et malentendants", "1080p HDR · 20 Mb/s").forEach { value ->
            // Le texte de la valeur lui-même, pas la pastille qui regroupe nom et valeur
            val node = rule.onNode(hasText(value), useUnmergedTree = true).fetchSemanticsNode()
            assertTrue("« $value » réduite à ${node.size.width} px", node.size.width >= minValue)
            assertTrue("« $value » sort de l'écran", node.positionInRoot.x + node.size.width <= width)
        }
        listOf("Reprendre", "Audio", "Sous-titres", "Qualité").forEach { label ->
            assertTrue("nom « $label » rogné", !textLayout(label).hasVisualOverflow)
        }
    }

    @Test
    fun `chaque réglage affiche sa valeur`() {
        showPause(theme)
        // Piste VFF lue, sous-titres PGS français affichés, original lu
        rule.onNode(hasClickAction() and labelled("Audio") and labelled("Français")).assertExists()
        rule.onNode(hasClickAction() and labelled("Sous-titres") and labelled("Français")).assertExists()
        rule.onNode(hasClickAction() and labelled("Qualité") and labelled("Original")).assertExists()
    }

    @Test
    fun `le surtitre n'est pas bleu`() {
        assumeTrue("le Rail a un fil, pas de surtitre", theme != UiTheme.RAIL)
        showPause(theme)
        val kicker = "FILM · SCIENCE-FICTION · 2021"
        val shown = kickerText(kicker)
        assertTrue("surtitre bleu en ${theme.label}", blueness(shown) < 40)
    }

    @Test
    fun `vidéo hors médiathèque, le nom du fichier et le focus sur Reprendre`() {
        showPause(theme, meta = null)
        rule.onNode(hasText("Dune", ignoreCase = true)).assertExists()
        focused().assert(labelled("Reprendre"))
    }

    @Test
    fun `rail, l'affiche et le fil du titre`() {
        assumeTrue("affiche et fil : Rail seulement", theme == UiTheme.RAIL)
        showPause(theme)
        rule.onNode(hasText("Films › Science-fiction")).assertExists()
        rule.onNode(hasContentDescription("Dune")).assertExists()
    }

    @Test
    fun `mosaïque, la tuile Reprendre dit le chapitre en cours`() {
        assumeTrue("chapitre sur Reprendre : Mosaïque seulement", theme == UiTheme.MOSAIC)
        showPause(theme)
        // 42:10 tombe dans le chapitre 3 (de 38:20 à 57:30)
        rule.onNode(hasClickAction() and labelled("Reprendre") and labelled("Chapitre 3 · L’épreuve du Gom Jabbar")).assertExists()
    }

    @Test
    fun `mosaïque sans chapitres, la tuile Reprendre dit où l'on en est`() {
        assumeTrue("chapitre sur Reprendre : Mosaïque seulement", theme == UiTheme.MOSAIC)
        showPause(theme, chapters = false)
        rule.onNode(hasClickAction() and labelled("Reprendre") and labelled("À 42:10")).assertExists()
    }

    @Test
    fun `les Réglages audio nomment le titre`() {
        showPause(theme, audioOpen = true)
        rule.onNode(hasText("Dune", ignoreCase = true)).assertExists()
    }

    @Test
    fun `mosaïque, la tuile de la pièce montre les enceintes`() {
        assumeTrue("tuile de la pièce : Mosaïque seulement", theme == UiTheme.MOSAIC)
        val audio = AudioContext(
            "Salle de cinéma · enceintes 7.2.2", hasAmp = true,
            advice = SoundAdvisor.advise(SoundAdvisor.layout("7.2.2"), null), auto = true,
            place = "Salle de cinéma", speakers = "7.2.2",
        )
        showPause(theme, audioOpen = true, audio = audio)
        // « 7.2.2 » seul, en grands chiffres (ailleurs il n'est que dans « … · enceintes 7.2.2 »)
        rule.onNode(hasText("7.2.2")).assertExists()
    }

    @Test
    fun `tous les réglages de l'ampli tiennent dans la largeur de l'écran`() {
        val audio = AudioContext(
            "Salle de cinéma · enceintes 7.2.2", hasAmp = true,
            advice = SoundAdvisor.advise(SoundAdvisor.layout("7.2.2"), null), auto = true,
            place = "Salle de cinéma", speakers = "7.2.2",
        )
        val amp = AmpDevice(name = "Yamaha RX-A6A", online = true, power = "on", volumePct = 58, actualDb = -26.5,
            soundProgram = "surr_decoder", dialogLevel = 1, adaptiveDrc = false, extraBass = true, subwooferVolume = 2)
        showPause(theme, audioOpen = true, audio = audio, amp = amp)
        val width = rule.onRoot().fetchSemanticsNode().size.width
        // Dernière pastille de chaque groupe : si elle tient, le groupe tient (la page défile en hauteur, pas en largeur)
        listOf("Spectacle", "Muet", "+3", "Désactivé", "Neutre").forEach { label ->
            val chips = rule.onAllNodes(hasText(label) and hasClickAction(), useUnmergedTree = false).fetchSemanticsNodes(atLeastOneRootRequired = true)
            assertTrue("« $label » absent en ${theme.label}", chips.isNotEmpty())
            // Une rangée trop étroite n'envoie pas la dernière pastille dehors : elle l'écrase
            val minWidth = with(rule.density) { 32.dp.toPx() } // « +3 » fait 47 dp ; écrasée, une pastille tombe à 0
            chips.forEach { chip ->
                assertTrue("« $label » écrasée en ${theme.label} (${chip.size.width} px)", chip.size.width >= minWidth)
                // positionInRoot + taille : boundsInRoot serait rogné au bord de l'écran et passerait toujours
                assertTrue("« $label » sort de l'écran en ${theme.label}", chip.positionInRoot.x + chip.size.width <= width)
            }
        }
    }

    @Test
    fun `les trois onglets tiennent dans l'écran`() {
        showPause(theme)
        val width = rule.onRoot().fetchSemanticsNode().size.width
        listOf("Chapitres", "Infos", "Distribution").forEach { label ->
            val tab = rule.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode()
            assertTrue("onglet « $label » hors de l'écran en ${theme.label}", tab.positionInRoot.x + tab.size.width <= width)
            assertTrue("onglet « $label » démesuré en ${theme.label}", tab.size.width < width / 3)
        }
    }

    @Test
    fun `une seule heure de fin à l'écran`() {
        showPause(theme)
        // « fini vers 22:40 » et « Fin à 22:40 » : la même minute partout
        val clocks = rule.onAllNodes(hasText("fin", substring = true, ignoreCase = true), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } }
            .flatMap { Regex("""[Ff]in[ia]? (?:vers|à) (\d\d:\d\d)""").findAll(it).map { m -> m.groupValues[1] }.toList() }
        assertTrue("aucune heure de fin affichée", clocks.isNotEmpty())
        assertEquals("heures de fin différentes : $clocks", 1, clocks.toSet().size)
    }

    /** Le surtitre tel qu'il est écrit à l'écran (Cinéma et Mosaïque l'écrivent en capitales). */
    private fun kickerText(kicker: String): String =
        rule.onAllNodes(hasText(kicker, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes()
            .first().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
}

/**
 * Cartes posées sur l'image pendant la lecture, note Trakt de fin et
 * « Précédemment dans », dans chaque thème (planches « Pendant la lecture »).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class OverlayThemeTest(private val theme: UiTheme) : RemoteHarness() {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = UiTheme.entries.map { arrayOf<Any>(it) }
    }

    private var rated: Int? = null

    // Noms ASCII : un lambda composable dans une méthode au nom accentué donne un nom de classe que le build refuse
    private fun showUpNext() {
        val next = UpNext(PlayRequest("episode", 280619, 2, 5), "S02E05", "Apogée", "https://img/next")
        rule.setContent { ArrMadaTheme(theme) { UpNextCard(next, 7, absolute = { it }, show = "The Expanse") } }
        rule.waitForIdle()
    }

    private fun showRating() {
        rule.setContent {
            ArrMadaTheme(theme) {
                RatingCard(
                    TraktStep("movie", "Ce film"), position = 0, count = 1,
                    onRate = { rated = it }, onSkip = {},
                    title = "Dune", poster = "https://img/poster-dune",
                )
            }
        }
        rule.waitForIdle()
    }

    private fun showRecap() {
        val previous = EpisodeInfo(seasonNumber = 2, episodeNumber = 4, title = "Retour sur Cérès", overview = "Holden revient sur Cérès.")
        val recap = Recap(seriesTitle = "The Expanse", previous = previous, awayDays = 12, fanart = "https://img/fanart-expanse")
        rule.setContent { ArrMadaTheme(theme) { RecapScreen(recap, "S02E05", { it }, onStart = {}, onReplayPrevious = {}, onExit = {}) } }
        rule.waitForIdle()
    }

    @Test
    fun `épisode suivant nomme la série`() {
        assumeTrue("Classique inchangé", theme != UiTheme.CLASSIC)
        showUpNext()
        rule.onNode(hasText("The Expanse", substring = true)).assertExists()
    }

    /**
     * « Retour · Non merci » doit se lire en entier : une carte trop étroite
     * rogne le libellé (« Retour No ») ou l'écrase à 0 px.
     */
    @Test
    fun `épisode suivant, les touches tiennent dans la carte`() {
        showUpNext()
        val node = rule.onNode(hasText("Non merci")).fetchSemanticsNode()
        val layout = textLayout("Non merci")
        assertTrue("« Non merci » rogné en $theme", !layout.hasVisualOverflow)
        assertTrue("« Non merci » écrasé en $theme (${node.size.width} px)", node.size.width >= layout.size.width)
    }

    @Test
    fun `note Trakt, flèches et OK notent comme avant`() {
        showRating()
        press(Key.DirectionRight, times = 4) // 4 demi-étoiles : 2 étoiles
        press(Key.DirectionCenter)
        assertEquals(4, rated)
    }

    @Test
    fun `mosaïque, la note en grand`() {
        assumeTrue("note en grand : Mosaïque seulement", theme == UiTheme.MOSAIC)
        showRating()
        press(Key.DirectionRight, times = 8)
        rule.onNode(hasText("4")).assertExists()
        rule.onNode(hasText("sur 5", substring = true)).assertExists()
    }

    @Test
    fun `précédemment dans, surtitre gris`() {
        assumeTrue("Classique inchangé", theme != UiTheme.CLASSIC)
        showRecap()
        assertTrue("surtitre bleu en ${theme.label}", blueness("Précédemment dans The Expanse") < 40)
    }
}
