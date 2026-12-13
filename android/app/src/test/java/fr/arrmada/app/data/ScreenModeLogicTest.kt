package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests du mode écran d'appoint : lancés à chaque build par build-apk.sh. */
class ScreenModeLogicTest {

    @Test
    fun `page de l'ecran sur l'adresse du serveur`() {
        assertEquals("http://192.168.1.10:8420/ecran", ScreenModeLogic.pageUrl("http://192.168.1.10:8420"))
        assertEquals("https://arrmada.example.org/arrmada/ecran", ScreenModeLogic.pageUrl("https://arrmada.example.org/arrmada/"))
        assertNull(ScreenModeLogic.pageUrl(null))
        assertNull(ScreenModeLogic.pageUrl("192.168.1.10:8420")) // pas encore normalisée : refusée
    }

    @Test
    fun `luminosite de Fully vers Android, jamais zero`() {
        assertEquals(1f, ScreenModeLogic.windowBrightness(255), 0.001f)
        assertEquals(40 / 255f, ScreenModeLogic.windowBrightness(40), 0.001f)
        assertEquals(ScreenModeLogic.MIN_BRIGHTNESS, ScreenModeLogic.windowBrightness(0), 0.001f)
        assertEquals(1f, ScreenModeLogic.windowBrightness(999), 0.001f)
    }

    @Test
    fun `cinq touchers en moins de 3 s ouvrent la sortie`() {
        val taps = ScreenModeLogic.CornerTaps()
        assertFalse((0..3).any { taps.tap(it * 500L) })
        assertTrue(taps.tap(2_000))
        // Repart de zéro après le geste
        assertFalse(taps.tap(2_100))
    }

    @Test
    fun `touchers trop espaces ne comptent pas`() {
        val taps = ScreenModeLogic.CornerTaps()
        assertFalse((0..4).any { taps.tap(it * 1_000L) }) // 5 touchers sur 4 s
        assertFalse(taps.tap(4_500)) // les plus anciens sont sortis de la fenêtre
    }
}
