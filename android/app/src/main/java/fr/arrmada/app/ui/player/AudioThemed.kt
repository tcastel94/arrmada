package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.SubMenuScrim
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/*
 * Réglages audio des thèmes refaits (planches « 3 · Bouton Audio : Réglages
 * audio »). Les blocs (son conseillé, décodage auto, pistes, ampli) viennent
 * d'AudioSettings.kt : ici on ne fait que les ranger. Le bleu reste réservé
 * à ce qui est actif (la coche ✓ du choix en cours) ; intitulés en gris clair.
 */

/** Petit intitulé en capitales espacées (« SON CONSEILLÉ »), gris clair. */
@Composable
private fun AudioKicker(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = kickerStyle(),
        color = ArrColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

// ── Cinéma ──

/**
 * Cinéma (planche A) : le titre en surtitre, « AUDIO » en grandes capitales,
 * la pièce ; puis « SON CONSEILLÉ », « PISTE AUDIO » et l'ampli en sections
 * à intitulé en petites capitales, posées sur le voile, sans cartes.
 */
@Composable
internal fun AudioCinema(p: AudioParts) {
    Column(
        Modifier
            .fillMaxSize()
            .background(SubMenuScrim)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = gutter, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                p.title?.let { AudioKicker(it) }
                Text(
                    "AUDIO",
                    style = LocalThemeFonts.current.display.copy(fontSize = 34.sp, lineHeight = 40.sp),
                    color = Color.White,
                )
                Text(p.audio.room, style = MaterialTheme.typography.bodyLarge, color = Dim)
            }
            BackToMenu(p)
        }

        CinemaAudioSection("Son conseillé") {
            AdviceText(p, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
            AdviceDecoding(p)
        }
        CinemaAudioSection("Piste audio") { AudioTracks(p) }
        if (p.showAmp) CinemaAudioSection(p.ampTitle) { AmpControls(p) }

        KeyHint("Retour", "Revenir au menu pause")
    }
}

/** Section Cinéma : intitulé en petites capitales, puis son contenu, sans carte autour. */
@Composable
private fun CinemaAudioSection(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AudioKicker(label)
        content()
    }
}

// ── Rail ──

/** Colonne de gauche du Rail : le bleu nuit du menu latéral de l'accueil Rail. */
private val RailSide = Color(0xFF0D121C)

/**
 * Rail (planche B) : à gauche une colonne de 300 dp (bouton « ‹ Menu pause »,
 * le titre, « Audio », la pièce, la carte Son conseillé) ; à droite les
 * pistes puis l'ampli.
 */
@Composable
internal fun AudioRail(p: AudioParts) {
    Row(Modifier.fillMaxSize().background(SubMenuScrim)) {
        Column(
            Modifier
                .width(300.dp)
                .fillMaxHeight()
                .background(RailSide)
                .verticalScroll(rememberScrollState())
                .padding(start = gutter, end = 22.dp, top = 28.dp, bottom = 24.dp),
        ) {
            BackToMenu(p)
            Spacer(Modifier.height(22.dp))
            p.title?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, color = ArrColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "Audio",
                style = LocalThemeFonts.current.display.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
            Text(p.audio.room, style = MaterialTheme.typography.bodyMedium, color = Dim)

            // Carte Son conseillé, comme les cartes de l'accueil Rail
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .background(ArrColors.CardDeep, shape)
                    .border(1.dp, Color(0x14FFFFFF), shape)
                    .padding(14.dp),
            ) {
                Text("Son conseillé", style = MaterialTheme.typography.labelMedium, color = Dim)
                AdviceText(p, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), detailMaxWidth = 240.dp)
                AdviceDecoding(p, stacked = true)
            }

            Spacer(Modifier.height(18.dp))
            KeyHint("Retour", "Revenir au menu pause")
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = gutter, top = 84.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Piste audio", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                AudioTracks(p)
            }
            if (p.showAmp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.ampTitle, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    AmpControls(p)
                }
            }
        }
    }
}

// ── Mosaïque ──

private val MosaicAudioTile = Color(0x14FFFFFF)
private val MosaicAudioShape = RoundedCornerShape(14.dp)

/**
 * Mosaïque (planche C) : le titre en surtitre, « Audio » en grande italique ;
 * une tuile Son conseillé (deux tiers) et une tuile de la pièce (« 7.2.2
 * enceintes » en grands chiffres) ; puis les pistes et l'ampli en tuile.
 */
@Composable
internal fun AudioMosaic(p: AudioParts) {
    val fonts = LocalThemeFonts.current
    Column(
        Modifier
            .fillMaxSize()
            .background(SubMenuScrim)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = gutter, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                p.title?.let { AudioKicker(it) }
                Text("Audio", style = fonts.display.copy(fontSize = 40.sp, lineHeight = 46.sp), color = Color.White)
            }
            BackToMenu(p)
        }

        // ── Son conseillé (deux tiers) et la pièce (un tiers), même hauteur ──
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MosaicTile(Modifier.weight(2f)) {
                AudioKicker("Son conseillé")
                AdviceText(p, fonts.tile.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                AdviceDecoding(p)
            }
            MosaicTile(Modifier.weight(1f)) {
                val speakers = p.audio.speakers
                AudioKicker(p.audio.place ?: "La pièce")
                Spacer(Modifier.weight(1f))
                if (speakers != null) {
                    // « 7.2.2 enceintes » : le chiffre en grand, le mot à côté
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(speakers, style = fonts.tile.copy(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold), color = Color.White)
                        Text("enceintes", style = MaterialTheme.typography.labelLarge, color = Dim, modifier = Modifier.padding(start = 8.dp, bottom = 5.dp))
                    }
                } else {
                    Text(p.audio.room, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                }
            }
        }

        // ── Pistes : les cartes de choix sont déjà des tuiles ──
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AudioKicker("Piste audio")
            AudioTracks(p)
        }

        // ── Ampli en tuile pleine largeur ──
        if (p.showAmp) {
            MosaicTile(Modifier.fillMaxWidth()) {
                AudioKicker(p.ampTitle)
                AmpControls(p)
            }
        }

        KeyHint("Retour", "Revenir au menu pause")
    }
}

/** Tuile de la Mosaïque : verre léger, coins de 14 dp, contenu empilé. */
@Composable
private fun MosaicTile(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxHeight().background(MosaicAudioTile, MosaicAudioShape)) {
        Column(Modifier.fillMaxHeight().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}
