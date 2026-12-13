package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un seul lecteur vidéo à la fois : quand créer celui de l'épisode suivant. */
class PlayerGateLogicTest {

    private val now = 5_000_000L

    @Test
    fun `premiere lecture depuis le lancement de l'appli, aucune attente`() {
        assertEquals(0L, PlayerGateLogic.waitMs(openPlayers = 0, lastClosedAtMs = 0, nowMs = now))
    }

    @Test
    fun `l'ancien lecteur n'est pas encore libere, on attend`() {
        assertEquals(PlayerGateLogic.POLL_MS, PlayerGateLogic.waitMs(openPlayers = 1, lastClosedAtMs = 0, nowMs = now))
        // Même s'il vient d'en être libéré un autre (bande-annonce + épisode)
        assertEquals(PlayerGateLogic.POLL_MS, PlayerGateLogic.waitMs(openPlayers = 1, lastClosedAtMs = now - 10_000, nowMs = now))
    }

    @Test
    fun `lecteur tout juste libere, delai de grace avant le suivant`() {
        assertEquals(PlayerGateLogic.SETTLE_MS, PlayerGateLogic.waitMs(0, lastClosedAtMs = now, nowMs = now))
        assertEquals(150L, PlayerGateLogic.waitMs(0, lastClosedAtMs = now - 250, nowMs = now))
        assertEquals(0L, PlayerGateLogic.waitMs(0, lastClosedAtMs = now - PlayerGateLogic.SETTLE_MS, nowMs = now))
    }

    @Test
    fun `lecteur libere depuis longtemps, aucune attente`() {
        assertEquals(0L, PlayerGateLogic.waitMs(0, lastClosedAtMs = now - 60_000, nowMs = now))
    }

    @Test
    fun `horloge incoherente, jamais plus que le delai de grace`() {
        assertEquals(PlayerGateLogic.SETTLE_MS, PlayerGateLogic.waitMs(0, lastClosedAtMs = now + 3_600_000, nowMs = now))
    }

    @Test
    fun `l'attente est bornee, la lecture part quand meme`() {
        assertFalse(PlayerGateLogic.giveUp(PlayerGateLogic.MAX_WAIT_MS - 1))
        assertTrue(PlayerGateLogic.giveUp(PlayerGateLogic.MAX_WAIT_MS))
    }
}
