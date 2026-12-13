package fr.arrmada.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.Tracks
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import com.github.takahirom.roborazzi.captureRoboImage
import fr.arrmada.app.data.BecauseGroup
import fr.arrmada.app.data.CalendarEntry
import fr.arrmada.app.data.DownloadTarget
import fr.arrmada.app.data.EpisodeInfo
import fr.arrmada.app.data.JellyfinEpisode
import fr.arrmada.app.data.LookupItem
import fr.arrmada.app.data.Recommendations
import fr.arrmada.app.data.SeasonCount
import fr.arrmada.app.data.SeasonEpisode
import fr.arrmada.app.data.SeasonInfo
import fr.arrmada.app.data.SeasonsInfo
import fr.arrmada.app.data.SeriesDetail
import fr.arrmada.app.data.SeriesLogic
import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.FileInfo
import fr.arrmada.app.data.Images
import fr.arrmada.app.data.LibraryItem
import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.PairStart
import fr.arrmada.app.data.Person
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.data.Ratings
import fr.arrmada.app.data.Resume
import fr.arrmada.app.data.ResumeEntry
import fr.arrmada.app.data.TmdbItem
import fr.arrmada.app.data.WatchState
import fr.arrmada.app.data.AmpDevice
import fr.arrmada.app.data.Board
import fr.arrmada.app.data.BoardCard
import fr.arrmada.app.data.EventLogic
import fr.arrmada.app.data.PlayAnnounce
import fr.arrmada.app.data.QueueItem
import fr.arrmada.app.data.SabInfo
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.notify.BubbleCard
import fr.arrmada.app.notify.ReadyCard
import fr.arrmada.app.notify.Toast
import fr.arrmada.app.ui.apps.AppsContent
import fr.arrmada.app.ui.apps.InstalledApp
import fr.arrmada.app.ui.downloads.DownloadsContent
import fr.arrmada.app.ui.home.TonightContent
import fr.arrmada.app.ui.intro.IntroFrame
import java.time.LocalDateTime
import fr.arrmada.app.ui.components.Motion
import fr.arrmada.app.ui.components.FormFactor
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.ScreenLayout
import fr.arrmada.app.ui.shell.MoreScreen
import fr.arrmada.app.ui.shell.TouchShell
import androidx.compose.runtime.CompositionLocalProvider
import fr.arrmada.app.data.VideoCrumb
import fr.arrmada.app.data.VideoFile
import fr.arrmada.app.data.VideoFolder
import fr.arrmada.app.data.VideoListing
import fr.arrmada.app.ui.videos.VideosContent
import fr.arrmada.app.data.LocalEpisode
import fr.arrmada.app.data.LocalSeason
import fr.arrmada.app.data.LocalSeriesDetail
import fr.arrmada.app.data.LocalSeriesLogic
import fr.arrmada.app.ui.detail.MovieContent
import fr.arrmada.app.ui.detail.SeriesContent
import fr.arrmada.app.ui.home.DiscoverContent
import fr.arrmada.app.ui.home.HomeActions
import fr.arrmada.app.ui.home.HomeContent
import fr.arrmada.app.ui.home.HomeState
import fr.arrmada.app.ui.home.LibraryContent
import fr.arrmada.app.data.FamilyProfile
import fr.arrmada.app.data.AudioTrack
import fr.arrmada.app.data.HlsAudioLogic
import fr.arrmada.app.ui.player.AudioContext
import fr.arrmada.app.ui.player.HlsAudioChoice
import fr.arrmada.app.ui.player.languageName
import fr.arrmada.app.ui.profiles.ProfilesContent
import fr.arrmada.app.ui.player.PauseMenu
import fr.arrmada.app.ui.player.PlaybackMeta
import fr.arrmada.app.ui.player.QualityChoice
import fr.arrmada.app.data.Quality
import fr.arrmada.app.data.QualityOption
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import fr.arrmada.app.ui.player.RecapScreen
import fr.arrmada.app.data.Recap
import fr.arrmada.app.data.WatchlistItem
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.player.SubtitleDownload
import fr.arrmada.app.ui.player.selectedSound
import fr.arrmada.app.data.SoundAdvisor
import fr.arrmada.app.ui.player.PlayRequest
import fr.arrmada.app.ui.player.SkipButton
import fr.arrmada.app.ui.player.UpNext
import fr.arrmada.app.ui.player.UpNextCard
import fr.arrmada.app.ui.player.toMeta
import fr.arrmada.app.ui.request.DownloadContent
import fr.arrmada.app.ui.request.SearchContent
import fr.arrmada.app.ui.request.SearchState
import fr.arrmada.app.ui.setup.PairContent
import fr.arrmada.app.ui.theme.ArrMadaTheme
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Captures d'écran de l'appli, sans appareil ni émulateur : Robolectric
 * simule Android sur la machine de build, Roborazzi enregistre chaque écran
 * en PNG (build/outputs/roborazzi/). La CI les publie pour relecture.
 *
 * Écran simulé : TV 1080p (960 × 540 dp, densité ×2 → 1920 × 1080 pixels).
 * Les images (affiches, fonds) sont remplacées par des aplats de couleur :
 * pas de réseau pendant les tests.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ScreenshotTest {

    @Before
    fun setUp() {
        Motion.enabled = false
        // Images factices (TestImages.kt) : pas de réseau pendant les tests
        installFakeImages()
    }

    private fun shot(name: String) = "build/outputs/roborazzi/$name.png"

    private val noAbsolute: (String?) -> String? = { it }

    // ── Données factices ──

    private fun movie(id: Int, title: String, year: Int, logo: Boolean = false) = LibraryItem(
        externalId = id.toString(), tmdbId = 1000L + id, title = title, type = "movie", year = year,
        genres = listOf("Science-fiction", "Aventure"), posterUrl = "https://img/p$id", fanartUrl = "https://img/f$id",
        clearlogoUrl = if (logo) "https://img/l$id" else null, hasFile = true, rating = 7.8, runtime = 155,
        overview = "Paul Atréides, un jeune homme brillant au destin hors du commun, doit se rendre sur la planète la plus dangereuse de l’univers afin d’assurer l’avenir de sa famille et de son peuple.",
    )

    private val titles = listOf("Dune", "Oppenheimer", "Interstellar", "Blade Runner 2049", "Arrival", "Tenet", "Mad Max: Fury Road", "The Batman", "Gravity", "Prisoners")

    private val dune = MovieDetail(
        id = 1, title = "Dune", year = 2021, runtime = 155, certification = "Tous publics",
        genres = listOf("Science-fiction", "Aventure", "Drame"), tmdbId = 438631, trailerId = "n9xhJrPXop4", hasFile = true,
        overview = "Paul Atréides, un jeune homme brillant au destin hors du commun, doit se rendre sur la planète la plus dangereuse de l’univers afin d’assurer l’avenir de sa famille et de son peuple. Alors que des forces maléfiques se disputent le contrôle de la plus précieuse ressource qui soit, seuls ceux qui parviendront à dominer leur peur pourront survivre.",
        ratings = Ratings(tmdb = 7.8, imdb = 8.0, rottenTomatoes = 83.0),
        images = Images(fanart = "https://img/fanart-dune", poster = "https://img/poster-dune"),
        file = FileInfo(quality = "Bluray-2160p", resolution = JsonPrimitive(2160), dynamicRangeType = "DV HDR10", audioCodec = "TrueHD Atmos", audioChannels = 7.1),
        cast = listOf(
            "Timothée Chalamet" to "Paul Atréides", "Rebecca Ferguson" to "Lady Jessica", "Oscar Isaac" to "Duc Leto",
            "Zendaya" to "Chani", "Jason Momoa" to "Duncan Idaho", "Josh Brolin" to "Gurney Halleck",
            "Stellan Skarsgård" to "Baron Harkonnen", "Javier Bardem" to "Stilgar",
        ).map { (name, role) -> Person(name = name, character = role, photo = "https://img/$name") },
        crew = listOf(Person(name = "Denis Villeneuve", job = "Director")),
    )

    private val play = PlayInfo(
        status = "ok", itemId = "0123456789abcdef0123456789abcdef", title = "Dune", duration = 9300,
        stream = "/api/tv/stream/0123456789abcdef0123456789abcdef",
        chapters = listOf("Ouverture", "Caladan", "L’épreuve du Gom Jabbar", "Arrakis", "La moissonneuse", "Trahison", "Le désert", "Les Fremen")
            .mapIndexed { i, name -> Chapter(index = i, name = name, start = i * 1150.0, image = "https://img/ch$i") },
        resume = Resume(position = 2530, watched = false),
    )

    // ── Écrans ──

    private fun homeState() = HomeState(
        loading = false,
        resume = listOf(
            // Fichier 4K Dolby Vision Atmos : ses pastilles s'affichent dans le héros
            ResumeEntry(
                WatchState(mediaType = "movie", id = "1001", position = 2530, total = 9300),
                movie(1, "Dune", 2021).copy(quality = "Bluray-2160p", resolution = JsonPrimitive(2160), dynamicRange = "DV HDR10", audioCodec = "TrueHD Atmos"),
            ),
            ResumeEntry(WatchState(mediaType = "episode", idType = "tvdb", id = "305288", season = 4, episode = 3, title = "La traque", position = 1200, total = 3000), movie(11, "Stranger Things", 2016).copy(type = "series")),
            ResumeEntry(WatchState(mediaType = "movie", id = "1003", position = 5000, total = 10140), movie(3, "Interstellar", 2014)),
        ),
        // « Ma liste » du profil : prêt à regarder d'abord, puis pas encore sur le NAS
        watchlist = titles.drop(3).take(5).mapIndexed { i, t ->
            WatchlistItem(key = "movie:tmdb:${7000 + i}", tmdbId = 7000L + i, title = t, posterUrl = "https://img/w$i", hasFile = i < 3, inLibrary = i < 4)
        },
        recent = titles.mapIndexed { i, t -> movie(i + 1, t, 2010 + i) },
        forYou = titles.take(6).mapIndexed { i, t -> TmdbItem(tmdbId = 5000L + i, title = "$t 2", posterUrl = "https://img/r$i", year = "2026") },
        upcoming = titles.take(5).mapIndexed { i, t -> CalendarEntry(id = "c$i", title = t, label = "2026", posterUrl = "https://img/u$i", airDate = "2026-11-0${i + 1}T00:00:00Z") },
        // Rangée « En ce moment » : la file de l'écran Téléchargements, les candidats de l'écran Ce soir
        queue = board().queue,
        tonight = TonightLogic.candidates(
            listOf(WatchState(mediaType = "movie", id = "1003", position = 5000, total = 10140, updatedAt = "2026-10-21T19:00:00")),
            titles.mapIndexed { i, t -> movie(i + 1, t, 2010 + i).copy(runtime = 85 + i * 9) },
            emptyList(),
        ),
    )

    @Test
    fun accueil() {
        // Thème par défaut : Cinéma
        captureRoboImage(shot("01-accueil")) {
            ArrMadaTheme { HomeContent(homeState(), noAbsolute, {}, HomeActions(viewer = thomas), now = evening) }
        }
    }

    @Test
    fun accueilClassique() {
        // Thème Classique : l'accueil d'origine, plus la rangée « En ce moment »
        captureRoboImage(shot("47-accueil-classique")) {
            ArrMadaTheme(UiTheme.CLASSIC) { HomeContent(homeState(), noAbsolute, {}, HomeActions(), now = evening) }
        }
    }

    @Test
    fun accueilRail() {
        // Thème Rail : menu latéral replié, carte « à la une », rangées avec titre sous les vignettes
        captureRoboImage(shot("43-accueil-rail")) {
            ArrMadaTheme(UiTheme.RAIL) { HomeContent(homeState(), noAbsolute, {}, HomeActions(viewer = thomas), now = evening) }
        }
    }

    @Test
    fun accueilMosaique() {
        // Thème Mosaïque : bonjour, grande tuile « Reprendre », tuiles « Ce soir » et « Téléchargements », affiches dessous
        captureRoboImage(shot("45-accueil-mosaique")) {
            ArrMadaTheme(UiTheme.MOSAIC) { HomeContent(homeState(), noAbsolute, {}, HomeActions(viewer = thomas), now = evening) }
        }
    }

    @Test
    fun accueilCinemaTitreLong() {
        // Titre très long : deux lignes au plus dans le héros, rien ne déborde sur les rangées
        val long = "Le Seigneur des anneaux : La Communauté de l’anneau"
        val state = homeState().let { it.copy(resume = listOf(it.resume.first().copy(item = movie(1, long, 2001))) + it.resume.drop(1), queue = emptyList()) }
        captureRoboImage(shot("48-accueil-cinema-titre-long")) {
            ArrMadaTheme { HomeContent(state, noAbsolute, {}, HomeActions(), now = evening) }
        }
    }

    @Test
    fun fiche() {
        // Film commencé, dans « Ma liste », avec bande-annonce : la rangée de
        // boutons défile au lieu d'écraser « Bande-annonce »
        ficheTheme("02-fiche-film", UiTheme.CINEMA)
    }

    @Test
    fun ficheRail() {
        ficheTheme("44-fiche-film-rail", UiTheme.RAIL)
    }

    @Test
    fun ficheMosaique() {
        ficheTheme("46-fiche-film-mosaique", UiTheme.MOSAIC)
    }

    @Test
    fun ficheClassique() {
        ficheTheme("49-fiche-film-classique", UiTheme.CLASSIC)
    }

    /** La même fiche (Dune commencé, dans « Ma liste », bande-annonce connue) dans le gabarit de [theme]. */
    private fun ficheTheme(name: String, theme: UiTheme) {
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) {
                MovieContent(
                    dune, play, noAbsolute, onPlay = { _, _ -> },
                    onTrailer = {},
                    extraActions = { fr.arrmada.app.ui.components.ArrButton("Dans ma liste", {}, leading = "✓") },
                    now = evening,
                )
            }
        }
    }

    @Test
    fun reglagesTheme() {
        // Réglages › Thème : une pastille par thème, ✓ sur l'actuel, sa description dessous
        captureRoboImage(shot("51-reglages-theme")) {
            ArrMadaTheme {
                Column(Modifier.fillMaxSize().background(fr.arrmada.app.ui.theme.ArrColors.Night).padding(48.dp)) {
                    fr.arrmada.app.ui.settings.ThemeSetting(current = UiTheme.CINEMA, touch = false, onPick = {})
                }
            }
        }
    }

    @Test
    fun acteur() {
        // Clic sur un acteur de la distribution : sa filmographie (comme la web app)
        val data = fr.arrmada.app.data.Filmography(
            person = fr.arrmada.app.data.PersonInfo(
                tmdbId = 1190668, name = "Timothée Chalamet", photo = "https://img/tc", knownFor = "Acting",
                birthday = "1995-12-27", placeOfBirth = "New York, États-Unis",
                biography = "Timothée Hal Chalamet est un acteur franco-américain. Révélé par Call Me by Your Name, il incarne Paul Atréides dans Dune de Denis Villeneuve.",
            ),
            inLibrary = titles.take(3).mapIndexed { i, t ->
                fr.arrmada.app.data.FilmCredit(tmdbId = 8000L + i, title = t, year = 2021 - i, character = "Rôle $i", poster = "https://img/p$i", radarrId = i + 1, hasFile = i != 2)
            },
            discover = titles.drop(3).take(6).mapIndexed { i, t ->
                fr.arrmada.app.data.FilmCredit(tmdbId = 9000L + i, title = t, year = 2015 + i, poster = "https://img/d$i")
            },
        )
        captureRoboImage(shot("41-acteur")) {
            ArrMadaTheme { fr.arrmada.app.ui.detail.PersonContent(data) {} }
        }
    }

    @Test
    fun ficheBlurayDiscart() {
        // Blu-ray 1080p avec rond imprimé fanart.tv
        val bluray = dune.copy(
            file = FileInfo(quality = "Bluray-1080p", resolution = JsonPrimitive(1080), audioCodec = "DTS-HD MA", audioChannels = 5.1),
            images = dune.images.copy(discart = "https://img/disc-dune"),
        )
        captureRoboImage(shot("15-fiche-film-bluray")) {
            ArrMadaTheme(UiTheme.CLASSIC) { MovieContent(bluray, play, noAbsolute, onPlay = { _, _ -> }) }
        }
    }

    @Test
    fun ficheSansFichier() {
        // Suivi par Radarr, pas encore téléchargé : boîtier transparent
        val missing = dune.copy(hasFile = false, file = null)
        captureRoboImage(shot("16-fiche-film-absent")) {
            ArrMadaTheme(UiTheme.CLASSIC) { MovieContent(missing, null, noAbsolute, onPlay = { _, _ -> }) }
        }
    }

    @Test
    fun menuPause() {
        // Référence du gabarit Classique (le thème par défaut est Cinéma : voir 52)
        captureRoboImage(shot("03-menu-pause")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                PauseMenu(
                    info = play,
                    meta = dune.toMeta(),
                    position = 2530_000L,
                    duration = 9300_000L,
                    tracks = Tracks.EMPTY,
                    absolute = noAbsolute,
                    onResume = {},
                    onSeek = {},
                    onSelectTrack = { _, _ -> },
                )
            }
        }
    }

    // ── Menu pause, un gabarit par thème ──

    /** Les trois qualités proposées par le serveur (Original choisie). */
    private val pauseQualities = listOf(
        QualityOption(Quality.ORIGINAL, "Original", "2160p · Dolby Vision", url = "", hls = false),
        QualityOption(Quality.HD_HDR, "1080p HDR · 20 Mb/s", "Converti par Jellyfin, HDR10 gardé", url = "", hls = true),
        QualityOption(Quality.HD_SDR, "1080p SDR · 20 Mb/s", "Converti par Jellyfin, pour un réseau lent", url = "", hls = true),
    )

    /**
     * Menu pause d'un thème, posé sur une image (le film en pause) pour juger
     * la lisibilité comme sur la télé ; heure figée à 20:47.
     */
    private fun pauseShot(
        name: String,
        theme: UiTheme,
        meta: PlaybackMeta = dune.toMeta(),
        initialTab: String? = null,
        tracks: Tracks = sampleTracks(),
        currentQuality: Quality = Quality.ORIGINAL,
    ) {
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AsyncImage(model = "https://img/backdrop-pause", contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    PauseMenu(
                        info = play, meta = meta, position = 2_530_000, duration = 9_300_000, tracks = tracks,
                        absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                        quality = QualityChoice(pauseQualities, currentQuality) {},
                        initialTab = initialTab,
                        now = evening,
                    )
                }
            }
        }
    }

    @Test
    fun menuPauseCinema() = pauseShot("52-menu-pause-cinema", UiTheme.CINEMA)

    @Test
    fun menuPauseCinemaTitreLong() =
        // 40 lettres, sans logo : le titre passe sur deux lignes sans pousser la barre hors de l'écran
        pauseShot("53-menu-pause-cinema-titre-long", UiTheme.CINEMA, dune.toMeta().copy(title = "Les Aventures extraordinaires d'Adèle B."))

    @Test
    fun menuPauseCinemaValeursLongues() =
        // Trois valeurs longues : chaque pastille garde son nom et le début de sa valeur (largeur partagée)
        pauseShot("61-menu-pause-cinema-valeurs-longues", UiTheme.CINEMA, tracks = longValueTracks(), currentQuality = Quality.HD_HDR)

    @Test
    fun menuPauseRail() = pauseShot("54-menu-pause-rail", UiTheme.RAIL)

    @Test
    fun menuPauseMosaique() = pauseShot("55-menu-pause-mosaique", UiTheme.MOSAIC)

    @Test
    fun menuPauseMosaiqueTitreLong() =
        pauseShot("56-menu-pause-mosaique-titre-long", UiTheme.MOSAIC, dune.toMeta().copy(title = "Les Aventures extraordinaires d'Adèle B."))

    @Test
    fun menuPauseSousTitresCinema() = pauseShot("57-sous-titres-cinema", UiTheme.CINEMA, initialTab = "Sous-titres")

    @Test
    fun menuPauseSousTitresRail() = pauseShot("57-sous-titres-rail", UiTheme.RAIL, initialTab = "Sous-titres")

    @Test
    fun menuPauseSousTitresMosaique() = pauseShot("57-sous-titres-mosaique", UiTheme.MOSAIC, initialTab = "Sous-titres")

    /** Pistes d'un film : Atmos (anglais), DD+ 5.1 VFF choisie, DTS-HD VFQ illisible ; sous-titres. */
    /** Pistes sans langue au nom long (commentaire, sous-titres SME) : les valeurs les plus longues du menu pause. */
    private fun longValueTracks(): Tracks {
        val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6).setLabel("Commentaire audio du réalisateur").build()
        val text = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLabel("Sous-titres pour sourds et malentendants").build()
        return Tracks(
            listOf(
                Tracks.Group(TrackGroup(audio), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                Tracks.Group(TrackGroup(text), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
            )
        )
    }

    private fun sampleTracks(): Tracks {
        fun audio(mime: String, lang: String, channels: Int, label: String? = null) =
            Format.Builder().setSampleMimeType(mime).setLanguage(lang).setChannelCount(channels).setLabel(label).build()
        fun text(mime: String, lang: String, forced: Boolean = false) =
            Format.Builder().setSampleMimeType(mime).setLanguage(lang)
                .setSelectionFlags(if (forced) C.SELECTION_FLAG_FORCED else 0).build()
        return Tracks(
            listOf(
                Tracks.Group(
                    TrackGroup(
                        audio(MimeTypes.AUDIO_TRUEHD, "en", 8, "Dolby Atmos"),
                        audio(MimeTypes.AUDIO_E_AC3, "fr", 6, "VFF"),
                        audio(MimeTypes.AUDIO_DTS_HD, "fr", 8, "VFQ"),
                    ),
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_UNSUPPORTED_SUBTYPE),
                    booleanArrayOf(false, true, false),
                ),
                Tracks.Group(
                    TrackGroup(text(MimeTypes.APPLICATION_PGS, "fr", forced = true), text(MimeTypes.APPLICATION_SUBRIP, "en")),
                    false,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(true, false),
                ),
            )
        )
    }

    @Test
    fun reglagesAudioCinema() {
        val tracks = sampleTracks()
        val advice = SoundAdvisor.advise(SoundAdvisor.layout("7.2.2"), selectedSound(tracks, "TrueHD Atmos"))
        val amp = AmpDevice(name = "Yamaha RX-A6A", online = true, power = "on", volumePct = 58, actualDb = -26.5,
            soundProgram = "surr_decoder", dialogLevel = 1, adaptiveDrc = false, extraBass = true, subwooferVolume = 2)
        captureRoboImage(shot("05-reglages-audio-cinema")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                PauseMenu(
                    info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = tracks,
                    absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                    audio = AudioContext("Salle de cinéma · enceintes 7.2.2", true, advice, auto = true),
                    amp = amp, audioOpen = true,
                )
            }
        }
    }

    /** Réglages audio d'un thème : salle de cinéma 7.2.2, ampli Yamaha allumé, Atmos lu. */
    private fun audioShot(name: String, theme: UiTheme) {
        val tracks = sampleTracks()
        val advice = SoundAdvisor.advise(SoundAdvisor.layout("7.2.2"), selectedSound(tracks, "TrueHD Atmos"))
        val amp = AmpDevice(name = "Yamaha RX-A6A", online = true, power = "on", volumePct = 58, actualDb = -26.5,
            soundProgram = "surr_decoder", dialogLevel = 1, adaptiveDrc = false, extraBass = true, subwooferVolume = 2)
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AsyncImage(model = "https://img/backdrop-pause", contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    PauseMenu(
                        info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = tracks,
                        absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                        audio = AudioContext("Salle de cinéma · enceintes 7.2.2", true, advice, auto = true,
                            place = "Salle de cinéma", speakers = "7.2.2"),
                        amp = amp, audioOpen = true,
                    )
                }
            }
        }
    }

    @Test
    fun reglagesAudioThemeCinema() = audioShot("58-reglages-audio-cinema", UiTheme.CINEMA)

    @Test
    fun reglagesAudioThemeRail() = audioShot("58-reglages-audio-rail", UiTheme.RAIL)

    @Test
    fun reglagesAudioThemeMosaique() = audioShot("58-reglages-audio-mosaique", UiTheme.MOSAIC)

    @Test
    fun reglagesAudioFluxConverti() {
        // Lecture convertie dès le départ (réglage « 1080p ») : le lecteur ne voit
        // qu'une piste, le panneau propose celles du serveur, la piste lue cochée
        val tracks = sampleTracks()
        val advice = SoundAdvisor.advise(null, selectedSound(tracks, null))
        val serverTracks = listOf(
            AudioTrack(index = 1, language = "eng", codec = "truehd", channels = 8, isDefault = true),
            AudioTrack(index = 2, language = "fre", codec = "eac3", channels = 6),
            AudioTrack(index = 3, language = "fre", codec = "ac3", channels = 2, title = "Audiodescription"),
        )
        captureRoboImage(shot("42-reglages-audio-flux-converti")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                PauseMenu(
                    info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = tracks,
                    absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                    audio = AudioContext("Pas d’ampli dans cette pièce : son de la TV", false, advice, auto = true),
                    audioOpen = true,
                    hlsAudio = HlsAudioChoice(HlsAudioLogic.choices(serverTracks, requested = 2, languageName = ::languageName)) {},
                )
            }
        }
    }

    @Test
    fun menuPauseSousTitres() {
        captureRoboImage(shot("39-menu-pause-sous-titres")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                PauseMenu(
                    info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = sampleTracks(),
                    absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                    initialTab = "Sous-titres",
                    subtitleDownload = SubtitleDownload(busy = false, note = "Sous-titres ajoutés : Français", onClick = {}, onSync = {}, onShift = {}, shiftMs = 1500),
                )
            }
        }
    }

    @Test
    fun reglagesAudioSansAmpli() {
        val tracks = sampleTracks()
        val advice = SoundAdvisor.advise(null, selectedSound(tracks, null))
        captureRoboImage(shot("18-reglages-audio-sans-ampli")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                PauseMenu(
                    info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = tracks,
                    absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                    audio = AudioContext("Pas d’ampli dans cette pièce : son de la TV", false, advice, auto = true),
                    audioOpen = true,
                )
            }
        }
    }

    @Test
    fun grilleFilms() {
        val items = (titles + titles.map { "$it II" } + titles.map { "$it III" }).mapIndexed { i, t -> movie(i + 1, t, 2000 + i % 25).copy(added = "2026-10-${10 + i % 9}") }
        captureRoboImage(shot("06-grille-films")) {
            ArrMadaTheme { LibraryContent("Films", items, noAbsolute, onOpen = {}) }
        }
    }

    @Test
    fun appairage() {
        val pairing = PairStart(deviceCode = "x".repeat(20), userCode = "K7M4QX", qrUrl = "/api/devices/pair/qr/K7M4QX.png", expiresIn = 600)
        captureRoboImage(shot("07-appairage")) {
            ArrMadaTheme { PairContent(pairing, null, 540, "https://img/qr", {}, {}) }
        }
    }

    // ── Phase 2 ──

    private val expanse = SeriesDetail(
        id = 42, title = "The Expanse", year = 2015, network = "Amazon", tvdbId = 280619, status = "ended",
        genres = listOf("Science-fiction", "Drame"),
        overview = "Dans un futur où l’humanité a colonisé le système solaire, une inspectrice et le second d’un vaisseau de transport de glace se retrouvent mêlés à une conspiration qui menace la paix.",
        images = Images(fanart = "https://img/expanse"),
        seasons = (1..4).map { s ->
            SeasonInfo(
                seasonNumber = s,
                episodes = (1..10).map { e ->
                    EpisodeInfo(
                        seasonNumber = s, episodeNumber = e, title = listOf("Dulcinea", "The Big Empty", "Remember the Cant", "CQB", "Back to the Butcher", "Rock Bottom", "Windmills", "Salvage", "Critical Mass", "Leviathan Wakes")[e - 1],
                        overview = "Holden et l’équipage du Canterbury répondent à un signal de détresse.",
                        airDate = if (s == 4 && e > 6) "2099-01-0$e" else "2016-0${(e % 9) + 1}-10", hasFile = !(s == 4 && e > 5),
                    )
                },
            )
        },
    )

    @Test
    fun serie() {
        val states = SeriesLogic.statesBySeries(
            (1..10).map { WatchState(mediaType = "episode", idType = "tvdb", id = "280619", season = 2, episode = it, watched = it < 4) } +
                WatchState(mediaType = "episode", idType = "tvdb", id = "280619", season = 2, episode = 4, position = 1300, total = 2700, updatedAt = "2026-10-20T20:00:00+00:00"),
            280619,
        )
        val season = expanse.seasons.first { it.seasonNumber == 2 }
        val jellyfin = (1..10).map { JellyfinEpisode(season = 2, episode = it, itemId = "x$it", image = "https://img/ep$it", runtime = 2700) }
        captureRoboImage(shot("08-serie")) {
            ArrMadaTheme {
                SeriesContent(
                    series = expanse, season = 2, rows = SeriesLogic.rows(season, jellyfin, states),
                    nextUp = SeriesLogic.nextUp(expanse, states), seasonSubtitle = { "${it.episodes.size} épisodes" },
                    absolute = noAbsolute, onSeason = {}, onPlay = { _, _ -> }, onMissing = {}, onMark = { _, _ -> }, onDownload = {},
                )
            }
        }
    }

    @Test
    fun serieManquants() {
        val season = expanse.seasons.first { it.seasonNumber == 4 }
        captureRoboImage(shot("09-serie-manquants")) {
            ArrMadaTheme {
                SeriesContent(
                    series = expanse, season = 4, rows = SeriesLogic.rows(season, emptyList(), emptyMap()),
                    nextUp = null, seasonSubtitle = { "6/10 sur le NAS" },
                    absolute = noAbsolute, onSeason = {}, onPlay = { _, _ -> }, onMissing = {}, onMark = { _, _ -> }, onDownload = {},
                )
            }
        }
    }

    @Test
    fun recherche() {
        val state = SearchState(
            query = "dune",
            library = listOf(movie(1, "Dune", 2021), movie(2, "Dune : Deuxième partie", 2024)),
            toRequest = listOf(
                LookupItem(title = "Dune", year = 1984, type = "movie", tmdbId = 841, posterUrl = "https://img/d84"),
                LookupItem(title = "Dune : Prophecy", year = 2024, type = "series", tvdbId = 389597, posterUrl = "https://img/dp"),
                LookupItem(title = "Les Enfants de Dune", year = 2003, type = "series", tvdbId = 72187, posterUrl = "https://img/ed"),
            ),
        )
        captureRoboImage(shot("10-recherche")) {
            ArrMadaTheme { SearchContent("dune", {}, state, noAbsolute, {}, {}, {}, {}) }
        }
    }

    @Test
    fun telechargerSerie() {
        val target = DownloadTarget(kind = "series", title = "Severance", year = 2022, tvdbId = 371980, overview = "Les employés de Lumon ont accepté une procédure qui sépare leurs souvenirs professionnels de leur vie privée.", poster = "https://img/sev", fanart = "https://img/sevf")
        val info = SeasonsInfo(
            status = "ok", season = 2, source = "sonarr",
            seasons = listOf(SeasonCount(1, 9, 9, 9), SeasonCount(2, 10, 10, 4)),
            episodes = (1..10).map { SeasonEpisode(season = 2, number = it, title = "Épisode $it", hasFile = it <= 4, runtime = 52, aired = it <= 8, airDate = "2026-11-0${it % 9 + 1}") },
        )
        captureRoboImage(shot("11-telecharger-serie")) {
            ArrMadaTheme { DownloadContent(target, info, null, { info }, {}, false, noAbsolute, {}, {}) }
        }
    }

    @Test
    fun telechargerFilm() {
        val target = DownloadTarget(kind = "movie", title = "Dune : Deuxième partie", year = 2024, tmdbId = 693134, overview = "Paul Atréides s’unit à Chani et aux Fremen pour mener la révolte.", poster = "https://img/d2", fanart = "https://img/d2f")
        captureRoboImage(shot("12-telecharger-film")) {
            ArrMadaTheme { DownloadContent(target, null, null, { null }, {}, false, noAbsolute, {}, {}) }
        }
    }

    @Test
    fun lecteurIntroEtSuivant() {
        val next = UpNext(PlayRequest("episode", 280619, 2, 5), "S02E05", "Home", "https://img/next")
        captureRoboImage(shot("13-lecteur-intro-suivant")) {
            ArrMadaTheme(UiTheme.CLASSIC) {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    Column(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp)) {
                        SkipButton("Passer l’intro")
                        Box(Modifier.padding(top = 24.dp)) { UpNextCard(next, 7, absolute = { it }) }
                    }
                }
            }
        }
    }

    @Test
    fun decouvrir() {
        val recos = Recommendations(
            trendingMovies = titles.mapIndexed { i, t -> TmdbItem(tmdbId = 7000L + i, title = t, posterUrl = "https://img/tm$i", backdropUrl = "https://img/tb$i", year = "2026", rating = 7.5, overview = "Un film du moment.") },
            trendingSeries = titles.take(6).mapIndexed { i, t -> TmdbItem(tmdbId = 8000L + i, title = "$t, la série", type = "series", posterUrl = "https://img/ts$i") },
            becauseYouHave = listOf(BecauseGroup("Dune", titles.take(4).mapIndexed { i, t -> TmdbItem(tmdbId = 9000L + i, title = t, posterUrl = "https://img/b$i") })),
        )
        captureRoboImage(shot("14-decouvrir")) {
            ArrMadaTheme { DiscoverContent(recos) {} }
        }
    }

    // ── Phase 3 ──

    private val evening = LocalDateTime.of(2026, 10, 21, 20, 47)

    private val speeds = mapOf("radarr:801" to 5.2 * 1024 * 1024)

    private fun board() = Board(
        tonight = listOf(
            BoardCard(id = 1, title = "Dune : Deuxième partie", phase = "downloading", progress = 62.0, timeLeftSeconds = 720,
                deviceName = "Salon TV", requestedAt = "2026-10-21T20:43:00", quality = "Bluray-2160p", sizeBytes = 64.0 * 1024 * 1024 * 1024,
                posterUrl = "https://img/p1", fanartUrl = "https://img/f1", arrId = 1, canCancel = true, protocol = "usenet"),
            BoardCard(id = 2, title = "Severance S02E05", phase = "ready", progress = 100.0, subtitles = "fr", status = "done",
                deviceName = "Chambre", requestedAt = "2026-10-21T19:10:00", posterUrl = "https://img/p2", serviceType = "sonarr"),
        ),
        queue = listOf(
            QueueItem(id = 801, title = "Oppenheimer", status = "downloading", trackedState = "downloading", progress = 41.0,
                sizeBytes = 80.0 * 1024 * 1024 * 1024, sizeLeftBytes = 47.0 * 1024 * 1024 * 1024, timeLeft = "00:38:00",
                serviceType = "radarr", downloadClient = "SABnzbd", quality = "Remux-2160p", indexer = "NZBgeek", protocol = "usenet", downloadId = "SAB_1", movieId = 3, posterUrl = "https://img/p3"),
            QueueItem(id = 802, title = "Tenet", status = "paused", trackedState = "downloading", progress = 12.0, sizeBytes = 40.0 * 1024 * 1024 * 1024,
                sizeLeftBytes = 35.0 * 1024 * 1024 * 1024, serviceType = "radarr", downloadClient = "SABnzbd", quality = "Bluray-1080p", protocol = "usenet", downloadId = "SAB_2", posterUrl = "https://img/p4"),
            QueueItem(id = 803, title = "The Bear S03", status = "completed", trackedState = "importBlocked", progress = 100.0,
                serviceType = "sonarr", error = "Fichier d'échantillon : import refusé", downloadId = "abc", protocol = "torrent", posterUrl = "https://img/p5"),
        ),
        sab = SabInfo(paused = false, kbpersec = 48230.0),
    )

    @Test
    fun telechargements() {
        captureRoboImage(shot("17-telechargements")) {
            ArrMadaTheme {
                DownloadsContent(board(), evening, speeds, noAbsolute, {}, {}, {}, {})
            }
        }
    }

    @Test
    fun intro() {
        captureRoboImage(shot("20-intro")) {
            ArrMadaTheme { IntroFrame(1900f, "2.3.0") }
        }
    }

    @Test
    fun ceSoir() {
        val library = titles.mapIndexed { i, t -> movie(i + 1, t, 2010 + i).copy(runtime = 85 + i * 9) }
        val states = listOf(WatchState(mediaType = "movie", id = "1003", position = 5000, total = 10140, updatedAt = "2026-10-21T19:00:00"))
        val rows = TonightLogic.candidates(states, library, emptyList())
        captureRoboImage(shot("21-ce-soir")) {
            ArrMadaTheme { TonightContent(rows, evening, noAbsolute) {} }
        }
    }

    @Test
    fun applis() {
        val apps = listOf("Disney+", "Netflix", "Plex", "Prime Video", "TiviMate", "YouTube", "Kodi", "Spotify").map { InstalledApp(it, "app.$it", null, false) }
        captureRoboImage(shot("22-applis")) {
            ArrMadaTheme { AppsContent(apps) {} }
        }
    }

    @Test
    fun bullesEtPretARegarder() {
        val ready = PlayAnnounce(deviceId = 3, title = "Severance", mediaType = "episode", season = 2, episode = 5, quality = "WEBDL-2160p", subtitles = "fr", poster = "https://img/sev")
        captureRoboImage(shot("23-bulles")) {
            ArrMadaTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A0E16)).padding(24.dp)) {
                    Column(Modifier.align(Alignment.BottomEnd), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                        ReadyCard(ready, noAbsolute, canPlay = true, onWatch = {}, onLater = {})
                        BubbleCard(Toast(EventLogic.Bubble("Importé sur le NAS", "Dune · Bluray-2160p · 64 Go", "https://img/dune")), noAbsolute)
                        BubbleCard(Toast(EventLogic.Bubble("Import bloqué", "The Bear : à régler dans Sonarr (web app)", error = true)), noAbsolute)
                    }
                }
            }
        }
    }

    @Test
    fun quiRegarde() {
        val profiles = listOf(
            FamilyProfile(1, "Famille", "#4A9EFF", isDefault = true),
            FamilyProfile(2, "Thomas", "#34D399", "🎬"),
            FamilyProfile(3, "Julie", "#F472B6"),
            FamilyProfile(4, "Léo", "#FBBF24", "⚽"),
        )
        captureRoboImage(shot("24-qui-regarde")) {
            ArrMadaTheme { ProfilesContent(profiles, currentId = 2) {} }
        }
    }

    // ── Téléphone et tablette (v2.6.0) ──
    // Même APK, autre écran : @Config sur la méthode remplace l'écran TV de la
    // classe, et LocalScreen dit aux composants qu'ils sont sur un appareil tactile.

    private val phone = ScreenLayout(FormFactor.PHONE, 411)
    private val tablet = ScreenLayout(FormFactor.TABLET, 1280)
    private val thomas = FamilyProfile(2, "Thomas", "#34D399", "🎬")

    /** Écran [layout] + thème, comme MainActivity le fournit à l'appli. */
    @androidx.compose.runtime.Composable
    private fun OnScreen(layout: ScreenLayout, content: @androidx.compose.runtime.Composable () -> Unit) {
        CompositionLocalProvider(LocalScreen provides layout) { ArrMadaTheme(content = content) }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telephoneAccueil() {
        captureRoboImage(shot("30-telephone-accueil")) {
            OnScreen(phone) {
                TouchShell(selected = "home", visible = true, onGo = {}) {
                    HomeContent(homeState(), noAbsolute, {}, HomeActions(viewer = thomas, showMenu = false), now = evening)
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telephoneFicheFilm() {
        captureRoboImage(shot("31-telephone-fiche-film")) {
            OnScreen(phone) { MovieContent(dune, play, noAbsolute, onPlay = { _, _ -> }, onSendToTv = {}) }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telephoneTelechargements() {
        captureRoboImage(shot("32-telephone-telechargements")) {
            OnScreen(phone) {
                TouchShell(selected = "queue", visible = true, onGo = {}) {
                    DownloadsContent(board(), evening, speeds, noAbsolute, {}, {}, {}, {})
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telephonePlus() {
        captureRoboImage(shot("34-telephone-plus")) {
            OnScreen(phone) {
                TouchShell(selected = "more", visible = true, onGo = {}) { MoreScreen(thomas) {} }
            }
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun telephoneLecteurPause() {
        // Le lecteur passe en paysage : barre touchable, −10 s / +30 s, Quitter
        captureRoboImage(shot("35-telephone-menu-pause")) {
            OnScreen(ScreenLayout(FormFactor.PHONE, 891)) {
                PauseMenu(
                    info = play, meta = dune.toMeta(), position = 2_530_000, duration = 9_300_000, tracks = sampleTracks(),
                    absolute = noAbsolute, onResume = {}, onSeek = {}, onSelectTrack = { _, _ -> },
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletteAccueil() {
        captureRoboImage(shot("36-tablette-accueil")) {
            OnScreen(tablet) {
                TouchShell(selected = "home", visible = true, onGo = {}) {
                    HomeContent(homeState(), noAbsolute, {}, HomeActions(viewer = thomas, showMenu = false), now = evening)
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletteFicheFilm() {
        captureRoboImage(shot("37-tablette-fiche-film")) {
            OnScreen(tablet) { MovieContent(dune, play, noAbsolute, onPlay = { _, _ -> }, onSendToTv = {}) }
        }
    }

    // ── Écran Vidéos (dossiers hors médiathèque) ──

    private val kai = VideoListing(
        title = "Dragon Ball Kai",
        crumbs = listOf(VideoCrumb("Mangas Kai", "a"), VideoCrumb("Dragon Ball Kai", "b")),
        parent = "a",
        folders = listOf(VideoFolder("Films", "f1"), VideoFolder("Saison 2 (Buu)", "f2")),
        files = (1..8).map { n ->
            VideoFile(
                name = "DBK - Ep %02d.mkv".format(n), title = "Dragon Ball Kai - Episode %02d".format(n), token = "t$n",
                size = 350L * 1024 * 1024 + n * 7L * 1024 * 1024, watchId = "w$n", subtitles = if (n <= 3) 2 else 0,
            )
        },
    )
    private val kaiStates = mapOf(
        "w1" to WatchState(mediaType = "file", idType = "sha1", id = "w1", watched = true),
        "w2" to WatchState(mediaType = "file", idType = "sha1", id = "w2", watched = true),
        "w3" to WatchState(mediaType = "file", idType = "sha1", id = "w3", position = 750, total = 1380),
    )

    @Test
    fun videos() {
        captureRoboImage(shot("25-videos")) {
            ArrMadaTheme { VideosContent(kai, kaiStates, {}, {}, {}) }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telephoneVideos() {
        captureRoboImage(shot("38-telephone-videos")) {
            OnScreen(phone) {
                TouchShell(selected = "more", visible = true, onGo = {}) { VideosContent(kai, kaiStates, {}, {}, {}) }
            }
        }
    }

    // ── Série maison (Naruto Kai) : même écran Série, arcs en pastilles ──

    @Test
    fun serieMaisonKai() {
        val titles = listOf("Le Pays des Vagues", "Le ninja copieur", "Zabuza le démon", "Le pont des héros", "Haku", "Le serment")
        val kaiDetail = LocalSeriesDetail(
            id = 3, title = "Naruto Kai", badge = "Kai", year = 2002, fanartUrl = "https://img/naruto",
            overview = "Naruto, sans les épisodes de remplissage : l'histoire du manga, au rythme du manga.",
            seasons = listOf(
                LocalSeason(1, "Arc 01 - Pays des Vagues", titles.mapIndexed { i, t ->
                    LocalEpisode(1, i + 1, t, token = "t$i", watchId = "w$i", image = "https://img/nk$i")
                }),
                LocalSeason(2, "Arc 02 - Examen Chunin", (15..22).map { LocalEpisode(2, it, "Épisode $it", token = "u$it", watchId = "x$it") }),
                LocalSeason(3, "Arc 03 - Invasion de Konoha", (23..30).map { LocalEpisode(3, it, "Épisode $it", token = "v$it", watchId = "y$it") }),
            ),
        )
        val states = listOf(
            WatchState(mediaType = "file", idType = "sha1", id = "w0", watched = true, updatedAt = "2026-10-20"),
            WatchState(mediaType = "file", idType = "sha1", id = "w1", watched = true, updatedAt = "2026-10-21"),
            WatchState(mediaType = "file", idType = "sha1", id = "w2", position = 600, total = 1380, updatedAt = "2026-10-22"),
        )
        val series = LocalSeriesLogic.toDetail(kaiDetail)
        val byEpisode = LocalSeriesLogic.states(kaiDetail, states)
        captureRoboImage(shot("26-serie-maison-kai")) {
            ArrMadaTheme {
                SeriesContent(
                    series = series, season = 1,
                    rows = SeriesLogic.rows(series.seasons[0], LocalSeriesLogic.thumbnails(kaiDetail, 1), byEpisode),
                    nextUp = SeriesLogic.nextUp(series, byEpisode), seasonSubtitle = { "${it.episodes.size} épisodes" },
                    absolute = noAbsolute, onSeason = {}, onPlay = { _, _ -> }, onMissing = {}, onMark = { _, _ -> }, onDownload = null,
                )
            }
        }
    }

    @Test
    fun precedemment() {
        // « Précédemment dans… » : série pas regardée depuis 12 jours
        val previous = EpisodeInfo(
            seasonNumber = 2, episodeNumber = 4, title = "Retour sur Cérès", hasFile = true,
            overview = "Holden et l’équipage du Rocinante reviennent sur Cérès, où la station est en pleine révolte. " +
                "Miller enquête sur la disparition de Julie Mao et découvre un lien avec la protomolécule.",
        )
        val recap = Recap(seriesTitle = "The Expanse", previous = previous, awayDays = 12, fanart = "https://img/fanart-expanse")
        captureRoboImage(shot("40-precedemment-dans")) {
            ArrMadaTheme(UiTheme.CLASSIC) { RecapScreen(recap, "S02E05", noAbsolute, onStart = {}, onReplayPrevious = {}, onExit = {}) }
        }
    }

    // ── Pendant la lecture, un habillage par thème ──

    /** « Passer l'intro », « Passer en 1080p ? » et « Épisode suivant », posés en bas à droite comme dans le lecteur. */
    private fun cardsShot(name: String, theme: UiTheme) {
        val next = UpNext(PlayRequest("episode", 280619, 2, 5), "S02E05", "Apogée", "https://img/next")
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AsyncImage(model = "https://img/backdrop-lecture", contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Column(
                        Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 28.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                    ) {
                        SkipButton("Passer l’intro")
                        fr.arrmada.app.ui.player.QualityCard(
                            "Le réseau ne suit pas ce fichier 4K. Passer en 1080p ?",
                            accept = "Passer en 1080p", decline = "Non merci", onAccept = {}, onDecline = {},
                        )
                        UpNextCard(next, 7, absolute = { it }, show = "The Expanse")
                    }
                }
            }
        }
    }

    /** Note Trakt de fin de film : déjà noté 3,5 ★ (revisionnage). */
    private fun ratingShot(name: String, theme: UiTheme) {
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AsyncImage(model = "https://img/backdrop-lecture", contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    fr.arrmada.app.ui.player.RatingCard(
                        fr.arrmada.app.data.TraktStep("movie", "Ce film", current = 7), position = 0, count = 1,
                        onRate = {}, onSkip = {}, title = "Dune", poster = "https://img/poster-dune",
                    )
                }
            }
        }
    }

    /** « Précédemment dans » : The Expanse, pas regardée depuis 12 jours. */
    private fun recapShot(name: String, theme: UiTheme) {
        val previous = EpisodeInfo(
            seasonNumber = 2, episodeNumber = 4, title = "Retour sur Cérès", hasFile = true,
            overview = "Holden et l’équipage du Rocinante reviennent sur Cérès, où la station est en pleine révolte. " +
                "Miller enquête sur la disparition de Julie Mao et découvre un lien avec la protomolécule.",
        )
        val recap = Recap(seriesTitle = "The Expanse", previous = previous, awayDays = 12, fanart = "https://img/fanart-expanse")
        captureRoboImage(shot(name)) {
            ArrMadaTheme(theme) { RecapScreen(recap, "S02E05", noAbsolute, onStart = {}, onReplayPrevious = {}, onExit = {}) }
        }
    }

    @Test fun cartesLectureCinema() = cardsShot("59-cartes-lecture-cinema", UiTheme.CINEMA)
    @Test fun cartesLectureRail() = cardsShot("59-cartes-lecture-rail", UiTheme.RAIL)
    @Test fun cartesLectureMosaique() = cardsShot("59-cartes-lecture-mosaique", UiTheme.MOSAIC)
    @Test fun noteTraktCinema() = ratingShot("59-note-trakt-cinema", UiTheme.CINEMA)
    @Test fun noteTraktRail() = ratingShot("59-note-trakt-rail", UiTheme.RAIL)
    @Test fun noteTraktMosaique() = ratingShot("59-note-trakt-mosaique", UiTheme.MOSAIC)
    @Test fun precedemmentCinema() = recapShot("60-precedemment-cinema", UiTheme.CINEMA)
    @Test fun precedemmentRail() = recapShot("60-precedemment-rail", UiTheme.RAIL)
    @Test fun precedemmentMosaique() = recapShot("60-precedemment-mosaique", UiTheme.MOSAIC)
}
