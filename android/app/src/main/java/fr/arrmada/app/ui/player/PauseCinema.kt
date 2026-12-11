package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.GlassStrong
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.PauseScrim
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.Pressed
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/**
 * Menu pause du thème Cinéma (planche « A · Menu pause ») : l'image figée
 * en grand, tout le texte en bas à gauche comme le héros de l'accueil.
 * De haut en bas : surtitre, titre (logo, sinon en capitales), épisode,
 * « Reste … · fini vers … » ; les réglages en pastilles avec leur valeur
 * (Reprendre blanche au focus) ; la barre de lecture ; les onglets
 * soulignés et leur rangée.
 */
@Composable
internal fun PauseCinema(view: PauseView) {
    Box(Modifier.fillMaxSize().background(PauseScrim)) {
        PauseTopBar(view) {
            Text(
                "❚❚  EN PAUSE",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.4.sp),
                color = Color.White,
            )
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 22.dp)) {
            Column(Modifier.padding(horizontal = gutter)) {
                // ── Surtitre, titre, épisode, temps restant ──
                pauseKicker(view.meta)?.let {
                    Text(
                        it.uppercase(),
                        style = kickerStyle(),
                        color = ArrColors.TextSecondary, // le bleu est réservé à ce qui avance
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val logo = view.absolute(view.meta?.logo)
                if (logo != null) {
                    AsyncImage(
                        model = logo,
                        contentDescription = view.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier.padding(top = 6.dp).heightIn(max = 64.dp).widthIn(max = 360.dp),
                    )
                } else {
                    // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
                    val long = view.title.length > 24
                    Text(
                        view.title.uppercase(),
                        style = LocalThemeFonts.current.display.copy(fontSize = if (long) 24.sp else 30.sp, lineHeight = if (long) 29.sp else 36.sp),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp).widthIn(max = 640.dp),
                    )
                }
                view.meta?.subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                view.remainingLine?.let {
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = ArrColors.TextSecondary, modifier = Modifier.padding(top = 6.dp))
                }

                // ── Réglages : Reprendre, puis chacun avec sa valeur ──
                Row(
                    Modifier.padding(top = 14.dp).pauseButtons(view),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CinemaPill(
                        label = "Reprendre",
                        value = null,
                        glyph = { SettingGlyph(GlassIcons.Play, 16.dp) },
                        open = false,
                        onClick = view.onResume,
                        modifier = Modifier.focusRequester(view.resumeFocus).downToContent(view),
                    )
                    view.settings.forEach { setting ->
                        CinemaPill(
                            label = setting.label,
                            value = setting.value,
                            glyph = { SettingGlyph(settingIcon(setting.kind)) },
                            open = setting.open,
                            onClick = setting.onClick,
                            modifier = Modifier.focusRequester(setting.focus).downToContent(view),
                        )
                    }
                }

                // ── Barre de lecture : temps écoulé à gauche, fin et temps restant à droite ──
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.Bottom) {
                    Text(formatClock(view.position / 1000), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    Spacer(Modifier.weight(1f))
                    Text("Fin à ${view.endsAt}", style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary)
                    Spacer(Modifier.width(14.dp))
                    Text("−" + formatClock(view.remaining), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                }
                PauseScrubber(view, Modifier.padding(top = 4.dp))

                // ── Onglets, et ce que fait OK dans la rangée ──
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PauseTabs(view, Modifier.padding(start = 0.dp))
                    Spacer(Modifier.weight(1f))
                    okHint(view)?.let { KeyHint("OK", it) }
                }
            }

            // ── Rangée de l'onglet, ou panneau ouvert (pleine largeur : elle défile jusqu'au bord) ──
            Box(Modifier.fillMaxWidth().height(158.dp).padding(top = 12.dp)) {
                view.content()
            }
        }
    }
}

/**
 * Pastille de réglage Cinéma : pictogramme, nom en gras, valeur plus
 * claire (« Audio  Français »). Verre au repos, plus claire quand son
 * panneau est ouvert, blanche au focus.
 */
@Composable
private fun CinemaPill(
    label: String,
    value: String?,
    glyph: @Composable () -> Unit,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp).widthIn(max = 280.dp).tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(PillShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (open) GlassStrong else Color(0x24FFFFFF),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
            pressedContainerColor = Pressed,
            pressedContentColor = Ink,
        ),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp).height(40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            glyph()
            Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
            if (value != null) {
                // Valeur plus discrète que le nom, au repos comme au focus
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall,
                    color = LocalContentColor.current.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
