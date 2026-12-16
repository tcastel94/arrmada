package fr.arrmada.app.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import fr.arrmada.app.data.PlaybackRecoveryLogic

// Erreurs de lecture : de quelle sorte de panne il s'agit (reprise sur
// place, PlaybackRecoveryLogic), lesquelles justifient un secours de format
// (FFmpeg, remux) et comment les dire en clair à l'écran.

/** Erreurs de décodeur audio : on retente avec FFmpeg (décodage par l'appli). */
internal val AUDIO_DECODER_ERRORS = setOf(
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
)

/** Erreurs de la sortie son (ouverture ou écriture) : HDMI, ampli, TV. */
internal val AUDIO_OUTPUT_ERRORS = setOf(
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
)

/**
 * Format de la piste que décodait le moteur en panne (« audio/mp4a-latm »,
 * « video/avc »…), null si l'erreur ne vient pas d'un moteur de rendu
 * (réseau, fichier) ou si le lecteur ne le dit pas.
 */
@OptIn(UnstableApi::class)
internal fun rendererMime(e: PlaybackException): String? =
    (e as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat?.sampleMimeType

/** L'erreur vient-elle du décodeur de la piste audio (et pas de la vidéo ou du réseau) ? */
internal fun audioDecoderFailed(e: PlaybackException): Boolean =
    recoveryKind(e.errorCode, rendererMime(e)) == PlaybackRecoveryLogic.Kind.AUDIO_DECODER

/**
 * L'erreur vient-elle du décodeur de l'image ? Format au-delà de ce que
 * l'appareil sait faire (4K sur un boîtier 1080p, profil non géré), ou
 * décodeur qui plante : seule une conversion par Jellyfin la sauve.
 */
internal fun videoDecoderFailed(e: PlaybackException): Boolean =
    recoveryKind(e.errorCode, rendererMime(e)) == PlaybackRecoveryLogic.Kind.VIDEO_DECODER

/** Mémoire de l'appli pleine, quelque part dans la chaîne des causes de [e] ? */
internal fun outOfMemory(e: Throwable?): Boolean = generateSequence(e) { it.cause }.take(MAX_CAUSES).any { it is OutOfMemoryError }

/** Causes remontées au plus : une chaîne qui se mord la queue ne bloque pas l'appli. */
private const val MAX_CAUSES = 10

/**
 * Sorte de panne, pour la règle des reprises (PlaybackRecoveryLogic), d'après
 * le code d'erreur du lecteur ([code], PlaybackException.ERROR_CODE_…) et le
 * format de la piste du moteur en cause ([rendererMime], null si ce n'est pas
 * un moteur de rendu).
 *
 * Les codes de Media3 sont rangés par milliers : 2xxx lecture du flux
 * (réseau, serveur), 3xxx contenu illisible, 4xxx décodeurs, 5xxx sortie son.
 *
 * [cause] : l'erreur elle-même, ou celle qu'elle emballe. Une mémoire pleine
 * arrive avec le code d'une erreur de lecture du flux (ERROR_CODE_IO_UNSPECIFIED) :
 * seule la cause la distingue d'une coupure réseau.
 */
internal fun recoveryKind(code: Int, rendererMime: String?, cause: Throwable? = null): PlaybackRecoveryLogic.Kind = when {
    outOfMemory(cause) -> PlaybackRecoveryLogic.Kind.MEMORY
    rendererMime?.startsWith("audio/") == true && code in AUDIO_DECODER_ERRORS -> PlaybackRecoveryLogic.Kind.AUDIO_DECODER
    rendererMime?.startsWith("video/") == true &&
        (code in AUDIO_DECODER_ERRORS || code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED) ->
        PlaybackRecoveryLogic.Kind.VIDEO_DECODER
    code in AUDIO_OUTPUT_ERRORS -> PlaybackRecoveryLogic.Kind.AUDIO_OUTPUT
    code in 3000..3999 -> PlaybackRecoveryLogic.Kind.CONTAINER
    code in 2000..2999 -> PlaybackRecoveryLogic.Kind.NETWORK
    else -> PlaybackRecoveryLogic.Kind.OTHER
}

/** Sorte de panne de l'erreur [e] (voir ci-dessus). */
internal fun recoveryKind(e: PlaybackException): PlaybackRecoveryLogic.Kind = recoveryKind(e.errorCode, rendererMime(e), e)

/**
 * Échec d'une action Sous-titres (Bazarr), en clair : serveur trop ancien
 * pour la fonction (403 / 404), Bazarr trop lent, ou serveur vraiment injoignable.
 */
internal fun subtitleError(e: Throwable): String = when {
    e is fr.arrmada.app.data.ApiException && e.code in setOf(403, 404, 405) ->
        "Le serveur ArrMada n’a pas encore cette fonction : mets-le à jour (maj-arrmada.sh)"
    e is java.net.SocketTimeoutException -> "Bazarr met du temps : la recherche continue sur le serveur"
    e is fr.arrmada.app.data.ApiException -> e.message ?: "Le serveur a refusé (${e.code})"
    else -> "Serveur injoignable (${e.message.orEmpty()})"
}

/** Message affiché quand l'image Dolby Vision est convertie en SDR par Jellyfin. */
// Court : Android TV coupe ses messages après deux lignes
internal const val DV_SDR_MESSAGE = "Image convertie en SDR (TV sans Dolby Vision)"

/** Erreurs de lecture directe qui justifient de retenter en remux. */
internal val REMUX_RETRY = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
)

/**
 * Retenter en remux (conversion par Jellyfin) après cet échec de lecture directe ?
 *
 * Un vieil .avi (XviD + MP3) échoue souvent en ERROR_CODE_IO_UNSPECIFIED
 * (« Source error ») : le lecteur d'Android lit mal l'index de l'AVI. Pour
 * un .avi seulement : ailleurs, cette erreur est d'abord un souci de réseau,
 * qu'un remux ne réglerait pas.
 */
internal fun remuxRetry(code: Int, container: String): Boolean =
    code in REMUX_RETRY ||
        (code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED && container.equals("avi", ignoreCase = true))

/**
 * Message lisible, suivi du détail technique (code ExoPlayer, piste en
 * cause, format du fichier, direct ou remux) : utile pour comprendre ce qui
 * coince. Le déroulé complet est dans le journal de lecture, sur le serveur.
 */
internal fun describe(e: PlaybackException, container: String, how: String): String {
    val detail = listOfNotNull(
        e.errorCodeName,
        rendererMime(e)?.let { "piste $it" },
        container.takeIf { it.isNotBlank() }?.let { "fichier .$it" },
        how,
    ).joinToString(" · ")
    // AVI : conteneur mal géré par le lecteur d'Android ; le MKV, lui, passe
    val hint = if (container.equals("avi", ignoreCase = true)) {
        "\n\nAVI mal pris en charge : le convertir en MKV, sans perte (scripts/remux-avi-mkv.sh sur le serveur)."
    } else {
        ""
    }
    return describe(e) + "\n\n" + detail + hint + "\n\nDétail : appli web ArrMada, Journal d’activité › Lectures."
}

/** Message lisible pour les erreurs de lecture les plus courantes. */
internal fun describe(e: PlaybackException): String = describe(e.errorCode, rendererMime(e), e.errorCodeName, e.message, e)

/**
 * Message lisible pour le code d'erreur [code]. [rendererMime] : format de la
 * piste en cause, pour ne pas accuser l'image quand c'est le son qui coince
 * (et l'inverse) ; [codeName] et [message] : ce que dit le lecteur, repris
 * tels quels pour une erreur sans message à nous ; [cause] : comme pour [recoveryKind].
 */
internal fun describe(code: Int, rendererMime: String?, codeName: String, message: String?, cause: Throwable? = null): String {
    if (outOfMemory(cause)) return "Mémoire de l’appareil pleine : ferme l’appli, rouvre-la et relance la lecture."
    val audio = rendererMime?.startsWith("audio/") == true
    return when (code) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Connexion au serveur perdue."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Le serveur a refusé le fichier (Jellyfin joignable ?)."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            if (audio) "Format du son non pris en charge par cet appareil." else "Format vidéo non pris en charge par cet appareil."
        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            if (audio) "Le décodeur du son a lâché, malgré plusieurs reprises." else "Le décodeur de l’image a lâché, malgré plusieurs reprises."
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            "Sortie son impossible : l’ampli ou la TV n’accepte pas ce son, ou la liaison HDMI s’est interrompue."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "Fichier illisible ou format de conteneur non pris en charge."
        else -> "$codeName : ${message.orEmpty()}"
    }
}
