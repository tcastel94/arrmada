package fr.arrmada.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.data.CaseLogic
import fr.arrmada.app.data.MovieDetail
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.TraktLogic
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/** Place laissée à droite au boîtier et à son disque sorti. */
private val CaseRoom = 360.dp

/** Nom des tuiles techniques dans ce thème (la carte technique dit « Vidéo » et « Audio »). */
private val TILE_NAMES = mapOf("Vidéo" to "Image", "Audio" to "Son")

/**
 * Fiche film du thème Mosaïque : un grand titre dans la police à
 * empattements du thème, le boîtier et son disque à droite, puis des tuiles
 * d'information (Notes, Image, Son, Sous-titres) et la distribution.
 */
@Composable
internal fun MovieMosaic(view: MovieView) {
    val m = view.m
    val absolute = view.absolute
    KenBurnsBackdrop(url = absolute(m.images.fanart ?: m.images.landscape), video = view.backdropVideo) {
        DiscCase(
            format = CaseLogic.format(m.hasFile, m.file),
            poster = absolute(m.images.poster),
            discart = absolute(m.images.discart),
            title = m.title,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 46.dp, end = 40.dp),
        )
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(top = 40.dp, bottom = 27.dp)) {
            // ── Titre et boutons, à gauche du boîtier ──
            Column(Modifier.padding(start = gutter, end = CaseRoom)) {
                Text(
                    kicker(m),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.8.sp),
                    color = ArrColors.TextSecondary, // le bleu est réservé à ce qui est en cours (progression, élément actif)
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
                val long = m.title.length > 22
                Text(
                    m.title,
                    style = LocalThemeFonts.current.display.copy(fontSize = if (long) 34.sp else 50.sp, lineHeight = if (long) 38.sp else 52.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    facts(m),
                    style = MaterialTheme.typography.labelLarge,
                    color = ArrColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    m.overview.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArrColors.TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 500.dp).padding(top = 8.dp),
                )
                MovieActions(view, Modifier.padding(top = 16.dp))
                ResumeLine(view, Modifier.padding(top = 12.dp))
            }

            // ── Tuiles : Notes, puis une par ligne technique ── (de l'information : elles ne prennent pas le focus)
            val notes = movieNotes(m.ratings)
            val mine = TraktLogic.badge(view.traktRating)
            Row(
                Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Quatre cases de même largeur ; une tuile absente laisse sa case vide (les autres ne s'étirent pas)
                var shown = 0
                if (notes.isNotEmpty() || mine != null) {
                    shown++
                    InfoTile("Notes", Modifier.weight(1f).heightIn(min = TileHeight)) {
                        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            notes.take(3).forEach { (value, source) ->
                                Column {
                                    Text(value, style = LocalThemeFonts.current.tile.copy(fontSize = 22.sp, lineHeight = 28.sp), maxLines = 1)
                                    Text(source, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1)
                                }
                            }
                        }
                        if (mine != null) {
                            Text(mine, style = MaterialTheme.typography.labelMedium, color = ArrColors.AccentText, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                view.spec.forEach { line ->
                    shown++
                    InfoTile(TILE_NAMES[line.label] ?: line.label, Modifier.weight(1f).heightIn(min = TileHeight)) {
                        Text(
                            line.value,
                            style = LocalThemeFonts.current.tile.copy(fontSize = 16.sp, lineHeight = 21.sp),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                repeat(4 - shown) { Spacer(Modifier.weight(1f)) }
            }

            // ── Distribution ── OK sur un acteur : sa filmographie
            CastRow(m.cast, pageScroll, view.onPerson, Modifier.padding(top = 18.dp), startPadding = gutter, endPadding = gutter)
        }
    }
}

/** Hauteur minimale d'une tuile : elles restent alignées quel que soit leur contenu. */
private val TileHeight = 84.dp

/** « FILM · SCIENCE-FICTION · 2021 » */
private fun kicker(m: MovieDetail): String =
    listOfNotNull("Film", m.genres.firstOrNull(), m.year?.toString()).joinToString("  ·  ").uppercase()

/** « 2 h 35  ·  Tous publics  ·  Aventure, Drame » : le reste des faits (année et premier genre sont au-dessus du titre). */
private fun facts(m: MovieDetail): String = listOfNotNull(
    m.runtime?.takeIf { it > 0 }?.let { TonightLogic.duration(it * 60) },
    m.certification?.takeIf { it.isNotBlank() },
    m.genres.drop(1).take(2).joinToString(", ").ifBlank { null },
).joinToString("  ·  ")
