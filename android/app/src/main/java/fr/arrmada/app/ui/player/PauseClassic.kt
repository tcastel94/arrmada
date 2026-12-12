package fr.arrmada.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassIconButton
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.GlassTab
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.PauseScrim
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.components.gutter

/**
 * Menu pause du thème Classique (et de tout écran tactile) « façon Apple
 * TV » : l'image figée reste visible, assombrie vers le bas. De haut en
 * bas, tout en bas de l'écran :
 *  - le titre (logo) et l'épisode, avec à droite la barre d'icônes
 *    (Reprendre, Audio, Sous-titres, Qualité ; nom affiché au focus) ;
 *  - la barre de lecture fine et blanche, repères de chapitres, temps
 *    écoulé, temps restant et heure de fin ;
 *  - les onglets (texte, pastille blanche au focus) ;
 *  - la rangée de l'onglet, ou le panneau Sous-titres / Qualité.
 *
 * Au doigt, la barre gagne −10 s, +30 s et Quitter, et toucher la barre
 * de lecture y saute. L'état et la télécommande sont dans PauseMenu.
 */
@Composable
internal fun PauseClassic(view: PauseView) {
    val screen = LocalScreen.current
    val touch = screen.isTouch
    val phone = screen.isPhone

    Box(
        Modifier
            .fillMaxSize()
            .background(PauseScrim) // haut à peine voilé, bas très sombre sous les rangées
    ) {
        // ── En haut à droite (TV) : rappel discret de la touche Retour ──
        if (!touch) {
            Text(
                // « Retour pour quitter la lecture », ou « … fermer le panneau » panneau ouvert
                "Retour pour " + backAction(view).replaceFirstChar { it.lowercase() },
                style = MaterialTheme.typography.labelMedium,
                color = Dim,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = gutter, top = 28.dp),
            )
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = if (phone) 12.dp else 26.dp)) {
            // ── Titre + barre d'icônes (nom de l'icône affiché sous elle au focus) ──
            val iconSize = if (phone) 40.dp else 46.dp
            val buttons: @Composable () -> Unit = {
                Row(
                    Modifier
                        .pauseButtons(view)
                        .then(if (touch) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (touch) GlassIconButton(GlassIcons.Back10, "−10 s", { view.onSkip(-10) }, size = iconSize)
                    GlassIconButton(
                        GlassIcons.Play,
                        "Reprendre",
                        view.onResume,
                        Modifier.focusRequester(view.resumeFocus).downToContent(view),
                        size = iconSize,
                    )
                    if (touch) GlassIconButton(GlassIcons.Forward30, "+30 s", { view.onSkip(30) }, size = iconSize)
                    view.settings.forEach { setting ->
                        GlassIconButton(
                            when (setting.kind) {
                                SettingKind.AUDIO -> GlassIcons.Audio
                                SettingKind.SUBTITLES -> GlassIcons.Subtitles
                                SettingKind.QUALITY -> GlassIcons.Quality
                            },
                            setting.label,
                            setting.onClick,
                            Modifier.focusRequester(setting.focus).downToContent(view),
                            size = iconSize,
                            selected = setting.open,
                        )
                    }
                    if (touch) GlassIconButton(GlassIcons.Close, "Quitter", view.onQuit, size = iconSize)
                }
            }
            if (phone) {
                // Téléphone : peu de largeur, les boutons passent sous le titre
                Column(Modifier.padding(horizontal = gutter)) {
                    TitleBlock(view, compact = true)
                    Spacer(Modifier.height(8.dp))
                    buttons()
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = gutter), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) { TitleBlock(view, compact = false) }
                    Spacer(Modifier.width(24.dp))
                    buttons()
                }
            }

            // ── Barre de lecture : fine, blanche, repères de chapitres ──
            Column(Modifier.padding(horizontal = gutter).padding(top = if (phone) 10.dp else 18.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (touch) 28.dp else 14.dp)
                        .then(
                            if (touch) {
                                // Au doigt : toucher la barre y saute
                                Modifier.pointerInput(view.duration) {
                                    detectTapGestures { offset ->
                                        if (view.duration > 0) view.onSeekFraction(offset.x / size.width)
                                    }
                                }
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Scrubber(view.progress, view.marks, Modifier.fillMaxWidth().height(if (touch) 6.dp else 5.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatClock(view.position / 1000), style = MaterialTheme.typography.labelLarge, color = Color.White)
                    Spacer(Modifier.weight(1f))
                    Text("Fin à ${view.endsAt}", style = MaterialTheme.typography.labelLarge, color = Dim)
                    Spacer(Modifier.width(14.dp))
                    Text("−" + formatClock(view.remaining), style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }

            // ── Onglets ──
            Row(
                Modifier
                    .padding(horizontal = gutter)
                    .padding(top = if (phone) 8.dp else 14.dp)
                    .pauseTabsRow(view)
                    .then(if (touch) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                view.tabs.forEach { option ->
                    // Onglet texte : il s'active dès qu'il reçoit le focus (pas besoin de valider)
                    GlassTab(
                        option.label,
                        selected = option == view.tab && !view.panelOpen,
                        onClick = { view.onTab(option) },
                        modifier = Modifier.pauseTab(view, option),
                        onFocus = { view.onTab(option) },
                    )
                }
            }

            // ── Contenu de l'onglet, ou panneau ouvert ──
            Box(Modifier.fillMaxWidth().height(if (phone) 112.dp else 158.dp).padding(top = if (phone) 6.dp else 12.dp)) {
                view.content()
            }
        }
    }
}

/** Logo du titre (sinon son nom), puis l'épisode « S02E03 · Static ». */
@Composable
private fun TitleBlock(view: PauseView, compact: Boolean) {
    Column(Modifier.widthIn(max = 560.dp)) {
        val logo = view.absolute(view.meta?.logo)
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = view.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.heightIn(max = if (compact) 40.dp else 64.dp).widthIn(max = if (compact) 200.dp else 300.dp),
            )
        } else {
            Text(
                view.title,
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        view.meta?.subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = Dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Barre de lecture tvOS : piste blanche translucide, partie lue blanche,
 * petits creux aux débuts de chapitres ([marks] : 0..1).
 */
@Composable
private fun Scrubber(progress: Float, marks: List<Float>, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(Color(0x40FFFFFF), cornerRadius = radius)
        if (progress > 0f) drawRoundRect(Color.White, size = Size(size.width * progress, size.height), cornerRadius = radius)
        // Creux de 2 px : on « voit » les chapitres sans surcharger la barre
        val gap = 2.dp.toPx()
        marks.forEach { mark ->
            drawRect(Color(0xCC05080F), topLeft = Offset(size.width * mark - gap / 2, 0f), size = Size(gap, size.height))
        }
    }
}
