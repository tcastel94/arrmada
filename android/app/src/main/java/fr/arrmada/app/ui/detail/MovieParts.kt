package fr.arrmada.app.ui.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.data.HomeTilesLogic
import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.data.RatingLogic
import fr.arrmada.app.data.Ratings
import fr.arrmada.app.data.TechSpecLogic
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.TraktLogic
import fr.arrmada.app.ui.components.ArrButton
import fr.arrmada.app.ui.components.Badge
import fr.arrmada.app.ui.components.ProgressBar
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.theme.ArrColors
import java.time.LocalDateTime

/*
 * Ce que les quatre gabarits de la fiche film ont en commun : les données
 * ([MovieView]), les boutons ([MovieActions]) et quelques briques. Un
 * gabarit (MovieCinema, MovieRail…) ne fait que *placer* ces éléments :
 * les règles (que fait OK, où reprendre, quoi dire quand la lecture est
 * impossible) sont écrites une seule fois, ici.
 */

/**
 * Tout ce qu'une fiche affiche et déclenche, quel que soit le thème.
 * [now] sert à dire « fini vers 22:40 ».
 */
class MovieView(
    val m: MovieDetail,
    val play: PlayInfo?,
    val absolute: (String?) -> String?,
    val onPlay: (movie: MovieDetail, startSeconds: Int) -> Unit,
    val onDownload: (MovieDetail) -> Unit = {},
    val backdropVideo: (@Composable () -> Unit)? = null, // bande-annonce en fond
    val onSendToTv: (() -> Unit)? = null, // téléphone / tablette
    val onTrailer: (() -> Unit)? = null, // null : pas de bande-annonce connue
    val onPerson: ((tmdbId: Long) -> Unit)? = null,
    val extraActions: @Composable () -> Unit = {}, // « Ma liste »
    val traktRating: Int? = null, // ma note Trakt (1 à 10)
    val now: LocalDateTime,
) {
    /** Position où reprendre, en secondes ; null : jamais commencé, ou déjà vu. */
    val resumeAt: Int? = play?.resume?.takeIf { !it.watched && it.position > 0 }?.position

    /** Jellyfin sait servir le film. Sinon les boutons de lecture expliquent pourquoi ([PlayInfo.reason]). */
    val playable: Boolean = play?.status == "ok"

    /** Durée en secondes : celle du fichier (Jellyfin), sinon celle de la fiche ; 0 : inconnue. */
    private val total: Int = play?.duration?.takeIf { it > 0 } ?: (m.runtime ?: 0) * 60

    /** Part déjà vue (0 à 1) d'un film commencé ; null : rien à montrer. */
    val progress: Float? = resumeAt?.takeIf { total > 0 }?.let { (it.toFloat() / total).coerceIn(0f, 1f) }

    /** « Reste 1 h 52 · fini vers 22:40 » pour un film commencé ; null sinon. */
    fun remaining(): String? = resumeAt?.let { HomeTilesLogic.remaining(it, total, now) }

    /** Lignes de la carte technique : Vidéo, Audio, Sous-titres (vide si le fichier n'est pas analysé). */
    val spec: List<TechSpecLogic.Line> = TechSpecLogic.lines(m.file, m.subtitles.flatMap { it.subtitles })
}

/** « 2021  ·  2 h 35  ·  Tous publics  ·  Science-fiction, Aventure, Drame » : ce qui existe, dans cet ordre. */
fun movieMeta(m: MovieDetail): String = listOfNotNull(
    m.year?.toString(),
    m.runtime?.takeIf { it > 0 }?.let { TonightLogic.duration(it * 60) },
    m.certification?.takeIf { it.isNotBlank() },
    m.genres.take(3).joinToString(", ").ifBlank { null },
).joinToString("  ·  ")

/**
 * Notes d'un film, valeur puis source : « 8,0 » IMDb, « 7,8 » TMDB, puis les
 * critiques (« 74 » Metacritic, « 83 % » RT). Une note absente ou nulle saute.
 */
fun movieNotes(ratings: Ratings): List<Pair<String, String>> = buildList {
    ratings.imdb?.takeIf { it > 0 }?.let { add(RatingLogic.format(it) to "IMDb") }
    ratings.tmdb?.takeIf { it > 0 }?.let { add(RatingLogic.format(it) to "TMDB") }
    ratings.metacritic?.takeIf { it > 0 }?.let { add(it.toInt().toString() to "Metacritic") }
    ratings.rottenTomatoes?.takeIf { it > 0 }?.let { add("${it.toInt()} %" to "RT") }
}

// ── Briques communes aux gabarits ──

/**
 * Les boutons de la fiche, dans le même ordre partout : lecture (ou
 * « Télécharger »), « Depuis le début », « Bande-annonce », « Sur la TV »,
 * « Ma liste ». L'action principale prend le focus à l'ouverture.
 *
 * La rangée défile (au doigt, ou en suivant le focus à la télécommande)
 * plutôt que d'écraser les derniers boutons.
 */
@Composable
fun MovieActions(view: MovieView, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val main = remember { FocusRequester() } // l'action principale
    val m = view.m
    val play = view.play
    val resumeAt = view.resumeAt
    // Lecture impossible : le bouton reste là et dit pourquoi, au lieu de ne rien faire
    val start = { seconds: Int ->
        if (view.playable) {
            view.onPlay(m, seconds)
        } else {
            Toast.makeText(context, play?.reason ?: "Lecture impossible : Jellyfin ne répond pas", Toast.LENGTH_LONG).show()
        }
    }
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (resumeAt != null) {
                ArrButton("Reprendre à ${formatClock(resumeAt.toLong())}", { start(resumeAt) }, primary = true, leading = "▶", modifier = Modifier.focusRequester(main))
                ArrButton("Depuis le début", { start(0) })
            } else if (m.hasFile) {
                ArrButton("Lire", { start(0) }, primary = true, leading = "▶", modifier = Modifier.focusRequester(main))
            } else {
                // Suivi par Radarr mais pas encore sur le disque
                ArrButton("Télécharger", { view.onDownload(m) }, primary = true, modifier = Modifier.focusRequester(main))
            }
            view.onTrailer?.let { ArrButton("Bande-annonce", it, leading = "🎬") }
            if (view.onSendToTv != null && view.playable) ArrButton("Sur la TV", view.onSendToTv, leading = "📺")
            view.extraActions()
        }
        if (play != null && !view.playable) {
            Text(play.reason ?: "", style = MaterialTheme.typography.labelMedium, color = ArrColors.Warning, modifier = Modifier.padding(top = 8.dp))
        }
    }
    LaunchedEffect(m.id) { runCatching { main.requestFocus() } }
}

/** Notes en pastilles : IMDb (ou TMDB), critiques, puis « Ma note ★ » du profil qui regarde. */
@Composable
fun MovieRatings(view: MovieView, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        RatingLogic.detailBadges(view.m.ratings).forEach { Badge(it) }
        TraktLogic.badge(view.traktRating)?.let { Badge(it, highlight = true) }
    }
}

/** Film commencé : barre de progression, puis « Reste 1 h 52 · fini vers 22:40 ». Rien sinon. */
@Composable
fun ResumeLine(view: MovieView, modifier: Modifier = Modifier, barWidth: Dp = 180.dp) {
    val progress = view.progress ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProgressBar(progress, Modifier.width(barWidth))
        view.remaining()?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1) }
    }
}

/**
 * Tuile d'information (thèmes Rail et Mosaïque) : une étiquette en petites
 * capitales, puis son contenu. Ce n'est pas un bouton : elle ne prend pas
 * le focus.
 */
@Composable
internal fun InfoTile(label: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.background(Color(0x14FFFFFF), shape).border(1.dp, Color(0x0FFFFFFF), shape).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
            color = ArrColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        content()
    }
}
