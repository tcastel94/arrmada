package fr.arrmada.app.ui

import android.content.Context
import fr.arrmada.app.data.Prefs
import fr.arrmada.app.data.UiTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Thème choisi dans Réglages : retenu par appareil, Cinéma par défaut. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemePrefsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `appli déjà installée, rien de stocké, c'est Cinéma`() {
        assertEquals(UiTheme.CINEMA, Prefs(context).uiTheme.value)
    }

    @Test
    fun `le thème choisi est relu au lancement suivant`() {
        val prefs = Prefs(context)
        prefs.setUiTheme(UiTheme.RAIL)
        assertEquals(UiTheme.RAIL, prefs.uiTheme.value) // tout de suite, pour redessiner l'appli
        assertEquals(UiTheme.RAIL, Prefs(context).uiTheme.value) // et après un redémarrage
        assertEquals("rail", context.getSharedPreferences("arrmada", Context.MODE_PRIVATE).getString("ui_theme", null))
    }

    @Test
    fun `valeur stockée inconnue, c'est Cinéma`() {
        context.getSharedPreferences("arrmada", Context.MODE_PRIVATE).edit().putString("ui_theme", "neon").commit()
        assertEquals(UiTheme.CINEMA, Prefs(context).uiTheme.value)
    }

    @Test
    fun `oublier l'appairage ne change pas le thème`() {
        val prefs = Prefs(context)
        prefs.setUiTheme(UiTheme.MOSAIC)
        prefs.forgetPairing()
        assertEquals(UiTheme.MOSAIC, Prefs(context).uiTheme.value)
    }
}
