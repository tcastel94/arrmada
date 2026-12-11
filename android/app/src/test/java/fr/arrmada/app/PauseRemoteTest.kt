package fr.arrmada.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import fr.arrmada.app.data.UiTheme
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
    fun `les trois onglets tiennent dans l'écran`() {
        showPause(theme)
        val width = rule.onRoot().fetchSemanticsNode().size.width
        listOf("Chapitres", "Infos", "Distribution").forEach { label ->
            val tab = rule.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode()
            assertTrue("onglet « $label » hors de l'écran en ${theme.label}", tab.boundsInRoot.right <= width)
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
