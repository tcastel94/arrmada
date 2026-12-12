package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.PauseScrim
import fr.arrmada.app.ui.components.Pressed
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/** Tuiles de la Mosaïque : verre très léger, coins de 14 dp (comme les tuiles de l'accueil Mosaïque). */
private val MosaicTile = Color(0x14FFFFFF)
private val MosaicTileShape = RoundedCornerShape(14.dp)

/**
 * Menu pause du thème Mosaïque (planche « C · Menu pause ») : un tableau de
 * tuiles. De haut en bas : surtitre, titre en grande italique, le temps
 * écoulé en grands chiffres avec « Reste … · fini vers … » et le temps
 * restant à droite, la barre de lecture **au-dessus** des tuiles ; les
 * tuiles Reprendre (plus large, avec le chapitre en cours), Audio,
 * Sous-titres, Qualité (nom en petites capitales, valeur en gros, détail
 * dessous) ; les onglets dans un bandeau et leur rangée.
 */
@Composable
internal fun PauseMosaic(view: PauseView) {
    val fonts = LocalThemeFonts.current
    Box(Modifier.fillMaxSize().background(PauseScrim)) {
        PauseTopBar(view) {
            Text("En pause", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 18.dp)) {
            Column(Modifier.padding(horizontal = gutter)) {
                // ── Surtitre et titre ──
                pauseKicker(view.meta)?.let {
                    Text(
                        it.uppercase(),
                        style = kickerStyle(),
                        color = ArrColors.TextSecondary, // le bleu est réservé à ce qui avance
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
                val long = view.title.length > 26
                Text(
                    view.title,
                    style = fonts.display.copy(fontSize = if (long) 32.sp else 40.sp, lineHeight = if (long) 38.sp else 46.sp),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp).widthIn(max = 720.dp),
                )
                view.meta?.subtitle?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                // ── Temps écoulé en grand, temps restant à droite, puis la barre ──
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                    Text(formatClock(view.position / 1000), style = fonts.tile.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold), color = Color.White)
                    Spacer(Modifier.weight(1f))
                    view.remainingLine?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge, color = ArrColors.TextSecondary)
                        Spacer(Modifier.width(14.dp))
                    }
                    Text("−" + formatClock(view.remaining), style = fonts.tile.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = Color.White)
                }
                PauseScrubber(view, Modifier.padding(top = 6.dp))

                // ── Tuiles : Reprendre (plus large), puis chaque réglage ──
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp).pauseButtons(view),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MosaicSettingTile(
                        weight = 1.4f,
                        onClick = view.onResume,
                        open = false,
                        modifier = Modifier.focusRequester(view.resumeFocus).downToContent(view),
                    ) {
                        SettingGlyph(GlassIcons.Play, 16.dp)
                        TileValue("Reprendre")
                        TileDetail(view.chapterLine)
                    }
                    view.settings.forEach { setting ->
                        MosaicSettingTile(
                            weight = 1f,
                            onClick = setting.onClick,
                            open = setting.open,
                            modifier = Modifier.focusRequester(setting.focus).downToContent(view),
                        ) {
                            Text(
                                setting.label.uppercase(),
                                style = kickerStyle(),
                                color = LocalContentColor.current.copy(alpha = 0.75f),
                                maxLines = 1,
                            )
                            TileValue(setting.value)
                            TileDetail(setting.detail)
                        }
                    }
                }

                // ── Onglets dans leur bandeau, et ce que fait OK dans la rangée ──
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PauseTabs(view)
                    Spacer(Modifier.weight(1f))
                    okHint(view)?.let { KeyHint("OK", it) }
                }
            }

            // ── Rangée de l'onglet (tuiles de chapitres, texte sur l'image), ou panneau ouvert ──
            // 158 dp comme les autres thèmes : la Distribution y tient avec les noms sur deux lignes
            Box(Modifier.fillMaxWidth().height(158.dp).padding(top = 8.dp)) {
                view.content()
            }
        }
    }
}

/**
 * Tuile de la rangée de réglages, 80 dp de haut : son contenu empilé
 * (nom ou pictogramme, valeur en gros, détail). Verre léger au repos, plus
 * clair quand son panneau est ouvert, blanche au focus.
 */
@Composable
private fun RowScope.MosaicSettingTile(
    weight: Float,
    onClick: () -> Unit,
    open: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.weight(weight).height(80.dp).tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(MosaicTileShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (open) Color(0x2EFFFFFF) else MosaicTile,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
            pressedContainerColor = Pressed,
            pressedContentColor = Ink,
        ),
    ) {
        Column(
            Modifier.fillMaxHeight().padding(horizontal = 16.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            content()
        }
    }
}

/** Valeur d'une tuile (« Français », « Reprendre ») dans la police des tuiles du thème. */
@Composable
private fun TileValue(text: String) {
    Text(
        text,
        style = LocalThemeFonts.current.tile.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Détail d'une tuile (« VFF · Dolby Digital Plus · 5.1 », « Chapitre 3 · … »), plus discret. */
@Composable
private fun TileDetail(text: String) {
    if (text.isBlank()) return
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = LocalContentColor.current.copy(alpha = 0.7f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
