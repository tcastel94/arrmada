package fr.arrmada.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import fr.arrmada.app.data.UiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
