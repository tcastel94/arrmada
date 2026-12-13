package fr.arrmada.app.ui.player

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextLayoutResult
import fr.arrmada.app.RemoteHarness
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.theme.ArrMadaTheme
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Cartes de piste (onglet Sous-titres, Réglages audio) : avec la police de
 * chaque thème, les plus longs détails réels tiennent sans « … ». La police
 * condensée d'avant la 2.15 était plus étroite : « Audiodescription · Dolby
 * Digital · Stéréo » devenait « … · Sté… » en Cinéma.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TrackCardsTest(private val theme: UiTheme) : RemoteHarness() { // activité de test déclarée, règle Compose

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = UiTheme.entries.map { arrayOf<Any>(it) }
    }

    /** Détails parmi les plus longs que l'appli affiche réellement (pistes Jellyfin, pistes du fichier). */
    private val choices = listOf(
        TrackChoice("Français", "Audiodescription · Dolby Digital · Stéréo", selected = false, supported = true, group = null, index = 0),
        TrackChoice("Anglais", "Dolby Atmos · Dolby TrueHD · 7.1", selected = true, supported = true, group = null, index = 1),
        TrackChoice("Français", "VFQ · DTS-HD · 7.1", selected = false, supported = false, group = null, index = 2), // + « · non lisible ici »
    )

    @Test
    fun `aucun détail de piste n'est coupé`() {
        showCards()
        choices.forEach { choice ->
            val shown = if (choice.supported) choice.detail else "${choice.detail} · non lisible ici"
            // Arbre non fusionné : la carte (bouton) fusionne ses textes, on veut la ligne de détail elle-même
            val node = rule.onNode(hasText(shown), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            // « … » posé par la mise en page (une ligne au plus) ou texte qui sort de la carte
            assertFalse("« $shown » coupé en ${theme.label}", layout.isLineEllipsized(0) || layout.hasVisualOverflow)
        }
    }

    @Test
    fun `la carte a la taille du thème`() {
        showCards()
        // Planches de la refonte : Cinéma 280 × 64, Mosaïque 280 × 72 ; Rail et Classique 260 × 66
        val (width, height) = when (theme) {
            UiTheme.CINEMA -> 280.dp to 64.dp
            UiTheme.MOSAIC -> 280.dp to 72.dp
            UiTheme.RAIL, UiTheme.CLASSIC -> 260.dp to 66.dp
        }
        rule.onNode(hasClickAction() and hasText("Audiodescription", substring = true))
            .assertWidthIsEqualTo(width)
            .assertHeightIsEqualTo(height)
    }

    // Nom ASCII : un lambda composable dans une méthode au nom accentué donne un nom de classe que le build refuse
    private fun showCards() {
        rule.setContent { ArrMadaTheme(theme) { TracksPanel(choices, allowOff = false, onSelect = {}) } }
    }
}
