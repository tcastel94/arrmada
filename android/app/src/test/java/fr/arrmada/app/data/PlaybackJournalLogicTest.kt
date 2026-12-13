package fr.arrmada.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Journal de lecture : lignes horodatées, file bornée, signaux répétés résumés. */
class PlaybackJournalLogicTest {

    @Test
    fun `ligne horodatee, temps ecoule et position dans le titre`() {
        val buffer = JournalBuffer()
        buffer.add(elapsedMs = 83_456, positionMs = 725_000, text = "décodeur son : c2.android.aac.decoder")
        buffer.add(elapsedMs = 500, positionMs = null, text = "ampli : préréglage appliqué")
        assertEquals(
            listOf("+01:23.4 [12:05] décodeur son : c2.android.aac.decoder", "+00:00.5 ampli : préréglage appliqué"),
            buffer.drain(),
        )
    }

    @Test
    fun `position au-dela d'une heure, et position inconnue`() {
        assertEquals("1:02:05", JournalBuffer.clock(3_725_000))
        assertEquals("00:00", JournalBuffer.clock(-5))
        val buffer = JournalBuffer()
        buffer.add(0, -1, "lecture arrêtée") // position inconnue du lecteur : pas de crochets
        assertEquals(listOf("+00:00.0 lecture arrêtée"), buffer.drain())
    }

    @Test
    fun `une ligne tient sur une ligne, et reste courte`() {
        val buffer = JournalBuffer()
        buffer.add(0, null, "erreur\nsur deux lignes " + "x".repeat(1000))
        val line = buffer.drain().single()
        assertTrue("\n" !in line)
        assertEquals(JournalBuffer.MAX_LINE_LENGTH, line.length)
    }

    @Test
    fun `file bornee, les plus anciennes tombent et c'est dit`() {
        val buffer = JournalBuffer(max = 3)
        for (i in 1..5) buffer.add(i * 1000L, null, "ligne $i")
        assertEquals(3, buffer.size())
        assertEquals(
            listOf("… 2 lignes plus anciennes non gardées", "+00:03.0 ligne 3", "+00:04.0 ligne 4", "+00:05.0 ligne 5"),
            buffer.drain(),
        )
    }

    @Test
    fun `vider la file, le rapport suivant ne renvoie pas les memes lignes`() {
        val buffer = JournalBuffer()
        buffer.add(0, null, "début")
        assertEquals(1, buffer.drain().size)
        assertEquals(emptyList<String>(), buffer.drain())
        buffer.add(1000, null, "suite")
        assertEquals(listOf("+00:01.0 suite"), buffer.drain())
    }

    @Test
    fun `signal repete, une ligne toutes les 10 s avec le nombre passe sous silence`() {
        val buffer = JournalBuffer()
        buffer.addRare("images", 1_000, null, "images sautées : 12")
        buffer.addRare("images", 2_000, null, "images sautées : 30")
        buffer.addRare("images", 9_000, null, "images sautées : 8")
        buffer.addRare("son", 9_500, null, "trou dans le son") // autre famille : pas concernée
        buffer.addRare("images", 11_000, null, "images sautées : 15")
        assertEquals(
            listOf(
                "+00:01.0 images sautées : 12",
                "+00:09.5 trou dans le son",
                "+00:11.0 images sautées : 15 (+2 autres entre-temps)",
            ),
            buffer.drain(),
        )
    }
}
