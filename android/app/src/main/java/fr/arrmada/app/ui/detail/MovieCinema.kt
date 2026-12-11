package fr.arrmada.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.TechCard
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.home.OutlineBadge
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/**
 * Fiche film du thème Cinéma : l'image du film sur tout l'écran, sans
 * boîtier. De haut en bas : titre (ou logo), faits, notes et pastilles
 * techniques, résumé sur trois lignes, boutons, ce qu'il reste à voir, puis
 * la distribution et la carte technique (la page défile quand le focus
 * descend dans la distribution).
 */
@Composable
internal fun MovieCinema(view: MovieView) {
    val m = view.m
    val absolute = view.absolute
    KenBurnsBackdrop(url = absolute(m.images.fanart ?: m.images.landscape), video = view.backdropVideo) {
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(start = gutter, top = 44.dp, end = gutter, bottom = 27.dp)) {
            // ── Logo ou titre ──
            val logo = absolute(m.images.bestLogo)
            if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = m.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.heightIn(max = 84.dp).widthIn(max = 360.dp),
                )
            } else {
                // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
                val long = m.title.length > 24
                Text(
                    m.title.uppercase(),
                    style = LocalThemeFonts.current.display.copy(fontSize = if (long) 27.sp else 38.sp, lineHeight = if (long) 32.sp else 43.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 620.dp),
                )
            }

            // ── Faits ──
            Text(
                movieMeta(m),
                style = MaterialTheme.typography.labelLarge,
                color = ArrColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp),
            )
            // ── Notes, puis pastilles techniques (4K, Dolby Vision, Atmos…) ──
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MovieRatings(view)
                techBadges(m.file).take(4).forEach { OutlineBadge(it) }
            }

            Text(
                m.overview.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = ArrColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 520.dp).padding(top = 12.dp),
            )

            MovieActions(view, Modifier.padding(top = 18.dp))
            ResumeLine(view, Modifier.padding(top = 14.dp))

            // ── Distribution ── OK sur un acteur : sa filmographie
            CastRow(m.cast, pageScroll, view.onPerson, Modifier.padding(top = 22.dp), endPadding = gutter)

            // ── Carte technique : le détail du fichier, sous la distribution ──
            if (view.spec.isNotEmpty()) TechCard(view.spec, Modifier.padding(top = 14.dp))
        }
    }
}
