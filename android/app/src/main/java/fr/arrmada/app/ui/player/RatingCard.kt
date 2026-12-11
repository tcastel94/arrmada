package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.PlayerKeyLogic
import fr.arrmada.app.data.TraktLogic
import fr.arrmada.app.data.TraktStep
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassCard
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import fr.arrmada.app.ui.theme.layoutTheme

// Note de fin de lecture pour Trakt (ADR-022) : 5 étoiles, demi-étoiles
// (les 10 niveaux de Trakt). ← / → par demi-étoile, OK valide, Retour passe.
// Au doigt : un appui sur la moitié gauche / droite d'une étoile.

/** Notes en cours à la sortie d'un titre : [steps] dans l'ordre, puis [after] (épisode suivant, retour…). */
data class RatingSession(val steps: List<TraktStep>, val index: Int, val after: () -> Unit)

private val StarGold = Color(0xFFFFC93C)
private val StarEmpty = Color(0x40FFFFFF)

/**
 * Carte de note posée sur l'image figée. [step] : ce qu'on note (« Ce film »,
 * « Épisode S01E04 », « Saison 1 de … », « La série … ») ; [position] / [count] :
 * étape en cours (épisode, puis saison, puis série). [onRate] reçoit 1 à 10.
 *
 * [title] (le titre lu) et [poster] (son affiche, adresse complète) servent
 * aux thèmes refaits : Cinéma carte centrée, titre en capitales ; Rail avec
 * l'affiche à gauche ; Mosaïque avec la note en très grand (« 4 ★ sur 5 »).
 * Classique : carte de verre, inchangée. Touches identiques partout.
 */
@Composable
fun RatingCard(
    step: TraktStep,
    position: Int,
    count: Int,
    onRate: (Int) -> Unit,
    onSkip: () -> Unit,
    title: String? = null,
    poster: String? = null,
) {
    // Une carte neuve à chaque étape : la note déjà donnée (revisionnage), sinon rien
    var rating by remember(step) { mutableIntStateOf(TraktLogic.initial(step)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(step) { runCatching { focus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.key.nativeKeyCode
                when {
                    code == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { rating = TraktLogic.step(rating, forward = false); true }
                    code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { rating = TraktLogic.step(rating, forward = true); true }
                    PlayerKeyLogic.isConfirm(code) -> { if (rating > 0) onRate(rating) else onSkip(); true }
                    // Chiffres de la télécommande : 1 à 5 étoiles pleines d'un coup
                    code in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_5 -> {
                        rating = (code - android.view.KeyEvent.KEYCODE_0) * 2
                        true
                    }
                    else -> false // Retour : BackHandler du lecteur (passer)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val card = RatingView(step, position, count, rating, title?.ifBlank { null }, poster) { rating = it }
        when (layoutTheme()) {
            UiTheme.CLASSIC -> RatingClassic(card)
            UiTheme.CINEMA -> RatingCinema(card)
            UiTheme.RAIL -> RatingRail(card)
            UiTheme.MOSAIC -> RatingMosaic(card)
        }
    }
}

/** Ce que montrent toutes les cartes de note : l'étape, la note en cours, et le moyen de la changer au doigt. */
private class RatingView(
    val step: TraktStep,
    val position: Int,
    val count: Int,
    val rating: Int,
    val title: String?,
    val poster: String?,
    val onSet: (Int) -> Unit,
) {
    /** « Ta note sur Trakt », et « · 2/3 » quand il y a plusieurs notes à donner. */
    val kicker: String = if (count > 1) "Ta note sur Trakt · ${position + 1}/$count" else "Ta note sur Trakt"

    /** En grand : le titre lu ; à défaut, ce qu'on note. */
    val headline: String = title ?: step.label

    /** Sous le titre : ce qu'on note (« Épisode S01E04 »), sauf pour un film (« Ce film » redirait le titre). */
    val detail: String? = step.label.takeIf { title != null && step.kind != "movie" && it.isNotBlank() }
}

/** Les cinq étoiles (pleines, à moitié, vides). */
@Composable
private fun Stars(v: RatingView, size: Dp = 52.dp, spacing: Dp = 6.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
        for (index in 0 until 5) {
            StarCell(TraktLogic.star(index, v.rating), size, onHalf = { v.onSet(index * 2 + 1) }, onFull = { v.onSet(index * 2 + 2) })
        }
    }
}

/** « Ta note actuelle : 3,5 ★ » quand on revoit un titre déjà noté. */
@Composable
private fun CurrentRating(v: RatingView) {
    v.step.current?.takeIf { it in 1..TraktLogic.MAX }?.let { previous ->
        Text("Ta note actuelle : ${TraktLogic.stars(previous)} ★", style = MaterialTheme.typography.labelLarge, color = Dim)
    }
}

/** « 4 ★ · Très bien », ou « Choisis avec ← → » tant que rien n'est choisi. */
@Composable
private fun RatingLine(v: RatingView, withStars: Boolean = true) {
    Text(
        when {
            v.rating == 0 -> "Choisis avec ← →"
            withStars -> "${TraktLogic.stars(v.rating)} ★ · ${TraktLogic.label(v.rating)}"
            else -> TraktLogic.label(v.rating)
        },
        style = MaterialTheme.typography.titleMedium,
        color = if (v.rating == 0) Dim else Color.White,
    )
}

/** Rappels des touches : demi-étoile, noter (ou passer sans note), passer. */
@Composable
private fun RatingHints(v: RatingView) {
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KeyHint("← →", "Demi-étoile")
        KeyHint("OK", if (v.rating > 0) "Noter" else "Passer", primary = true)
        KeyHint("Retour", "Passer")
    }
}

/** Classique : carte de verre centrée, inchangée. */
@Composable
private fun RatingClassic(v: RatingView) {
    GlassCard(Modifier.widthIn(min = 420.dp, max = 560.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(v.kicker, style = MaterialTheme.typography.labelLarge, color = Dim)
            Text(v.step.label, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Stars(v)
            CurrentRating(v)
            RatingLine(v)
            RatingHints(v)
        }
    }
}

/** Cinéma : carte centrée, surtitre en capitales, titre en capitales (police d'affichage). */
@Composable
private fun RatingCinema(v: RatingView) {
    OverlayCard(Modifier.widthIn(min = 420.dp, max = 600.dp)) {
        Column(
            Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CardKicker(v.kicker, UiTheme.CINEMA)
            Text(
                v.headline.uppercase(),
                style = LocalThemeFonts.current.display.copy(fontSize = 24.sp, lineHeight = 30.sp),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            v.detail?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = ArrColors.TextSecondary) }
            Stars(v, size = 48.dp)
            CurrentRating(v)
            RatingLine(v)
            RatingHints(v)
        }
    }
}

/** Rail : l'affiche à gauche, à droite le titre, les étoiles et les touches. */
@Composable
private fun RatingRail(v: RatingView) {
    OverlayCard(Modifier.widthIn(min = 460.dp, max = 640.dp)) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            v.poster?.let {
                AsyncImage(
                    model = it,
                    contentDescription = v.headline,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(100.dp).height(150.dp).clip(RoundedCornerShape(10.dp)).background(ArrColors.Card),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardKicker(v.kicker, UiTheme.RAIL)
                Text(
                    v.headline,
                    style = LocalThemeFonts.current.display.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                v.detail?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = ArrColors.TextSecondary) }
                Stars(v, size = 40.dp, spacing = 4.dp)
                CurrentRating(v)
                RatingLine(v)
                RatingHints(v)
            }
        }
    }
}

/** Mosaïque : la note en très grand dans sa tuile (« 4 ★ sur 5 »), le titre en italique à côté. */
@Composable
private fun RatingMosaic(v: RatingView) {
    OverlayCard(Modifier.widthIn(min = 500.dp, max = 660.dp)) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .size(width = 120.dp, height = 140.dp)
                    .background(Color(0x14FFFFFF), RoundedCornerShape(14.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    if (v.rating == 0) "–" else TraktLogic.stars(v.rating),
                    style = LocalThemeFonts.current.tile.copy(fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text("★ sur 5", style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardKicker(v.kicker, UiTheme.MOSAIC)
                Text(
                    v.headline,
                    style = LocalThemeFonts.current.display.copy(fontSize = 30.sp, lineHeight = 36.sp),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                v.detail?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = ArrColors.TextSecondary) }
                Stars(v, size = 36.dp, spacing = 4.dp)
                CurrentRating(v)
                // La note est déjà écrite en grand : ici, seulement son libellé
                RatingLine(v, withStars = false)
                RatingHints(v)
            }
        }
    }
}

/** Une étoile : pleine, moitié (moitié gauche dorée) ou vide ; au doigt, chaque moitié se touche. */
@Composable
private fun StarCell(state: TraktLogic.Star, cell: Dp, onHalf: () -> Unit, onFull: () -> Unit) {
    val glyph = (cell.value * 46f / 52f).sp // l'étoile remplit sa case comme avant (46 sp dans 52 dp)
    Box(Modifier.size(cell), contentAlignment = Alignment.Center) {
        Text("★", fontSize = glyph, color = if (state == TraktLogic.Star.FULL) StarGold else StarEmpty)
        if (state == TraktLogic.Star.HALF) {
            Text(
                "★",
                fontSize = glyph,
                color = StarGold,
                modifier = Modifier.drawWithContent {
                    clipRect(right = size.width / 2) { this@drawWithContent.drawContent() }
                },
            )
        }
        // Zones tactiles sans focus (sinon la télécommande pourrait s'y arrêter)
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxSize().pointerInput(Unit) { detectTapGestures { onHalf() } })
            Box(Modifier.weight(1f).fillMaxSize().pointerInput(Unit) { detectTapGestures { onFull() } })
        }
    }
}
