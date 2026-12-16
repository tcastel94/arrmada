package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Avance chargée par le lecteur : jamais plus que ce que la mémoire de l'appli supporte. */
class PlayerMemoryLogicTest {

    private val mb = 1024L * 1024

    @Test
    fun `192 Mo comme sur la Shield, l'avance s'arrete au tiers`() {
        // Panne du 16/12/2026 : 144 Mo d'avance visés dans 192 Mo, mémoire pleine toutes les 65 s
        assertEquals((64 * mb).toInt(), PlayerMemoryLogic.bufferBytes(192 * mb))
    }

    @Test
    fun `grande memoire, l'avance habituelle de Media3 et pas plus`() {
        assertEquals(PlayerMemoryLogic.MAX_BUFFER_BYTES, PlayerMemoryLogic.bufferBytes(512 * mb))
        // Aucune limite (Long.MAX_VALUE) : pas de débordement
        assertEquals(PlayerMemoryLogic.MAX_BUFFER_BYTES, PlayerMemoryLogic.bufferBytes(Long.MAX_VALUE))
    }

    @Test
    fun `avance a 20 Mb par seconde, encore plus de 20 secondes sur 192 Mo`() {
        val seconds = PlayerMemoryLogic.bufferBytes(192 * mb) * 8L / 20_640_000
        assertTrue("$seconds s", seconds >= 20)
    }
}
