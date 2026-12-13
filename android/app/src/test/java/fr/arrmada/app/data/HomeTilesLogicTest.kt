package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** Tuiles « Ce soir » et « Téléchargements » de l'accueil, ligne « Reste… · fini vers… ». */
class HomeTilesLogicTest {

    private val now = LocalDateTime.of(2026, 12, 11, 20, 47)

    /** Titre jamais vu dont il reste [seconds] à regarder. */
    private fun row(title: String, seconds: Int) = TonightLogic.Row(title, "", TonightLogic.Group.FRESH, seconds, null, null)

    @Test
    fun `ce soir, l'horaire ouvert d'office et les trois premiers titres qui tiennent`() {
        val tile = HomeTilesLogic.tonight(listOf(row("Long", 4 * 3600), row("Dune", 5220), row("Up", 3600), row("Heat", 7000), row("Tenet", 6000)), now)
        assertEquals("Avant 23:00", tile.slot) // le même que l'écran Ce soir à 20:47
        assertEquals(listOf("Dune", "Up", "Heat"), tile.picks.map { it.title }) // ordre de l'écran, « Long » écarté
        assertEquals("Dune · fini vers 22:14", tile.line)
    }

    @Test
    fun `ce soir, rien ne tient`() {
        val tile = HomeTilesLogic.tonight(listOf(row("Long", 4 * 3600)), now)
        assertEquals("Avant 23:00", tile.slot)
        assertEquals(emptyList<TonightLogic.Row>(), tile.picks)
        assertEquals("Rien ne tient avant 23:00", tile.line)
        assertEquals("Rien ne tient avant 23:00", HomeTilesLogic.tonight(emptyList(), now).line)
    }

    @Test
    fun `téléchargements, le premier de la file et son heure d'arrivée`() {
        val tile = HomeTilesLogic.downloads(listOf(QueueItem(title = "Oppenheimer", progress = 64.0, timeLeft = "00:13:00"), QueueItem(title = "Tenet")), now)
        assertEquals(2, tile.count)
        assertEquals("2 en cours", tile.headline)
        assertEquals("Oppenheimer", tile.title)
        assertEquals(0.64f, tile.progress)
        assertEquals("prêt vers 21:02", tile.ready) // 20:47 + 13 min + 2 min d'import, comme l'écran Téléchargements
        assertEquals("Oppenheimer", tile.first?.title)
    }

    @Test
    fun `téléchargements, file vide`() {
        val tile = HomeTilesLogic.downloads(emptyList(), now)
        assertEquals(0, tile.count)
        assertEquals("Rien en cours", tile.headline)
        assertNull(tile.title)
        assertNull(tile.progress)
        assertNull(tile.ready)
    }

    @Test
    fun `téléchargements, file imparfaite`() {
        // Durée illisible, progression au-delà de 100 % : la tuile s'affiche quand même
        val odd = HomeTilesLogic.downloads(listOf(QueueItem(title = "X", progress = 140.0, timeLeft = "bientôt")), now)
        assertEquals("1 en cours", odd.headline)
        assertNull(odd.ready)
        assertEquals(1f, odd.progress)
        // Durée absente, ou nulle (téléchargement fini, import en attente) : pas d'heure annoncée
        assertNull(HomeTilesLogic.downloads(listOf(QueueItem(title = "Y", progress = 10.0)), now).ready)
        assertNull(HomeTilesLogic.downloads(listOf(QueueItem(title = "Z", progress = 100.0, timeLeft = "00:00:00")), now).ready)
        // Plus d'un jour : format « jours.heures:minutes:secondes » de Radarr
        assertEquals("prêt vers 22:49", HomeTilesLogic.downloads(listOf(QueueItem(title = "Gros", timeLeft = "1.02:00:00")), now).ready)
    }

    @Test
    fun `reste et heure de fin`() {
        assertEquals("Reste 1 h 12 · fini vers 21:59", HomeTilesLogic.remaining(2530, 2530 + 4320, now))
        assertEquals("Reste 34 min · fini vers 21:21", HomeTilesLogic.remaining(0, 2040, now))
        assertNull(HomeTilesLogic.remaining(100, 0, now)) // durée inconnue
        assertNull(HomeTilesLogic.remaining(500, 500, now)) // plus rien à voir
    }
}
