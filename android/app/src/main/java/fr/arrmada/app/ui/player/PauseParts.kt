package fr.arrmada.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.layoutTheme
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.HomeTilesLogic
import fr.arrmada.app.data.TonightLogic
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.ui.components.formatClock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/*
 * Briques du menu pause communes aux thèmes (comme MovieParts.kt pour la
 * fiche film) : ce qu'on écrit à côté de chaque réglage, le surtitre et le
 * fil du titre en cours, le chapitre en cours. Chaque thème (PauseCinema,
 * PauseRail, PauseMosaic, PauseClassic) ne fait que placer ces briques.
 */

// ── Valeur affichée à côté de chaque réglage ──
// Paire (valeur, détail) : « Français » / « VFF · Dolby Digital Plus · 5.1 ».
// La valeur se lit de loin ; le détail est en plus petit, quand le thème a la place.

/** Audio : la piste cochée ; rien de coché (lecture qui démarre) : la piste par défaut du fichier. */
internal fun audioValue(choices: List<TrackChoice>): Pair<String, String> {
    val selected = choices.firstOrNull { it.selected } ?: return "Par défaut" to ""
    return selected.label to selected.detail
}

/** Sous-titres : la piste affichée, sinon « Aucun » et ce qui est disponible (« 2 pistes »). */
internal fun subtitlesValue(choices: List<TrackChoice>): Pair<String, String> {
    choices.firstOrNull { it.selected }?.let { return it.label to it.detail }
    val available = when (choices.size) {
        0 -> "Aucune piste"
        1 -> "1 piste"
        else -> "${choices.size} pistes"
    }
    return "Aucun" to available
}

/** Qualité : celle qui est lue (« Original »), et son détail (définition, débit). */
internal fun qualityValue(choice: QualityChoice): Pair<String, String> {
    val option = choice.options.firstOrNull { it.quality == choice.current } ?: choice.options.first()
    return option.title to option.detail
}

// ── Titre en cours ──

/** Surtitre « Film · Science-fiction · 2021 » / « Série · Amazon · 2015 » ; null hors médiathèque. */
internal fun pauseKicker(meta: PlaybackMeta?): String? {
    val kind = meta?.kind ?: return null
    // Une série se situe par sa chaîne, un film par son genre
    val second = if (kind == "Série") meta.network ?: meta.genre else meta.genre
    return listOfNotNull(kind, second, meta.year?.toString()).joinToString(" · ")
}

/** Fil du thème Rail : « Films › Science-fiction », « Séries › Amazon » ; null hors médiathèque. */
internal fun pauseCrumbs(meta: PlaybackMeta?): String? {
    val kind = meta?.kind ?: return null
    val section = if (kind == "Série") "Séries" else "Films"
    val second = if (kind == "Série") meta.network ?: meta.genre else meta.genre
    return listOfNotNull(section, second).joinToString(" › ")
}

/**
 * Chapitre en cours à [seconds] : son rang dans la liste triée par début
 * (l'ordre des vignettes) ; avant le premier chapitre, le premier ; -1 s'il
 * n'y a pas de chapitres.
 */
internal fun chapterAt(chapters: List<Chapter>, seconds: Double): Int {
    if (chapters.isEmpty()) return -1
    return chapters.sortedBy { it.start }.indexOfLast { it.start <= seconds }.coerceAtLeast(0)
}

// ── Ce que chaque thème place à l'écran ──

/**
 * Onglets du menu pause : le CONTENU du titre (le contenu suit l'onglet qui
 * a le focus). Les RÉGLAGES (audio, sous-titres, qualité) sont à part, dans
 * la rangée de Reprendre.
 */
internal enum class PauseTab(val label: String) {
    CHAPTERS("Chapitres"), INFO("Infos"), CAST("Distribution")
}

internal enum class SettingKind { AUDIO, SUBTITLES, QUALITY }

/**
 * Un réglage de la rangée de Reprendre : son nom (« Audio »), sa valeur
 * (« Français ») et son détail (« VFF · Dolby Digital Plus · 5.1 »). [open] :
 * son panneau est ouvert ; [focus] : point d'accroche du focus (Retour d'un
 * panneau y revient).
 */
internal data class PauseSetting(
    val kind: SettingKind,
    val label: String,
    val value: String,
    val detail: String,
    val open: Boolean,
    val focus: FocusRequester,
    val onClick: () -> Unit,
)

/**
 * Tout ce qu'une mise en page du menu pause affiche, déjà préparé (comme
 * MovieView pour la fiche film). L'état et les règles de télécommande
 * restent dans PauseMenu : un thème ne fait que placer ces éléments, avec
 * les modificateurs [pauseButtons], [downToContent], [pauseTabsRow] et
 * [pauseTab], qui portent les règles de focus communes.
 *
 * [position] et [duration] en millisecondes ; [now] : l'heure (figée dans
 * les tests) pour « fini vers 21:59 ».
 */
internal class PauseView(
    val info: PlayInfo,
    val meta: PlaybackMeta?,
    val position: Long,
    val duration: Long,
    val absolute: (String?) -> String?,
    val now: LocalDateTime,
    val settings: List<PauseSetting>,
    val onResume: () -> Unit,
    val onSeek: (seconds: Double) -> Unit,
    val resumeFocus: FocusRequester,
    val tabs: List<PauseTab>,
    val tab: PauseTab,
    val panelOpen: Boolean,
    val tabFocus: Map<PauseTab, FocusRequester>,
    val onTab: (PauseTab) -> Unit,
    /** Rangée de réglages : Haut depuis les onglets y revient (sur le réglage quitté). */
    val buttons: FocusRequester,
    /** Premier arrêt quand le focus entre dans la rangée sans souvenir : Reprendre, ou Audio au retour des Réglages audio. */
    val buttonsEntry: FocusRequester,
    /** Bas depuis un réglage : l'onglet affiché, ou le panneau ouvert (passer par un onglet le refermerait). */
    val below: FocusRequester,
    val onSkip: (Int) -> Unit, // tactile : −10 s / +30 s
    val onQuit: () -> Unit, // tactile : « Quitter »
    /** Rangée de l'onglet (chapitres, infos, distribution) ou panneau ouvert, règles de focus comprises. */
    val content: @Composable () -> Unit,
) {
    /** Nom du titre : celui de la fiche, sinon celui du fichier (vidéo hors médiathèque). */
    val title: String = meta?.title ?: info.title.orEmpty()

    /** Temps restant, en secondes. */
    val remaining: Long = ((duration - position) / 1000).coerceAtLeast(0)

    /** Part lue, de 0 à 1. */
    val progress: Float = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    /**
     * Heure de fin, « 21:59 » : arrondie à la minute la plus proche, comme le
     * « fini vers » de [remainingLine] (même calcul, sinon 22:39 et 22:40 à l'écran).
     */
    val endsAt: String = TonightLogic.clock(now.plusSeconds(remaining))

    /** Heure qu'il est, « 20:47 ». */
    val clock: String = now.format(CLOCK)

    /** « Reste 1 h 12 · fini vers 21:59 » ; null si la durée est inconnue. */
    val remainingLine: String? = HomeTilesLogic.remaining((position / 1000).toInt(), (duration / 1000).toInt(), now)

    /** Débuts de chapitres sur la barre (0 à 1), sans ceux collés aux bords. */
    val marks: List<Float> = (duration / 1000.0).let { total ->
        if (total <= 0) emptyList() else info.chapters.map { (it.start / total).toFloat() }.filter { it > 0.005f && it < 0.995f }
    }

    /** Où l'on en est : « Chapitre 3 · Le puits », sinon « À 42:10 ». */
    val chapterLine: String = chapterAt(info.chapters, position / 1000.0).let { i ->
        val chapter = info.chapters.sortedBy { it.start }.getOrNull(i)
        if (chapter == null) "À ${formatClock(position / 1000)}" else listOf("Chapitre ${i + 1}", chapter.name).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Saut à une fraction (0 à 1) de la durée : barre de lecture touchée au doigt. */
    fun onSeekFraction(fraction: Float) = onSeek(fraction * duration / 1000.0)

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

/**
 * Rangée de réglages (Reprendre, Audio, Sous-titres, Qualité) : en y
 * entrant, le focus retrouve le réglage quitté (sinon [PauseView.buttonsEntry]).
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.pauseButtons(view: PauseView): Modifier =
    focusRequester(view.buttons).focusRestorer { view.buttonsEntry }.focusGroup()

/**
 * À poser sur chaque bouton de la rangée de réglages : Bas mène aux onglets
 * (ou dans le panneau ouvert), même quand ils ne sont pas juste en dessous
 * (Classique : boutons à droite, onglets à gauche).
 */
internal fun Modifier.downToContent(view: PauseView): Modifier = focusProperties { down = view.below }

/** Rangée des onglets : en y entrant, le focus va sur l'onglet affiché (et non le plus proche à l'écran). */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.pauseTabsRow(view: PauseView): Modifier =
    focusRestorer { view.tabFocus.getValue(view.tab) }.focusGroup()

/** À poser sur chaque onglet : son point d'accroche, et Haut qui remonte aux réglages. */
internal fun Modifier.pauseTab(view: PauseView, tab: PauseTab): Modifier =
    focusRequester(view.tabFocus.getValue(tab)).focusProperties { up = view.buttons }

/** Pictogramme d'un réglage (pastilles Cinéma, tuiles Rail). */
internal fun settingIcon(kind: SettingKind): ImageVector = when (kind) {
    SettingKind.AUDIO -> GlassIcons.Audio
    SettingKind.SUBTITLES -> GlassIcons.Subtitles
    SettingKind.QUALITY -> GlassIcons.Quality
}

/** Style des surtitres (« FILM · SCIENCE-FICTION · 2021 ») : petites capitales espacées, gris clair. */
@Composable
internal fun kickerStyle() = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.8.sp)

/**
 * Ce que fait la touche Retour, pour son rappel à l'écran : un panneau ouvert
 * (Sous-titres, Qualité) se referme, sinon on quitte la lecture.
 */
internal fun backAction(view: PauseView): String =
    if (view.panelOpen) "Fermer le panneau" else "Quitter la lecture"

/**
 * Haut de l'écran des thèmes refaits : [status] à gauche (« En pause »),
 * à droite le rappel de Retour (« Quitter la lecture », ou « Fermer le
 * panneau » panneau ouvert) et l'heure.
 */
@Composable
internal fun PauseTopBar(view: PauseView, modifier: Modifier = Modifier, status: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        status()
        Box(Modifier.weight(1f))
        KeyHint("Retour", backAction(view))
        Text(view.clock, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(start = 20.dp))
    }
}

/**
 * Ligne au-dessus de la barre de lecture (Cinéma et Rail) : temps écoulé à
 * gauche, « Fin à 22:40 » et temps restant à droite.
 */
@Composable
internal fun PauseTimes(view: PauseView, modifier: Modifier = Modifier) {
    val strong = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(formatClock(view.position / 1000), style = strong, color = Color.White)
        Spacer(Modifier.weight(1f))
        Text("Fin à ${view.endsAt}", style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary)
        Spacer(Modifier.width(14.dp))
        Text("−" + formatClock(view.remaining), style = strong, color = Color.White)
    }
}

/**
 * Barre de lecture des thèmes refaits : piste blanche translucide, partie
 * lue en bleu (c'est « en cours »), creux aux débuts de chapitres, et un
 * point blanc là où l'on en est. Hauteur conseillée : 12 dp (le point
 * déborde de la barre de 5 dp).
 */
@Composable
internal fun PauseScrubber(view: PauseView, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val bar = 5.dp.toPx()
        val top = (size.height - bar) / 2
        val radius = CornerRadius(bar / 2, bar / 2)
        drawRoundRect(Color(0x40FFFFFF), topLeft = Offset(0f, top), size = Size(size.width, bar), cornerRadius = radius)
        val played = size.width * view.progress
        if (played > 0f) {
            drawRoundRect(ArrColors.Progress, topLeft = Offset(0f, top), size = Size(played, bar), cornerRadius = radius)
        }
        // Creux de 2 dp : on « voit » les chapitres sans surcharger la barre
        val gap = 2.dp.toPx()
        view.marks.forEach { mark ->
            drawRect(Color(0xE6050810), topLeft = Offset(size.width * mark - gap / 2, top), size = Size(gap, bar))
        }
        drawCircle(Color.White, radius = 6.dp.toPx(), center = Offset(played.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), size.height / 2))
    }
}

/**
 * Onglets Chapitres / Infos / Distribution des thèmes refaits. Mêmes règles
 * que Classique (l'onglet s'ouvre dès qu'il a le focus ; en entrant dans la
 * rangée, le focus va sur l'onglet affiché). Habillage :
 *  - Cinéma : texte, trait bleu sous l'onglet ouvert (comme le menu de l'accueil) ;
 *  - Rail : pastilles, l'ouverte teintée de bleu ;
 *  - Mosaïque : pastilles dans un bandeau, l'ouverte teintée de bleu.
 * Blanc au focus partout. Panneau Sous-titres ou Qualité ouvert : aucun
 * onglet n'est marqué (la rangée affichée n'est plus la leur).
 */
@Composable
internal fun PauseTabs(view: PauseView, modifier: Modifier = Modifier) {
    val theme = layoutTheme()
    val band = theme == UiTheme.MOSAIC
    Row(
        modifier
            .then(if (band) Modifier.background(Color(0x14FFFFFF), PillShape).padding(3.dp) else Modifier)
            .pauseTabsRow(view),
        horizontalArrangement = Arrangement.spacedBy(if (theme == UiTheme.CINEMA) 8.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        view.tabs.forEach { option ->
            val open = option == view.tab && !view.panelOpen
            Surface(
                onClick = { view.onTab(option) },
                modifier = Modifier
                    .pauseTab(view, option)
                    .height(36.dp)
                    .onFocusChanged { if (it.isFocused) view.onTab(option) }
                    .tapToClick({ view.onTab(option) }),
                shape = ClickableSurfaceDefaults.shape(PillShape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (open && theme != UiTheme.CINEMA) Color(0x334A9EFF) else Color.Transparent,
                    contentColor = if (open) Color.White else Dim,
                    focusedContainerColor = Color.White,
                    focusedContentColor = Ink,
                ),
            ) {
                // Trait bleu sous l'onglet dont la rangée est affichée (Cinéma) : dessiné
                // derrière le texte plutôt que posé en boîte « pleine largeur », qui
                // élargirait l'onglet à tout l'écran et pousserait les autres dehors
                val underline = open && theme == UiTheme.CINEMA
                Box(
                    Modifier
                        .fillMaxHeight()
                        .drawBehind {
                            if (underline) {
                                val h = 3.dp.toPx()
                                val inset = 14.dp.toPx()
                                drawRoundRect(
                                    color = ArrColors.Accent,
                                    topLeft = Offset(inset, size.height - h - 2.dp.toPx()),
                                    size = Size(size.width - 2 * inset, h),
                                    cornerRadius = CornerRadius(2.dp.toPx()),
                                )
                            }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(option.label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }
}

/** Rappel de la touche OK sous les onglets, selon ce qu'elle fait dans la rangée affichée ; null : rien à rappeler. */
internal fun okHint(view: PauseView): String? = when {
    view.panelOpen -> "Choisir"
    view.tab == PauseTab.CHAPTERS -> "Aller au chapitre"
    else -> null
}

/** Pictogramme teinté de la couleur du texte autour (blanc au repos, encre au focus). */
@Composable
internal fun SettingGlyph(icon: ImageVector, size: androidx.compose.ui.unit.Dp = 18.dp) {
    androidx.compose.foundation.Image(
        imageVector = icon,
        contentDescription = null,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(androidx.tv.material3.LocalContentColor.current),
        modifier = Modifier.size(size),
    )
}
