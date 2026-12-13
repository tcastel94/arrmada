package fr.arrmada.app.ui.player

import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.Images
import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.Quality
import fr.arrmada.app.data.QualityOption
import fr.arrmada.app.data.SeriesDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Ce que le menu pause écrit à côté de chaque réglage (« Audio · Français »),
 * et le surtitre du titre en cours. Logique pure : pas besoin d'Android.
 */
class PausePartsTest {

    private fun track(label: String, detail: String, selected: Boolean = false) =
        TrackChoice(label, detail, selected = selected, supported = true, group = null, index = 0)

    // ── Audio ──

    @Test
    fun `audio, la piste cochée et son détail`() {
        val choices = listOf(
            track("Anglais", "Dolby Atmos · Dolby TrueHD · 7.1"),
            track("Français", "VFF · Dolby Digital Plus · 5.1", selected = true),
        )
        assertEquals("Français" to "VFF · Dolby Digital Plus · 5.1", audioValue(choices))
    }

    @Test
    fun `audio, rien de coché encore, piste par défaut`() {
        assertEquals("Par défaut" to "", audioValue(listOf(track("Anglais", "AAC · Stéréo"))))
        assertEquals("Par défaut" to "", audioValue(emptyList()))
    }

    // ── Sous-titres ──

    @Test
    fun `sous-titres coupés, le nombre de pistes disponibles`() {
        assertEquals("Aucun" to "2 pistes", subtitlesValue(listOf(track("Français", "SRT"), track("Anglais", "SRT"))))
        assertEquals("Aucun" to "1 piste", subtitlesValue(listOf(track("Français", "SRT"))))
        assertEquals("Aucun" to "Aucune piste", subtitlesValue(emptyList()))
    }

    @Test
    fun `sous-titres, la piste affichée et son détail`() {
        val choices = listOf(track("Français", "Blu-ray (image) · forcés", selected = true), track("Anglais", "SRT"))
        assertEquals("Français" to "Blu-ray (image) · forcés", subtitlesValue(choices))
    }

    // ── Qualité ──

    private val options = listOf(
        QualityOption(Quality.ORIGINAL, "Original", "2160p · Dolby Vision · 62 Mb/s", url = "", hls = false),
        QualityOption(Quality.HD_HDR, "1080p HDR · 20 Mb/s", "Converti par Jellyfin, HDR10 gardé", url = "", hls = true),
        QualityOption(Quality.HD_SDR, "1080p SDR · 20 Mb/s", "Converti par Jellyfin, pour un réseau lent", url = "", hls = true),
    )

    @Test
    fun `qualité, celle qui est lue`() {
        assertEquals("Original" to "2160p · Dolby Vision · 62 Mb/s", qualityValue(QualityChoice(options, Quality.ORIGINAL) {}))
        assertEquals("1080p SDR · 20 Mb/s" to "Converti par Jellyfin, pour un réseau lent", qualityValue(QualityChoice(options, Quality.HD_SDR) {}))
    }

    @Test
    fun `qualité lue absente des choix, la première`() {
        assertEquals("Original" to "2160p · Dolby Vision · 62 Mb/s", qualityValue(QualityChoice(options.take(1), Quality.HD_HDR) {}))
    }

    // ── Surtitre et fil ──

    private val dune = MovieDetail(
        id = 1, title = "Dune", year = 2021, tmdbId = 438631, hasFile = true,
        genres = listOf("Science-fiction", "Aventure"),
        images = Images(fanart = "https://img/fanart-dune", poster = "https://img/poster-dune"),
    )

    private val expanse = SeriesDetail(
        id = 42, title = "The Expanse", year = 2015, network = "Amazon", tvdbId = 280619,
        genres = listOf("Science-fiction", "Drame"), images = Images(poster = "https://img/poster-expanse"),
    )

    @Test
    fun `film, la fiche donne affiche, nature, genre et année`() {
        val meta = dune.toMeta()
        assertEquals("https://img/poster-dune", meta.poster)
        assertEquals("Film", meta.kind)
        assertEquals("Science-fiction", meta.genre)
        assertEquals(2021, meta.year)
    }

    @Test
    fun `surtitre d'un film et d'une série`() {
        assertEquals("Film · Science-fiction · 2021", pauseKicker(dune.toMeta()))
        assertEquals("Série · Amazon · 2015", pauseKicker(expanse.toMeta(1, 1, null)))
    }

    @Test
    fun `surtitre, les parties absentes sont sautées`() {
        assertEquals("Film · 2021", pauseKicker(dune.copy(genres = emptyList()).toMeta()))
        assertNull(pauseKicker(null))
        assertNull(pauseKicker(PlaybackMeta(title = "Vacances 2019")))
    }

    @Test
    fun `fil d'un film et d'une série`() {
        assertEquals("Films › Science-fiction", pauseCrumbs(dune.toMeta()))
        assertEquals("Séries › Amazon", pauseCrumbs(expanse.toMeta(1, 1, null)))
        assertEquals("Films", pauseCrumbs(dune.copy(genres = emptyList()).toMeta()))
        assertNull(pauseCrumbs(PlaybackMeta(title = "Vacances 2019")))
    }

    // ── Chapitre en cours ──

    private val chapters = listOf("Ouverture", "Caladan", "L’épreuve du Gom Jabbar")
        .mapIndexed { i, name -> Chapter(index = i, name = name, start = i * 1150.0) }

    @Test
    fun `chapitre en cours, le dernier commencé`() {
        assertEquals(2, chapterAt(chapters, 2530.0))
        assertEquals(0, chapterAt(chapters, 0.0))
        assertEquals(1, chapterAt(chapters, 1150.0))
    }

    @Test
    fun `chapitre en cours, liste vide ou dans le désordre`() {
        assertEquals(-1, chapterAt(emptyList(), 100.0))
        // Rang dans l'ordre de lecture (c'est l'ordre des vignettes), pas dans l'ordre reçu
        assertEquals(2, chapterAt(chapters.reversed(), 2530.0))
    }
}
