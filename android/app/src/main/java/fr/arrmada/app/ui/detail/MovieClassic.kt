package fr.arrmada.app.ui.detail

import androidx.compose.foundation.layout.Column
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
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.CaseLogic
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.TechCard
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors

/**
 * Fiche film du thème Classique, et de tous les thèmes sur téléphone et
 * tablette : la fiche d'origine. Fond, logo, notes, résumé, boutons, carte
 * technique, distribution ; à droite, le boîtier et son disque qui sort en
 * roulant (comme l'add-on Kodi).
 */
@Composable
internal fun MovieClassic(view: MovieView) {
    val m = view.m
    val absolute = view.absolute
    KenBurnsBackdrop(url = absolute(m.images.fanart ?: m.images.landscape), video = view.backdropVideo) {
        // Boîtier + disque, colonne de droite ; pas sur un écran étroit
        val wide = LocalScreen.current.wide
        if (wide) {
            DiscCase(
                format = CaseLogic.format(m.hasFile, m.file),
                poster = absolute(m.images.poster),
                discart = absolute(m.images.discart),
                title = m.title,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 46.dp, end = 40.dp),
            )
        }
        // Texte et boutons à gauche : la place du disque sorti est laissée libre.
        // La page défile : au doigt, et à la TV quand le focus descend dans la distribution (CastRow)
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(start = gutter, top = 36.dp, end = if (wide) 360.dp else gutter, bottom = 24.dp)) {
            // ── Logo ou titre ──
            val logo = absolute(m.images.bestLogo)
            if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = m.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.heightIn(max = 80.dp).widthIn(max = 340.dp),
                )
            } else {
                Text(m.title, style = MaterialTheme.typography.displayMedium)
            }

            // ── Faits, notes ── (la technique, 4K, Atmos…, est dans la carte sous les boutons)
            Text(movieMeta(m), style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary, modifier = Modifier.padding(top = 12.dp))
            MovieRatings(view, Modifier.padding(top = 8.dp))

            Text(
                m.overview.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = ArrColors.TextSecondary,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 560.dp).padding(top = 12.dp),
            )

            MovieActions(view, Modifier.padding(top = 18.dp))

            // ── Carte technique : Vidéo, Audio, Sous-titres (rien si le fichier n'est pas analysé) ──
            if (view.spec.isNotEmpty()) TechCard(view.spec, Modifier.padding(top = 16.dp))

            // ── Distribution ── OK sur un acteur : sa filmographie (comme la web app)
            CastRow(m.cast, pageScroll, view.onPerson, Modifier.padding(top = 22.dp), endPadding = gutter)
        }
    }
}
