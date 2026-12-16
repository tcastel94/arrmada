package fr.arrmada.app.ui.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import fr.arrmada.app.ArrMadaApplication
import fr.arrmada.app.BuildConfig
import fr.arrmada.app.data.JournalBuffer
import fr.arrmada.app.data.PlayerMemoryLogic
import fr.arrmada.app.data.PlayerReport
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

/**
 * Journal de lecture : la « boîte noire » du lecteur.
 *
 * Jusqu'ici, quand le son ou l'image lâchait sur une TV, il ne restait
 * aucune trace : impossible de savoir quel décodeur était en cause, ce que
 * l'ampli acceptait, ni ce que l'appli avait tenté. Ce journal note, ligne
 * par ligne, ce que le lecteur fait (pistes du fichier, décodeurs ouverts,
 * sortie son, erreurs, reprises) et l'envoie au serveur ArrMada, où il se
 * lit comme un journal de service :
 *
 *     docker logs arrmada 2>&1 | grep player-log
 *
 * Les erreurs et les reprises apparaissent aussi dans l'appli web, Journal
 * d'activité › Lectures.
 *
 * Media3 appelle ces fonctions tout seul (c'est un « écouteur » branché sur
 * le lecteur, comme un programme abonné aux événements d'un service) ;
 * l'appli y ajoute ses propres décisions avec [note] et [incident].
 *
 * Une instance par lecture (créée avec `remember` dans PlayerSurface).
 * L'envoi est une tâche de fond : un serveur injoignable ou trop ancien pour
 * recevoir le journal ne gêne jamais la lecture.
 */
@OptIn(UnstableApi::class)
internal class PlaybackJournal(
    private val app: ArrMadaApplication,
    private val kind: String, // « movie », « episode » ou « file »
) : AnalyticsListener {

    private val startedAt = SystemClock.elapsedRealtime()
    private val buffer = JournalBuffer()
    private val play = UUID.randomUUID().toString().take(8)

    /** Titre lu, pour le rapport (la fiche peut arriver après le début de la lecture). */
    @Volatile
    var title: String = ""

    /**
     * Accrocs depuis le début du titre : erreurs qui ont arrêté le lecteur,
     * fichier sonore lu sans piste son, et ce que l'appli signale par [incident].
     */
    @Volatile
    var incidents: Int = 0
        private set

    // Dernier jeu de pistes image / son noté : le même n'est pas réécrit
    private var lastTracks = ""

    private fun elapsed(): Long = SystemClock.elapsedRealtime() - startedAt

    /** Décision ou constat de l'appli (pas un événement du lecteur). */
    fun note(text: String, positionMs: Long? = null) = buffer.add(elapsed(), positionMs, text)

    /** Comme [note], mais compte comme un accroc : le rapport de fin sera rangé dans le Journal d'activité. */
    fun incident(text: String, positionMs: Long? = null) {
        incidents++
        note(text, positionMs)
    }

    /**
     * Ce que l'appareil annonce au lancement : formats de son que la sortie
     * (HDMI vers l'ampli ou la TV) accepte tels quels, et mode de l'écran.
     * Si ces formats changent d'une lecture à l'autre, c'est la liaison HDMI
     * qui bouge, pas le fichier.
     */
    fun noteDevice(context: Context) {
        val caps = runCatching { AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null) }.getOrNull()
        val passthrough = PASSTHROUGH.filter { caps?.supportsEncoding(it.second) == true }.map { it.first }
        note(
            "sortie son : ${caps?.maxChannelCount ?: "?"} canaux en PCM ; transmis tels quels à l'ampli : " +
                passthrough.ifEmpty { listOf("rien (tout est décodé par l'appareil)") }.joinToString(", "),
        )
        val mode = runCatching {
            (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)?.mode
        }.getOrNull()
        if (mode != null) note("écran : ${mode.physicalWidth}x${mode.physicalHeight} à ${"%.2f".format(mode.refreshRate)} Hz")
        // Mémoire pleine = lecture coupée (PlayerMemoryLogic) : ce que l'appareil accorde, et la part du lecteur
        val heap = Runtime.getRuntime().maxMemory()
        note("mémoire : ${heap / MIB} Mio pour l'appli, avance du lecteur limitée à ${PlayerMemoryLogic.bufferBytes(heap) / MIB} Mio")
    }

    /**
     * Envoie au serveur les lignes en attente. [event] : « error », « recovered »,
     * « gave_up » ou « summary » ; [detail] : une phrase pour le Journal d'activité.
     */
    fun report(event: String, detail: String, positionMs: Long) {
        val payload = PlayerReport(
            event = event,
            play = play,
            title = title,
            kind = kind,
            detail = detail,
            position = (positionMs / 1000).toInt().coerceAtLeast(0),
            incidents = incidents,
            app = BuildConfig.VERSION_NAME,
            model = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
            lines = buffer.drain(),
        )
        // appScope : l'envoi va au bout même si l'écran du lecteur se ferme
        app.appScope.launch { runCatching { app.repository.playerLog(payload) } }
    }

    // ── Événements du lecteur (appelés par Media3) ──

    private fun log(time: AnalyticsListener.EventTime, text: String) =
        buffer.add(time.realtimeMs - startedAt, time.eventPlaybackPositionMs, text)

    private fun rare(key: String, time: AnalyticsListener.EventTime, text: String) =
        buffer.addRare(key, time.realtimeMs - startedAt, time.eventPlaybackPositionMs, text)

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val name = when (state) {
            Player.STATE_IDLE -> "à l'arrêt"
            Player.STATE_BUFFERING -> "chargement"
            Player.STATE_READY -> "prêt"
            Player.STATE_ENDED -> "fin du titre"
            else -> "état $state"
        }
        log(eventTime, "lecteur : $name")
    }

    override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
        // Raison 2 : Android a repris le son à l'appli (autre appli, appel…) ; 3 : sortie son débranchée
        log(eventTime, (if (playWhenReady) "lecture demandée" else "pause") + " (raison $reason)")
    }

    override fun onPlaybackSuppressionReasonChanged(eventTime: AnalyticsListener.EventTime, playbackSuppressionReason: Int) {
        if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            log(eventTime, "lecture retenue par Android (raison $playbackSuppressionReason)")
        }
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        incidents++
        val renderer = (error as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
        val where = renderer?.let { " | moteur ${it.rendererName} | format ${Format.toLogString(it.rendererFormat)}" }.orEmpty()
        log(eventTime, "ERREUR ${error.errorCodeName} (${error.errorCode}) : ${chain(error)}$where")
    }

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
        val lines = ArrayList<String>()
        var texts = 0
        for (group in tracks.groups) {
            val type = when (group.type) {
                C.TRACK_TYPE_VIDEO -> "image"
                C.TRACK_TYPE_AUDIO -> "son"
                else -> null
            }
            if (group.type == C.TRACK_TYPE_TEXT) texts += group.length
            if (type == null) continue
            for (i in 0 until group.length) {
                val support = when (group.getTrackSupport(i)) {
                    C.FORMAT_HANDLED -> "décodable"
                    C.FORMAT_EXCEEDS_CAPABILITIES -> "AU-DELÀ de ce que l'appareil annonce"
                    C.FORMAT_UNSUPPORTED_SUBTYPE -> "format NON géré"
                    else -> "non gérée"
                }
                val read = if (group.isTrackSelected(i)) "LUE" else "non lue"
                lines += "piste $type : ${Format.toLogString(group.getTrackFormat(i))} → $read, $support"
            }
        }
        // Le même jeu de pistes image / son (sous-titres changés au menu pause…) n'est pas réécrit
        val signature = lines.joinToString("\n")
        if (signature == lastTracks) return
        lastTracks = signature
        if (lines.isEmpty()) {
            log(eventTime, "pistes : aucune (flux fermé ou pas encore ouvert)")
            return
        }
        lines.forEach { log(eventTime, it) }
        // Un fichier avec du son dont aucune piste n'est lue : silence garanti
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isNotEmpty() && audio.none { it.isSelected }) {
            incidents++
            log(eventTime, "ATTENTION : le fichier a du son mais aucune piste audio n'est lue")
        }
        if (texts > 0) log(eventTime, "sous-titres : $texts piste(s)")
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        if (!wasCanceled) rare("chargement", eventTime, "chargement en échec (le lecteur réessaie) : ${chain(error)}")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) = log(eventTime, "décodeur son ouvert : $decoderName ($initializationDurationMs ms)")

    override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) =
        log(eventTime, "décodeur son fermé : $decoderName")

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) = log(eventTime, "son envoyé au décodeur : ${Format.toLogString(format)}")

    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) =
        log(eventTime, "sortie son ouverte : ${describe(audioTrackConfig)}")

    override fun onAudioTrackReleased(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) =
        log(eventTime, "sortie son fermée : ${describe(audioTrackConfig)}")

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) =
        log(eventTime, "le son sort de l'appareil")

    // Les quatre alertes ci-dessous sont notées mais ne comptent PAS comme des
    // accrocs : un trou de son après un saut dans le film est banal, et une
    // erreur de décodeur qui arrête vraiment la lecture arrive de toute façon
    // juste après par onPlayerError (la compter ici la compterait deux fois).
    // Sans cette retenue, chaque lecture finirait dans le Journal d'activité.

    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) =
        rare("trou-son", eventTime, "trou dans le son : sortie restée $elapsedSinceLastFeedMs ms sans données")

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) =
        rare("sortie-son", eventTime, "erreur de la sortie son : ${chain(audioSinkError)}")

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
        rare("codec-son", eventTime, "erreur du décodeur son : ${chain(audioCodecError)}")

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) = log(eventTime, "décodeur image ouvert : $decoderName ($initializationDurationMs ms)")

    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) =
        log(eventTime, "décodeur image fermé : $decoderName")

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) = log(eventTime, "image envoyée au décodeur : ${Format.toLogString(format)}")

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) =
        rare("codec-image", eventTime, "erreur du décodeur image : ${chain(videoCodecError)}")

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        // Quelques images sautées à un saut ou au démarrage : normal. Au-delà, l'appareil ne suit pas.
        if (droppedFrames >= DROPPED_FRAMES_NOTED) rare("images", eventTime, "images sautées : $droppedFrames en $elapsedMs ms")
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) =
        log(eventTime, "première image affichée")

    private fun describe(config: AudioSink.AudioTrackConfig): String {
        val format = ENCODINGS[config.encoding] ?: "format ${config.encoding}"
        val mode = if (format.startsWith("PCM")) "décodé par l'appareil" else "transmis tel quel à l'ampli"
        return "$format ($mode), ${config.sampleRate} Hz, canaux 0x${Integer.toHexString(config.channelConfig)}, tampon ${config.bufferSize} octets" +
            (if (config.tunneling) ", tunnel" else "") + (if (config.offload) ", offload" else "")
    }

    /** L'erreur et ses causes, sur une ligne : « A: message ← B: message ». */
    private fun chain(e: Throwable): String =
        generateSequence(e) { it.cause }.take(5).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }

    private companion object {
        const val DROPPED_FRAMES_NOTED = 15
        const val MIB = 1024 * 1024

        /** Formats que la sortie HDMI peut transmettre sans les décoder (passthrough). */
        val PASSTHROUGH = listOf(
            "Dolby Digital" to C.ENCODING_AC3,
            "Dolby Digital+" to C.ENCODING_E_AC3,
            "Dolby Atmos (DD+)" to C.ENCODING_E_AC3_JOC,
            "DTS" to C.ENCODING_DTS,
            "DTS-HD" to C.ENCODING_DTS_HD,
            "Dolby TrueHD" to C.ENCODING_DOLBY_TRUEHD,
        )

        /** Format de la sortie son ouverte (constantes d'Android). */
        val ENCODINGS = mapOf(
            C.ENCODING_PCM_16BIT to "PCM 16 bits",
            C.ENCODING_PCM_24BIT to "PCM 24 bits",
            C.ENCODING_PCM_32BIT to "PCM 32 bits",
            C.ENCODING_PCM_FLOAT to "PCM flottant",
            C.ENCODING_AC3 to "Dolby Digital",
            C.ENCODING_E_AC3 to "Dolby Digital+",
            C.ENCODING_E_AC3_JOC to "Dolby Atmos (DD+)",
            C.ENCODING_DTS to "DTS",
            C.ENCODING_DTS_HD to "DTS-HD",
            C.ENCODING_DOLBY_TRUEHD to "Dolby TrueHD",
        )
    }
}
