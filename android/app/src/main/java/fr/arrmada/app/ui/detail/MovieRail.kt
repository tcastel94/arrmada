package fr.arrmada.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.ui.components.ArtImage
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.ProgressBar
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/** Largeur de l'affiche, colonne de gauche. */
private val PosterWidth = 190.dp

/**
 * Fiche film du thème Rail : l'affiche à gauche (avec la progression
 * dessous), les informations à droite. La technique est donnée en cartes,
 * une par ligne (Vidéo, Audio, Sous-titres), puis vient la distribution.
 * Le fond du film reste, très assombri : c'est l'affiche qui porte l'image.
 */
@Composable
internal fun MovieRail(view: MovieView) {
    val m = view.m
    val absolute = view.absolute
    KenBurnsBackdrop(url = absolute(m.images.fanart ?: m.images.landscape), video = view.backdropVideo) {
        Box(Modifier.fillMaxSize().background(Color(0xB80B0F17))) // voile : fond discret, texte lisible partout
        Row(Modifier.fillMaxSize().padding(start = gutter, top = 44.dp)) {
            // ── Affiche, progression ──
            Column(Modifier.width(PosterWidth)) {
                val shape = RoundedCornerShape(12.dp)
                ArtImage(
                    absolute(m.images.poster),
                    m.title,
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).border(1.dp, Color(0x1FFFFFFF), shape),
                )
                view.progress?.let { progress ->
                    ProgressBar(progress, Modifier.padding(top = 12.dp).fillMaxWidth())
                    view.remaining()?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            // ── Informations ── La colonne défile quand le focus descend dans la distribution
            val pageScroll = rememberScrollState()
            Column(Modifier.weight(1f).verticalScroll(pageScroll).padding(start = 30.dp, bottom = 27.dp)) {
                // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
                val long = m.title.length > 28
                Text(
                    m.title,
                    style = LocalThemeFonts.current.display.copy(fontSize = if (long) 24.sp else 32.sp, lineHeight = if (long) 29.sp else 38.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = gutter),
                )
                Text(
                    movieMeta(m),
                    style = MaterialTheme.typography.labelLarge,
                    color = ArrColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp, end = gutter),
                )
                MovieRatings(view, Modifier.padding(top = 8.dp))
                Text(
                    m.overview.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArrColors.TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 560.dp).padding(top = 10.dp, end = gutter),
                )

                MovieActions(view, Modifier.padding(top = 16.dp))

                // ── Technique : une carte par ligne (rien si le fichier n'est pas analysé) ──
                if (view.spec.isNotEmpty()) {
                    Row(Modifier.padding(top = 16.dp, end = gutter), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        view.spec.forEach { line ->
                            InfoTile(line.label, Modifier.weight(1f)) {
                                Text(
                                    line.value,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }

                // ── Distribution ── OK sur un acteur : sa filmographie
                CastRow(m.cast, pageScroll, view.onPerson, Modifier.padding(top = 18.dp), endPadding = gutter)
            }
        }
    }
}
