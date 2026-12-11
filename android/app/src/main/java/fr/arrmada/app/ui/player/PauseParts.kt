package fr.arrmada.app.ui.player

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.HomeTilesLogic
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

    /** Heure de fin, « 21:59 ». */
    val endsAt: String = now.plusSeconds(remaining).format(CLOCK)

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
