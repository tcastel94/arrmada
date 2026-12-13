package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Thème de l'interface : lecture tolérante de la valeur stockée. */
class UiThemeTest {

    @Test
    fun `rien de stocké ou valeur inconnue, c'est Cinéma`() {
        assertEquals(UiTheme.CINEMA, UiTheme.parse(null))
        assertEquals(UiTheme.CINEMA, UiTheme.parse(""))
        assertEquals(UiTheme.CINEMA, UiTheme.parse("neon")) // thème d'une version plus récente, ou fichier abîmé
    }

    @Test
    fun `chaque thème se relit par son identifiant`() {
        assertEquals(UiTheme.MOSAIC, UiTheme.parse("mosaic"))
        UiTheme.entries.forEach { assertEquals(it, UiTheme.parse(it.id)) }
        assertEquals(listOf("cinema", "rail", "mosaic", "classic"), UiTheme.entries.map { it.id })
        assertEquals(listOf("Cinéma", "Rail", "Mosaïque", "Classique"), UiTheme.entries.map { it.label })
    }
}
