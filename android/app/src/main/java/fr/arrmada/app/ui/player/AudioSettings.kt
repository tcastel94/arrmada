package fr.arrmada.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.arrmada.app.data.AmpDevice
import fr.arrmada.app.data.AmpLogic
import fr.arrmada.app.data.SoundAdvisor
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassButton
import fr.arrmada.app.ui.components.GlassChip
import fr.arrmada.app.ui.components.GlassSection
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.SubMenuScrim
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.layoutTheme
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ce que l'écran Réglages audio sait de la pièce et du son en cours.
 * [room] : « Salle de cinéma · enceintes 7.2.2 », ou « Pas d'ampli dans cette pièce ».
 * [place] (« Salle de cinéma ») et [speakers] (« 7.2.2 ») : les deux moitiés de
 * [room], pour la tuile de la pièce de la Mosaïque ; null sans ampli.
 */
data class AudioContext(
    val room: String,
    val hasAmp: Boolean,
    val advice: SoundAdvisor.Advice,
    val auto: Boolean,
    val place: String? = null,
    val speakers: String? = null,
)

/**
 * Réglages audio (bouton « Audio » du menu pause) : le son conseillé pour ce
 * film dans cette pièce (et le décodage auto), la piste audio, puis l'ampli :
 * programme, volume, voix, mode nuit, basses. Sans ampli : le conseil (son de
 * la TV) et la piste.
 *
 * Ces blocs sont écrits une fois (fonctions ci-dessous, sur [AudioParts]) ;
 * chaque thème les range à sa façon (AudioThemed.kt), comme la fiche film et
 * le menu pause :
 *  - Cinéma : sections à intitulé en petites capitales, sans cartes ;
 *  - Rail : colonne de gauche (titre, pièce, son conseillé), pistes et ampli à droite ;
 *  - Mosaïque : tuiles « Son conseillé » et « pièce », puis pistes et ampli ;
 *  - Classique (et téléphone) : sections en cartes de verre, comme avant.
 * Tous les réglages d'ampli restent, dans le même ordre, dans tous les thèmes.
 *
 * [title] : le titre en cours, rappelé en haut (null : rien à rappeler).
 */
@Composable
fun AudioSettings(
    audio: AudioContext,
    tracks: Tracks,
    amp: AmpDevice?,
    onSelectTrack: (TrackChoice?) -> Unit,
    onAmp: (action: String, value: JsonPrimitive) -> Unit,
    onAuto: (Boolean) -> Unit,
    onApplyAdvice: () -> Unit,
    onClose: () -> Unit,
    // Flux converti par Jellyfin : les pistes du serveur (HlsAudioLogic), à la
    // place de l'unique piste que voit le lecteur ; null : celles du lecteur
    choices: List<TrackChoice>? = null,
    title: String? = null,
) {
    // Point de départ du focus : « Décodage auto · Activé » quand il y a un
    // son conseillé à régler sur l'ampli, sinon le bouton « Menu pause »
    val focus = remember { FocusRequester() }
    val parts = AudioParts(
        audio = audio,
        tracks = tracks,
        amp = amp,
        choices = choices,
        title = title?.ifBlank { null },
        touch = LocalScreen.current.isTouch,
        focus = focus,
        onSelectTrack = onSelectTrack,
        onAmp = onAmp,
        onAuto = onAuto,
        onApplyAdvice = onApplyAdvice,
        onClose = onClose,
    )
    when (layoutTheme()) {
        UiTheme.CINEMA -> AudioCinema(parts)
        UiTheme.RAIL -> AudioRail(parts)
        UiTheme.MOSAIC -> AudioMosaic(parts)
        UiTheme.CLASSIC -> AudioClassic(parts)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * Tout ce que les dispositions de Réglages audio affichent, et les actions
 * de la télécommande. [focus] est posé une seule fois, par [AdviceDecoding]
 * ou [BackToMenu] selon [adviceFirst].
 */
internal class AudioParts(
    val audio: AudioContext,
    val tracks: Tracks,
    val amp: AmpDevice?,
    val choices: List<TrackChoice>?,
    val title: String?,
    val touch: Boolean,
    val focus: FocusRequester,
    val onSelectTrack: (TrackChoice?) -> Unit,
    val onAmp: (action: String, value: JsonPrimitive) -> Unit,
    val onAuto: (Boolean) -> Unit,
    val onApplyAdvice: () -> Unit,
    val onClose: () -> Unit,
) {
    val advice: SoundAdvisor.Advice = audio.advice

    /** Un programme conseillé à régler sur l'ampli : le focus part du décodage auto. */
    val adviceFirst: Boolean = audio.hasAmp && advice.program != null

    /** Ampli en ligne : ses réglages ; ampli prévu mais muet : un avertissement ; pas d'ampli : rien. */
    val showAmp: Boolean = (amp != null && amp.online) || audio.hasAmp

    /** « Ampli · Yamaha RX-A6A · … » quand il répond, sinon « Ampli ». */
    val ampTitle: String = if (amp != null && amp.online) "Ampli · ${AmpLogic.summary(amp)}" else "Ampli"
}

/** Bouton « ‹ Menu pause » (Retour fait la même chose). Sans son conseillé à régler, le focus part d'ici. */
@Composable
internal fun BackToMenu(p: AudioParts) {
    GlassButton(
        "Menu pause",
        p.onClose,
        glyph = "‹",
        modifier = if (p.adviceFirst) Modifier else Modifier.focusRequester(p.focus),
    )
}

/** Le son conseillé : sa phrase ([headline] : style du thème) et son explication. */
@Composable
internal fun AdviceText(p: AudioParts, headline: TextStyle, detailMaxWidth: Dp = 760.dp) {
    Text(p.advice.headline, style = headline, color = Color.White)
    if (p.advice.detail.isNotBlank()) {
        Text(p.advice.detail, style = MaterialTheme.typography.bodyMedium, color = Dim, modifier = Modifier.widthIn(max = detailMaxWidth))
    }
}

/**
 * Décodage auto (Activé / Désactivé) et l'état du programme conseillé :
 * « ✓ Appliqué », « S'applique tout seul… », ou le bouton « Appliquer ».
 * [stacked] : l'un sous l'autre (colonne étroite du Rail), sinon côte à côte.
 * Rien sans programme conseillé à régler sur l'ampli.
 */
@Composable
internal fun AdviceDecoding(p: AudioParts, stacked: Boolean = false) {
    val program = p.advice.program
    if (!p.adviceFirst || program == null) return
    val content: @Composable () -> Unit = {
        AmpGroup("Décodage auto") {
            AmpChip("Activé", selected = p.audio.auto, modifier = Modifier.focusRequester(p.focus)) { p.onAuto(true) }
            AmpChip("Désactivé", selected = !p.audio.auto) { p.onAuto(false) }
        }
        val below = Modifier.padding(bottom = if (stacked) 0.dp else 10.dp)
        when {
            p.amp?.soundProgram == program -> Text(
                "✓ Appliqué : ${AmpLogic.programName(program)}",
                style = MaterialTheme.typography.labelLarge,
                color = ArrColors.Seen,
                modifier = below,
            )
            p.audio.auto -> Text(
                "S’applique tout seul au lancement et à chaque changement de piste",
                style = MaterialTheme.typography.labelMedium,
                color = Dim,
                modifier = below,
            )
            else -> AmpChip("Appliquer : ${AmpLogic.programName(program)}", selected = false, onClick = p.onApplyAdvice)
        }
    }
    if (stacked) {
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    } else {
        Row(
            Modifier.padding(top = 4.dp).touchRowScroll(p.touch),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.Bottom,
        ) { content() }
    }
}

/** Pistes audio du film (mêmes cartes que le panneau Sous-titres), et la note du flux converti. */
@Composable
internal fun AudioTracks(p: AudioParts) {
    // 6 dp : la carte grossie au focus n'est pas rognée par le bord de la rangée
    TracksPanel(p.choices ?: trackChoices(p.tracks, C.TRACK_TYPE_AUDIO), allowOff = false, sidePadding = 6.dp, onSelect = p.onSelectTrack)
    if (p.choices != null) {
        Text(
            "Flux converti par Jellyfin : changer de piste relance la conversion, la lecture reprend au même endroit",
            style = MaterialTheme.typography.labelMedium,
            color = Dim,
            modifier = Modifier.padding(top = 6.dp, start = 6.dp),
        )
    }
}

/**
 * Réglages de l'ampli, dans l'ordre d'aujourd'hui : programme sonore et
 * volume ; voix plus claires et mode nuit ; Extra Bass et caisson. Ampli
 * prévu dans la pièce mais qui ne répond pas : un avertissement.
 */
@Composable
internal fun AmpControls(p: AudioParts) {
    val amp = p.amp
    if (amp == null || !amp.online) {
        if (p.audio.hasAmp) {
            Text("L’ampli ne répond pas : vérifie qu’il est allumé et sur le réseau.", style = MaterialTheme.typography.bodyMedium, color = ArrColors.Warning)
        }
        return
    }
    val onAmp = p.onAmp
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AmpRow(p) {
            AmpGroup("Programme sonore") {
                AmpLogic.PROGRAMS.forEach { (id, label) ->
                    AmpChip(label, selected = amp.soundProgram == id) { onAmp("sound_program", JsonPrimitive(id)) }
                }
            }
            AmpGroup("Volume") {
                AmpChip("Vol −", selected = false) { onAmp("volume_step", JsonPrimitive(-AmpLogic.VOLUME_STEP)) }
                AmpChip("Vol +", selected = false) { onAmp("volume_step", JsonPrimitive(AmpLogic.VOLUME_STEP)) }
                AmpChip(if (amp.mute) "Remettre le son" else "Muet", selected = amp.mute) { onAmp("mute", JsonPrimitive(!amp.mute)) }
            }
        }
        AmpRow(p) {
            amp.dialogLevel?.let { level ->
                AmpGroup("Voix plus claires") {
                    AmpLogic.DIALOG_LEVELS.forEach { (value, label) ->
                        AmpChip(label, selected = level == value) { onAmp("dialog_level", JsonPrimitive(value)) }
                    }
                }
            }
            amp.adaptiveDrc?.let { night ->
                AmpGroup("Mode nuit") {
                    AmpChip("Activé", selected = night) { onAmp("adaptive_drc", JsonPrimitive(true)) }
                    AmpChip("Désactivé", selected = !night) { onAmp("adaptive_drc", JsonPrimitive(false)) }
                }
            }
        }
        if (amp.extraBass != null || amp.subwooferVolume != null) {
            AmpRow(p) {
                amp.extraBass?.let { bass ->
                    AmpGroup("Extra Bass") {
                        AmpChip("Activé", selected = bass) { onAmp("extra_bass", JsonPrimitive(true)) }
                        AmpChip("Désactivé", selected = !bass) { onAmp("extra_bass", JsonPrimitive(false)) }
                    }
                }
                amp.subwooferVolume?.let { level ->
                    AmpGroup("Caisson de basses · ${AmpLogic.subwooferLabel(level)}") {
                        AmpChip("Basses −", selected = false) { onAmp("subwoofer_volume", JsonPrimitive(level - 1)) }
                        AmpChip("Basses +", selected = false) { onAmp("subwoofer_volume", JsonPrimitive(level + 1)) }
                        AmpChip("Neutre", selected = level == 0) { onAmp("subwoofer_volume", JsonPrimitive(0)) }
                    }
                }
            }
        }
    }
}

/**
 * Disposition Classique (et téléphone), inchangée : voile sur l'image figée,
 * en-tête « Audio » et la pièce, puis les sections en cartes de verre.
 */
@Composable
private fun AudioClassic(p: AudioParts) {
    Column(
        Modifier
            .fillMaxSize()
            .background(SubMenuScrim)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = gutter, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ── En-tête : titre, pièce, retour au menu ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Audio", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text(p.audio.room, style = MaterialTheme.typography.bodyLarge, color = Dim)
            }
            BackToMenu(p)
        }

        // ── Son conseillé ──
        GlassSection("Son conseillé") {
            AdviceText(p, MaterialTheme.typography.titleLarge)
            AdviceDecoding(p)
        }

        // ── Piste audio du film ──
        GlassSection("Piste audio") { AudioTracks(p) }

        // ── Ampli ──
        if (p.showAmp) GlassSection(p.ampTitle) { AmpControls(p) }

        if (!p.touch) Text("Retour : revenir au menu pause", style = MaterialTheme.typography.labelMedium, color = Dim)
    }
}

/**
 * Rangée de groupes de réglages d'ampli. Sur la télé, un groupe qui ne tient
 * plus dans la largeur passe à la ligne (colonne étroite du Rail) au lieu
 * d'écraser sa dernière pastille ; au téléphone, la rangée défile au doigt.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmpRow(p: AudioParts, content: @Composable () -> Unit) {
    FlowRow(
        Modifier.touchRowScroll(p.touch),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

/** Téléphone : une rangée de pastilles défile au doigt plutôt que de déborder (une position par rangée). */
@Composable
private fun Modifier.touchRowScroll(touch: Boolean): Modifier =
    if (touch) horizontalScroll(rememberScrollState()) else this

/** Groupe de pastilles avec son nom au-dessus (« Mode nuit » : Activé / Désactivé). */
@Composable
internal fun AmpGroup(label: String, chips: @Composable () -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Dim, maxLines = 1)
        // Petit retrait : la pastille grossie au focus n'est pas rognée
        Row(Modifier.padding(top = 6.dp, start = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

/** Pastille de réglage de l'ampli : celle du style commun (blanche au focus, ✓ si actuelle). */
@Composable
internal fun AmpChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    GlassChip(label, selected, modifier, onClick)
