package fr.arrmada.app.ui.player

import fr.arrmada.app.data.UiTheme
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Habillage des cartes sur l'image (Épisode suivant, Passer en 1080p ?) dans
 * les thèmes refaits. Règle des thèmes : le bleu ne sert qu'à ce qui avance
 * (progression, élément actif), jamais à la décoration. Logique pure : pas
 * besoin d'Android.
 */
class OverlayLookTest {

    @Test
    fun `le liseré des cartes n'est jamais bleuté`() {
        listOf(UiTheme.CINEMA, UiTheme.RAIL, UiTheme.MOSAIC).forEach { theme ->
            val edge = overlayLook(theme).edge
            // Gris neutre : rouge, vert et bleu à égalité (seule l'opacité varie)
            assertTrue("liseré bleuté en $theme : $edge", edge.red == edge.green && edge.green == edge.blue)
        }
    }
}
