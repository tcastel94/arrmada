package fr.arrmada.app.ui.home

import fr.arrmada.app.data.CalendarEntry
import fr.arrmada.app.data.HomeLayoutLogic.Row
import fr.arrmada.app.data.HomeTilesLogic
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.QueueItem
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.WatchState
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * Rangées de l'accueil, communes à tous les thèmes : quelles rangées
 * sortent, dans quel ordre, et ce que chaque carte donne au héros.
 */
class HomeRowsTest {

    private val now = LocalDateTime.of(2026, 12, 11, 20, 47)
    private val same: (String?) -> String? = { it }

    private fun movie(id: Int, title: String) = LibraryItem(
        externalId = id.toString(), tmdbId = 1000L + id, title = title, year = 2021, genres = listOf("Science-fiction", "Aventure", "Drame"),
        posterUrl = "p$id", fanartUrl = "f$id", runtime = 155, quality = "Bluray-2160p", resolution = JsonPrimitive(2160),
        dynamicRange = "HDR", audioCodec = "TrueHD Atmos", hasFile = true,
    )

    private val dune = ResumeEntry(WatchState(mediaType = "movie", id = "1001", position = 2530, total = 9300), movie(1, "Dune"))

    private fun rows(state: HomeState, vararg shown: Row, hours: Boolean = true) =
        homeRows(state, same, HomeActions(rows = shown.toList()), now, hours)

    @Test
    fun `les rangées vides sautent, l'ordre des réglages est gardé`() {
        val state = HomeState(loading = false, resume = listOf(dune), recent = listOf(movie(2, "Tenet")))
        val result = rows(state, Row.RECENT, Row.WATCHLIST, Row.RESUME, Row.SAGAS)
        assertEquals(listOf(Row.RECENT, Row.RESUME), result.map { it.row })
        assertEquals(listOf("Tenet"), result[0].cards.map { it.title })
    }

    @Test
    fun `En ce moment est toujours là quand elle est affichée, sans carte (ce sont les tuiles)`() {
        val result = rows(HomeState(loading = false), Row.RESUME, Row.NOW, Row.RECENT)
        assertEquals(listOf(Row.NOW), result.map { it.row })
        assertTrue(result[0].cards.isEmpty())
        // Masquée dans Réglages : elle ne sort pas
        assertEquals(emptyList<Row>(), rows(HomeState(loading = false), Row.RESUME, Row.RECENT).map { it.row })
    }

    @Test
    fun `titre à reprendre, le héros dit où on en est et quand ce sera fini`() {
        val card = rows(HomeState(loading = false, resume = listOf(dune)), Row.RESUME).single().cards.single()
        assertEquals("Reprendre", card.hero.kicker)
        assertEquals("Dune", card.hero.title)
        assertEquals(2530f / 9300f, card.hero.progress!!, 0.0001f)
        assertEquals("Reste 1 h 52 · fini vers 22:40", card.hero.remaining) // 20:47 + 1 h 52 min 50 s
        assertEquals(listOf("4K", "HDR", "Atmos"), card.hero.badges)
        assertEquals("Reste 1 h 52", card.subtitle) // sous la vignette : ce qu'il reste, pas l'endroit où reprendre
        assertEquals("f1", card.landscape)
    }

    @Test
    fun `épisode à reprendre, sa vignette dit lequel`() {
        val episode = ResumeEntry(
            WatchState(mediaType = "episode", id = "305288", season = 4, episode = 3, title = "La traque", position = 1200, total = 3000),
            movie(11, "Stranger Things").copy(type = "series"),
        )
        val card = rows(HomeState(loading = false, resume = listOf(episode)), Row.RESUME).single().cards.single()
        assertEquals("S04E03 · La traque", card.subtitle)
        assertEquals("Reste 30 min · fini vers 21:17", card.hero.remaining)
    }

    @Test
    fun `durée d'un film, en heures dans les nouveaux thèmes, en minutes dans le Classique`() {
        val state = HomeState(loading = false, recent = listOf(movie(2, "Tenet")))
        assertTrue(rows(state, Row.RECENT).single().cards.single().hero.meta.contains("2 h 35"))
        assertTrue(rows(state, Row.RECENT, hours = false).single().cards.single().hero.meta.contains("155 min"))
    }

    @Test
    fun `sans image large, la carte n'a que son affiche (elle sera recadrée)`() {
        val state = HomeState(loading = false, upcoming = listOf(CalendarEntry(id = "c1", title = "Avatar 3", label = "2026", posterUrl = "u1")))
        val card = rows(state, Row.UPCOMING).single().cards.single()
        assertNull(card.landscape)
        assertEquals("u1", card.poster)
        assertEquals("Bientôt", card.hero.kicker) // le nom de sa rangée
    }

    @Test
    fun `tuile Téléchargements, son héros montre le premier de la file`() {
        val queue = listOf(QueueItem(title = "Oppenheimer", progress = 41.0, timeLeft = "00:13:00", fanartUrl = "fo", quality = "Remux-2160p"), QueueItem(title = "Tenet"))
        val hero = heroOf(HomeTilesLogic.downloads(queue, now), same)
        assertEquals("Téléchargements · 2 en cours", hero.kicker)
        assertEquals("Oppenheimer", hero.title)
        assertEquals("fo", hero.backdrop)
        assertEquals(0.41f, hero.progress!!, 0.0001f)
        assertEquals("prêt vers 21:02", hero.remaining)
        // File vide : la tuile reste, son héros le dit
        val empty = heroOf(HomeTilesLogic.downloads(emptyList(), now), same)
        assertEquals("Téléchargements", empty.title)
        assertEquals("Rien en cours", empty.overview)
        assertNull(empty.progress)
    }

    @Test
    fun `tuile Ce soir, son héros montre le premier titre qui tient`() {
        val picks = listOf(TonightLogic.Row("Dune", "2021", TonightLogic.Group.FRESH, 5220, movie(1, "Dune"), null))
        val hero = heroOf(HomeTilesLogic.tonight(picks, now), same)
        assertEquals("Ce soir · avant 23:00", hero.kicker)
        assertEquals("Dune", hero.title)
        assertEquals("f1", hero.backdrop)
        assertEquals("Fini vers 22:14", hero.note)
        // Rien ne tient : le héros le dit au lieu de rester sur le titre d'avant
        val empty = heroOf(HomeTilesLogic.tonight(emptyList(), now), same)
        assertEquals("Ce soir", empty.title)
        assertEquals("Rien ne tient avant 23:00", empty.overview)
    }

    // ── Grande tuile du thème Mosaïque ──

    private fun model(state: HomeState, vararg shown: Row) = HomeModel.of(state, same, HomeActions(rows = shown.toList()), now, hours = true)

    @Test
    fun `grande tuile, le premier titre à reprendre`() {
        val state = HomeState(loading = false, resume = listOf(dune), recent = listOf(movie(2, "Tenet")))
        val result = model(state, Row.RESUME, Row.RECENT)
        assertEquals("Dune", result.featured?.title)
        assertEquals(Row.RESUME, result.featuredRow)
        assertEquals("Reste 1 h 52 · fini vers 22:40", result.featured?.hero?.remaining)
    }

    @Test
    fun `grande tuile, rien à reprendre, le dernier ajout`() {
        val result = model(HomeState(loading = false, recent = listOf(movie(2, "Tenet"), movie(3, "Arrival"))), Row.RESUME, Row.RECENT)
        assertEquals("Tenet", result.featured?.title)
        assertEquals(Row.RECENT, result.featuredRow)
    }

    @Test
    fun `grande tuile, médiathèque vide, il n'y en a pas`() {
        val result = model(HomeState(loading = false), Row.RESUME, Row.RECENT)
        assertNull(result.featured)
        assertNull(result.featuredRow)
    }

    @Test
    fun `grande tuile, elle ne dépend pas des rangées affichées`() {
        // « Reprendre » masquée dans Réglages : la tuile du haut montre quand même le titre commencé
        val result = model(HomeState(loading = false, resume = listOf(dune)))
        assertTrue(result.rows.isEmpty())
        assertEquals("Dune", result.featured?.title)
    }
}
