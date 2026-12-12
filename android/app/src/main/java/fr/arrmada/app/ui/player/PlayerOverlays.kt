package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.data.PlaybackLogic
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.ArrButton
import fr.arrmada.app.ui.components.ArtImage
import fr.arrmada.app.ui.components.CardShape
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassCard
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.ProgressBar
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import fr.arrmada.app.ui.theme.layoutTheme

// Cartes et boutons posés sur la vidéo pendant la lecture : « Passer l'intro »,
// « Épisode suivant », « Passer en 1080p ? ». Chaque thème a son habillage
// (planches « Pendant la lecture ») ; Classique garde les cartes de verre.
// Mêmes touches partout : OK accepte, Retour refuse, le focus reste au lecteur.

/**
 * Bouton « Passer l'intro » : blanc à texte sombre, comme un bouton qui a le
 * focus dans le reste du lecteur (OK le déclenche), avec le rappel de la
 * touche à droite. Cinéma et Classique : pastille ; Rail : bouton à coins
 * arrondis avec le pictogramme « passer » ; Mosaïque : tuile blanche.
 */
@Composable
fun SkipButton(label: String) {
    val theme = layoutTheme()
    val shape: Shape = when (theme) {
        UiTheme.RAIL -> RoundedCornerShape(10.dp)
        UiTheme.MOSAIC -> RoundedCornerShape(14.dp)
        else -> PillShape
    }
    Row(
        Modifier
            .then(if (theme == UiTheme.MOSAIC) Modifier.border(2.dp, Color(0x66FFFFFF), shape) else Modifier)
            .background(Color.White, shape)
            .padding(
                start = if (theme == UiTheme.MOSAIC) 20.dp else if (theme == UiTheme.RAIL) 14.dp else 22.dp,
                end = 8.dp,
                top = if (theme == UiTheme.MOSAIC) 12.dp else 8.dp,
                bottom = if (theme == UiTheme.MOSAIC) 12.dp else 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (theme == UiTheme.RAIL) {
            // ▶| : « passer à la suite »
            Text("⏭", style = MaterialTheme.typography.titleSmall, color = Ink)
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (theme == UiTheme.MOSAIC) FontWeight.Bold else FontWeight.Medium),
            color = Ink,
        )
        Text(
            "OK",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.background(Ink, PillShape).padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/** Carte de qualité : proposition du 1080p, puis « Toujours lire en 1080p ? ». */
internal enum class QualityCardKind { SUGGEST, ALWAYS }

/** La carte de qualité s'efface seule au bout de 20 s. */
internal const val QUALITY_CARD_MS = 20_000L

/** Habillage d'une carte sur l'image : forme, fond, liseré (1 dp). */
internal data class OverlayLook(val shape: Shape, val fill: Color, val edge: Color)

/**
 * Habillage des cartes sur l'image selon le thème refait : Cinéma nuit
 * translucide, Rail bleu nuit des panneaux, Mosaïque bleu nuit plus profond
 * à coins de 14 dp. Le liseré est un blanc translucide partout : le bleu est
 * réservé à ce qui avance (compte à rebours, progression).
 */
internal fun overlayLook(theme: UiTheme): OverlayLook = when (theme) {
    UiTheme.CINEMA -> OverlayLook(RoundedCornerShape(12.dp), Color(0xE60B0F17), Color(0x1FFFFFFF))
    UiTheme.RAIL -> OverlayLook(RoundedCornerShape(12.dp), Color(0xF2121826), Color(0x14FFFFFF))
    else -> OverlayLook(RoundedCornerShape(14.dp), Color(0xF0141D33), Color(0x1AFFFFFF))
}

/**
 * Fond des cartes sur l'image (Épisode suivant, Passer en 1080p ?) selon le
 * thème ([overlayLook]). Classique : verre.
 */
@Composable
internal fun OverlayCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val theme = layoutTheme()
    if (theme == UiTheme.CLASSIC) {
        GlassCard(modifier) { Column(content = content) }
        return
    }
    val (shape, fill, edge) = overlayLook(theme)
    Column(
        modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape),
        content = content,
    )
}

/** Petit intitulé des cartes : en capitales espacées (Cinéma, Mosaïque), en clair au Rail, gris clair partout. */
@Composable
internal fun CardKicker(text: String, theme: UiTheme) {
    Text(
        if (theme == UiTheme.RAIL) text else text.uppercase(),
        style = if (theme == UiTheme.RAIL) MaterialTheme.typography.labelMedium else kickerStyle(),
        color = ArrColors.TextSecondary,
        maxLines = 1,
    )
}

/**
 * Carte non bloquante façon « Épisode suivant » : à la télécommande, OK
 * accepte et Retour refuse (le focus reste sur le lecteur) ; au doigt, les
 * deux boutons. Elle reprend le fond de la carte Épisode suivant du thème.
 */
@Composable
internal fun QualityCard(message: String, accept: String, decline: String, onAccept: () -> Unit, onDecline: () -> Unit) {
    val touch = LocalScreen.current.isTouch
    val theme = layoutTheme()
    OverlayCard(Modifier.widthIn(max = 440.dp)) {
        Column(if (theme == UiTheme.CLASSIC) Modifier else Modifier.padding(16.dp)) {
            if (theme == UiTheme.CLASSIC) {
                Text("Qualité de lecture", style = MaterialTheme.typography.labelLarge, color = Dim)
            } else {
                CardKicker("Qualité de lecture", theme)
            }
            Text(message, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (touch) {
                    // Au doigt : de vrais boutons (pastilles de verre)
                    ArrButton(accept, onAccept, primary = true)
                    ArrButton(decline, onDecline)
                } else {
                    // À la télécommande : rien à viser, OK et Retour suffisent
                    KeyHint("OK", accept, primary = true)
                    KeyHint("Retour", decline)
                }
            }
        }
    }
}

/**
 * Carte « Épisode suivant dans N s » (OK : maintenant ; Retour : non
 * merci), le compte à rebours en barre fine (bleue : c'est « en cours »).
 * [show] : la série (« The Expanse »), écrite avec le code de l'épisode
 * dans les thèmes refaits ; ignorée pour le film suivant d'une saga.
 *  - Cinéma : carte horizontale, titre de l'épisode en capitales ;
 *  - Rail : carte en colonne, l'image en haut, la barre sur son bord ;
 *  - Mosaïque : le nombre de secondes en très grand, l'image à droite ;
 *  - Classique : carte de verre, inchangée.
 */
@Composable
fun UpNextCard(next: UpNext, countdown: Int, absolute: (String?) -> String?, show: String? = null) {
    val movie = next.request.kind == "movie"
    // Film d'une saga : « Film suivant » (ADR-016), sinon « Épisode suivant »
    val what = if (movie) "Film suivant" else "Épisode suivant"
    val elapsed = 1f - countdown.toFloat() / PlaybackLogic.UP_NEXT_SECONDS
    // « The Expanse · S02E05 » ; un film n'a ni série ni code à rappeler
    val where = if (movie) null else listOfNotNull(show?.ifBlank { null }, next.code).joinToString(" · ")
    when (val theme = layoutTheme()) {
        UiTheme.CLASSIC -> UpNextClassic(next, countdown, absolute, what, elapsed)
        UiTheme.CINEMA -> OverlayCard(Modifier.widthIn(max = 480.dp)) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(absolute(next.image), next.title, Modifier.width(156.dp).height(88.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f)) {
                    CardKicker("$what · dans $countdown s", theme)
                    Text(
                        next.title.uppercase(),
                        style = LocalThemeFonts.current.display.copy(fontSize = 18.sp, lineHeight = 22.sp),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    where?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    ProgressBar(elapsed, Modifier.fillMaxWidth().padding(top = 8.dp))
                    UpNextHints()
                }
            }
        }
        UiTheme.RAIL -> OverlayCard(Modifier.width(240.dp)) {
            // L'image en haut, le compte à rebours sur son bord bas
            Box {
                ArtImage(absolute(next.image), next.title, Modifier.fillMaxWidth().height(126.dp))
                ProgressBar(elapsed, Modifier.align(Alignment.BottomStart).fillMaxWidth(), height = 3.dp)
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                CardKicker("$what · dans $countdown s", theme)
                Text(
                    if (movie) next.title else "${next.code} · ${next.title}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                show?.takeIf { !movie && it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                UpNextHints()
            }
        }
        UiTheme.MOSAIC -> OverlayCard(Modifier.widthIn(max = 500.dp)) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                // Le compte à rebours en très grand : on voit d'un coup d'œil le temps qu'il reste
                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$countdown", style = LocalThemeFonts.current.tile.copy(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold), color = Color.White)
                    Text("secondes", style = MaterialTheme.typography.labelSmall, color = ArrColors.TextSecondary)
                }
                Column(Modifier.weight(1f)) {
                    CardKicker(what, theme)
                    Text(
                        next.title,
                        style = LocalThemeFonts.current.display.copy(fontSize = 24.sp, lineHeight = 28.sp),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    where?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    UpNextHints()
                }
                ArtImage(absolute(next.image), next.title, Modifier.width(144.dp).height(81.dp).clip(RoundedCornerShape(10.dp)))
            }
            ProgressBar(elapsed, Modifier.fillMaxWidth(), height = 3.dp)
        }
    }
}

/**
 * Rappels de touches de la carte Épisode suivant (tous thèmes).
 * FlowRow (rangée qui passe à la ligne) : dans une carte étroite (Rail,
 * Mosaïque), « Retour · Non merci » descend sous « OK · Maintenant » au lieu
 * d'être rogné ; dans une carte assez large, rendu identique à une rangée.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpNextHints() {
    FlowRow(
        Modifier.padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KeyHint("OK", "Maintenant", primary = true)
        KeyHint("Retour", "Non merci")
    }
}

/** Carte Épisode suivant du thème Classique, inchangée : carte de verre, vignette, barre, touches. */
@Composable
private fun UpNextClassic(next: UpNext, countdown: Int, absolute: (String?) -> String?, what: String, elapsed: Float) {
    GlassCard(Modifier.widthIn(max = 460.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtImage(absolute(next.image), next.title, Modifier.width(156.dp).height(88.dp).clip(CardShape))
            Column(Modifier.weight(1f)) {
                Text("$what · dans $countdown s", style = MaterialTheme.typography.labelLarge, color = Dim)
                Text(
                    "${next.code} · ${next.title}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                ProgressBar(elapsed, Modifier.fillMaxWidth().padding(top = 8.dp))
                UpNextHints()
            }
        }
    }
}
