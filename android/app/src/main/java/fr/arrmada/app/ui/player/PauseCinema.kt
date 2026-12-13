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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
                // Partage équitable de la largeur : des valeurs longues n'écrasent plus la dernière pastille
                FairShareRow(
                    spacing = 10.dp,
                    modifier = Modifier.padding(top = 14.dp).pauseButtons(view),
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
                PauseTimes(view, Modifier.padding(top = 16.dp))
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
 * Rangée des pastilles de réglage, largeur partagée équitablement (comme un
 * ordonnanceur qui partage le CPU) : la première pastille (Reprendre) garde
 * sa taille ; chaque autre reçoit la place qu'elle demande si elle le peut, et
 * ce qui reste est réparti à parts égales entre celles qui en voudraient plus.
 *
 * Pourquoi pas une simple Row : elle sert les pastilles dans l'ordre, et la
 * dernière (Qualité) prend ce qui reste, quitte à ne garder que « … ». Ici,
 * avec trois valeurs longues, chacune garde son nom entier et le début de sa
 * valeur ; une seule valeur longue s'affiche en entier tant qu'il y a la place.
 */
@Composable
private fun FairShareRow(spacing: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val first = measurables.first().measure(loose)
        val rest = measurables.drop(1)
        // Ce que chaque pastille demande : sa largeur naturelle, valeur entière
        val wants = rest.map { it.maxIntrinsicWidth(loose.maxHeight) }
        var left = (constraints.maxWidth - first.width - gap * rest.size).coerceAtLeast(0)
        // Des plus petites demandes aux plus grandes : une demande sous la part
        // équitable est servie en entier, et son reste profite aux suivantes
        val shares = IntArray(rest.size)
        val order = rest.indices.sortedBy { wants[it] }
        order.forEachIndexed { served, i ->
            shares[i] = minOf(wants[i], left / (order.size - served))
            left -= shares[i]
        }
        val placed = listOf(first) + rest.mapIndexed { i, m -> m.measure(loose.copy(maxWidth = shares[i])) }
        val height = placed.maxOf { it.height }
        layout(placed.sumOf { it.width } + gap * rest.size, height) {
            var x = 0
            placed.forEach { p ->
                p.placeRelative(x, (height - p.height) / 2) // centrées en hauteur
                x += p.width + gap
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
