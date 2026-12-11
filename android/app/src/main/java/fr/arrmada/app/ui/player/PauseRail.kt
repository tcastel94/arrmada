package fr.arrmada.app.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.PauseScrim
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.Pressed
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts

/** Fond des tuiles du Rail : le bleu nuit des panneaux, un peu transparent pour laisser deviner l'image. */
private val RailTile = Color(0xE6121826)

/** Liseré des tuiles et de la pastille « En pause », comme les cartes de l'accueil Rail. */
private val RailEdge = Color(0x14FFFFFF)

private val RailTileShape = RoundedCornerShape(10.dp)

/**
 * Menu pause du thème Rail (planche « B · Menu pause ») : rangé comme une
 * fiche de l'accueil Rail. L'affiche à gauche (si le titre en a une), à
 * côté le fil « Films › Science-fiction », le titre, puis « année · durée ·
 * Reste … · fini vers … » ; les réglages en tuiles (pictogramme et nom en
 * haut, valeur dessous, Reprendre blanche au focus) ; la barre de lecture ;
 * les onglets en pastilles et leur rangée de vignettes légendées dessous.
 */
@Composable
internal fun PauseRail(view: PauseView) {
    Box(Modifier.fillMaxSize().background(PauseScrim)) {
        PauseTopBar(view) {
            // Pastille « ⏸ En pause » : l'état du lecteur, comme un badge
            Row(
                Modifier
                    .background(Color(0xCC0B0F17), PillShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("❚❚", style = MaterialTheme.typography.labelMedium, color = Color.White)
                Text("En pause", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
            }
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 18.dp)) {
            Column(Modifier.padding(horizontal = gutter)) {
                // ── L'affiche, et à côté : fil, titre, ligne d'infos, tuiles de réglages ──
                Row(verticalAlignment = Alignment.Bottom) {
                    val poster = view.absolute(view.meta?.poster)
                    if (poster != null) {
                        AsyncImage(
                            model = poster,
                            contentDescription = view.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 100.dp, height = 150.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ArrColors.CardDeep),
                        )
                        Spacer(Modifier.width(20.dp))
                    }
                    Column {
                        pauseCrumbs(view.meta)?.let {
                            Text(it, style = MaterialTheme.typography.titleSmall, color = ArrColors.TextSecondary, maxLines = 1)
                        }
                        // Un titre long passe dans un corps plus petit, sur deux lignes au plus
                        val long = view.title.length > 30
                        Text(
                            view.title,
                            style = LocalThemeFonts.current.display.copy(
                                fontSize = if (long) 22.sp else 28.sp,
                                lineHeight = if (long) 27.sp else 34.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp).widthIn(max = 620.dp),
                        )
                        view.meta?.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        railInfoLine(view)?.let {
                            Text(it, style = MaterialTheme.typography.bodyLarge, color = Color(0xFFE6EAF0), modifier = Modifier.padding(top = 4.dp))
                        }

                        // ── Tuiles : Reprendre, puis chaque réglage avec sa valeur ──
                        Row(
                            Modifier.padding(top = 14.dp).pauseButtons(view),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RailTile(
                                icon = GlassIcons.Play,
                                label = null,
                                value = "Reprendre",
                                open = false,
                                onClick = view.onResume,
                                modifier = Modifier.focusRequester(view.resumeFocus).downToContent(view),
                            )
                            view.settings.forEach { setting ->
                                RailTile(
                                    icon = settingIcon(setting.kind),
                                    label = setting.label,
                                    value = setting.value,
                                    open = setting.open,
                                    onClick = setting.onClick,
                                    modifier = Modifier.focusRequester(setting.focus).downToContent(view),
                                )
                            }
                        }
                    }
                }

                // ── Barre de lecture ──
                PauseTimes(view, Modifier.padding(top = 18.dp))
                PauseScrubber(view, Modifier.padding(top = 4.dp))

                // ── Onglets en pastilles, et ce que fait OK dans la rangée ──
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PauseTabs(view)
                    Spacer(Modifier.weight(1f))
                    okHint(view)?.let { KeyHint("OK", it) }
                }
            }

            // ── Rangée de l'onglet (vignettes légendées dessous), ou panneau ouvert ──
            Box(Modifier.fillMaxWidth().height(158.dp).padding(top = 10.dp)) {
                view.content()
            }
        }
    }
}

/**
 * « 2021 · 2 h 35 · Reste 1 h 52 · fini vers 22:40 » : année, durée du
 * film, temps restant. null si rien n'est connu (vidéo sans durée ni fiche).
 */
internal fun railInfoLine(view: PauseView): String? {
    val parts = listOfNotNull(
        view.meta?.year?.toString(),
        (view.duration / 1000).toInt().takeIf { it > 0 }?.let { TonightLogic.duration(it) },
        view.remainingLine,
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/**
 * Tuile de réglage du Rail, 56 dp de haut : pictogramme et nom en haut,
 * valeur en gras dessous (Reprendre : pictogramme seul, puis le mot).
 * Bleu nuit au repos avec un liseré, teintée de bleu quand son panneau
 * est ouvert, blanche au focus.
 */
@Composable
private fun RailTile(
    icon: ImageVector,
    label: String?,
    value: String,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(56.dp).widthIn(min = 96.dp, max = 190.dp).tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(RailTileShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, RailEdge), shape = RailTileShape),
            focusedBorder = Border.None,
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (open) Color(0xF01C2B45) else RailTile, // panneau ouvert : teinté de bleu, comme l'onglet ouvert
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
            pressedContainerColor = Pressed,
            pressedContentColor = Ink,
        ),
    ) {
        // Nom en haut, valeur en bas de la tuile
        Column(Modifier.fillMaxHeight().padding(horizontal = 12.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingGlyph(icon, 15.dp)
                if (label != null) {
                    // Le nom reste discret : c'est la valeur qu'on lit
                    Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f), maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
