package fr.arrmada.app.ui.detail

import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.data.Ratings
import fr.arrmada.app.data.Resume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * Ce que les quatre gabarits de la fiche film affichent en commun : la
 * ligne des faits, où reprendre, ce qu'il reste à voir, les notes.
 */
class MoviePartsTest {

    private val now = LocalDateTime.of(2026, 12, 11, 20, 47)

    private val dune = MovieDetail(
        id = 1, title = "Dune", year = 2021, runtime = 155, certification = "Tous publics", hasFile = true,
        genres = listOf("Science-fiction", "Aventure", "Drame", "Action"),
        ratings = Ratings(tmdb = 7.8, imdb = 8.0, rottenTomatoes = 83.0),
    )

    private fun view(play: PlayInfo?, movie: MovieDetail = dune) = MovieView(movie, play, { it }, onPlay = { _, _ -> }, now = now)

    private fun started(position: Int, duration: Int = 9300, watched: Boolean = false) =
        PlayInfo(status = "ok", duration = duration, resume = Resume(position = position, watched = watched))

    @Test
    fun `ligne des faits, année, durée, classification, trois genres au plus`() {
        assertEquals("2021  ·  2 h 35  ·  Tous publics  ·  Science-fiction, Aventure, Drame", movieMeta(dune))
    }

    @Test
    fun `ligne des faits, un film de moins d'une heure est donné en minutes, les trous sautent`() {
        assertEquals("45 min", movieMeta(MovieDetail(title = "Court", runtime = 45)))
        assertEquals("", movieMeta(MovieDetail(title = "Inconnu")))
    }

    @Test
    fun `film commencé, on sait où reprendre et quand ce sera fini`() {
        val v = view(started(2530))
        assertEquals(2530, v.resumeAt)
        assertTrue(v.playable)
        assertEquals(2530f / 9300f, v.progress!!, 0.0001f)
        assertEquals("Reste 1 h 52 · fini vers 22:40", v.remaining()) // 20:47 + 1 h 52 min 50 s
    }

    @Test
    fun `durée inconnue de Jellyfin, celle de la fiche sert de repli`() {
        // 155 min de la fiche = 9300 s : même résultat que ci-dessus
        assertEquals("Reste 1 h 52 · fini vers 22:40", view(started(2530, duration = 0)).remaining())
        // Aucune durée nulle part : on ne dit rien plutôt qu'une heure fausse
        val unknown = view(started(2530, duration = 0), dune.copy(runtime = null))
        assertNull(unknown.remaining())
        assertNull(unknown.progress)
        assertEquals(2530, unknown.resumeAt) // on peut quand même reprendre
    }

    @Test
    fun `film pas commencé ou déjà vu, rien à reprendre`() {
        listOf(view(started(0)), view(started(9000, watched = true)), view(null)).forEach { v ->
            assertNull(v.resumeAt)
            assertNull(v.progress)
            assertNull(v.remaining())
        }
    }

    @Test
    fun `lecture indisponible, le film n'est pas jouable`() {
        assertTrue(!view(PlayInfo(status = "error", reason = "Jellyfin ne répond pas")).playable)
        assertTrue(!view(null).playable)
    }

    @Test
    fun `notes de la tuile, IMDb puis TMDB puis les critiques, sans les notes absentes`() {
        assertEquals(listOf("8,0" to "IMDb", "7,8" to "TMDB", "83 %" to "RT"), movieNotes(dune.ratings))
        assertEquals(listOf("74" to "Metacritic"), movieNotes(Ratings(metacritic = 74.0, tmdb = 0.0)))
        assertEquals(emptyList<Pair<String, String>>(), movieNotes(Ratings()))
    }
}
