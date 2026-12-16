package fr.arrmada.app.ui.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.upstream.Loader
import fr.arrmada.app.data.PlaybackRecoveryLogic.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Erreur du lecteur : de quelle sorte de panne il s'agit, et comment elle est dite à l'écran. */
class RecoveryKindTest {

    @Test
    fun decoderErrorsFollowTheFailingTrack() {
        // Même code d'erreur : c'est la piste du moteur en panne qui dit si c'est le son ou l'image
        assertEquals(Kind.AUDIO_DECODER, recoveryKind(PlaybackException.ERROR_CODE_DECODING_FAILED, "audio/mp4a-latm"))
        assertEquals(Kind.VIDEO_DECODER, recoveryKind(PlaybackException.ERROR_CODE_DECODING_FAILED, "video/avc"))
        assertEquals(Kind.AUDIO_DECODER, recoveryKind(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, "audio/mpeg"))
        assertEquals(Kind.VIDEO_DECODER, recoveryKind(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, "video/mp4v-es"))
        assertEquals(Kind.VIDEO_DECODER, recoveryKind(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, "video/av01"))
        // Piste inconnue : ni l'un ni l'autre, simple relance
        assertEquals(Kind.OTHER, recoveryKind(PlaybackException.ERROR_CODE_DECODING_FAILED, null))
    }

    @Test
    fun audioOutputErrorsAreNotDecoderErrors() {
        // Sortie son (HDMI, ampli) : même si le moteur en cause est celui du son
        assertEquals(Kind.AUDIO_OUTPUT, recoveryKind(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED, "audio/eac3"))
        assertEquals(Kind.AUDIO_OUTPUT, recoveryKind(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, "audio/ac3"))
        assertEquals(Kind.AUDIO_OUTPUT, recoveryKind(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, null))
    }

    @Test
    fun sourceErrorsSplitBetweenNetworkAndContent() {
        assertEquals(Kind.NETWORK, recoveryKind(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertEquals(Kind.NETWORK, recoveryKind(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, null))
        assertEquals(Kind.NETWORK, recoveryKind(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null))
        assertEquals(Kind.CONTAINER, recoveryKind(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, null))
        assertEquals(Kind.CONTAINER, recoveryKind(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, null))
    }

    @Test
    fun fullMemoryIsNotANetworkFailure() {
        // Shield, 16/12/2026 : Media3 emballe l'OutOfMemoryError dans une erreur de source
        // (ERROR_CODE_IO_UNSPECIFIED), annoncée à tort « Serveur injoignable »
        val cause = Loader.UnexpectedLoaderException(OutOfMemoryError("Failed to allocate a 65552 byte allocation"))
        assertEquals(Kind.MEMORY, recoveryKind(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, cause))
        // Une vraie coupure garde sa sorte
        assertEquals(Kind.NETWORK, recoveryKind(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, java.io.IOException("reset")))
        val message = describe(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, "ERROR_CODE_IO_UNSPECIFIED", "Source error", cause)
        assertEquals("Mémoire de l’appareil pleine : ferme l’appli, rouvre-la et relance la lecture.", message)
    }

    @Test
    fun anythingElseIsSimplyRetried() {
        // Décodeur repris par Android, délai dépassé, erreur inattendue
        assertEquals(Kind.OTHER, recoveryKind(PlaybackException.ERROR_CODE_TIMEOUT, null))
        assertEquals(Kind.OTHER, recoveryKind(PlaybackException.ERROR_CODE_UNSPECIFIED, null))
        assertEquals(Kind.OTHER, recoveryKind(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, "audio/true-hd"))
    }

    @Test
    fun messageNamesSoundOrPictureNotAlwaysTheVideo() {
        // Avant : « Format vidéo non pris en charge » même quand c'était le son
        val sound = describe(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, "audio/mpeg", "ERROR_CODE_DECODER_INIT_FAILED", null)
        val picture = describe(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, "video/avc", "ERROR_CODE_DECODER_INIT_FAILED", null)
        assertEquals("Format du son non pris en charge par cet appareil.", sound)
        assertEquals("Format vidéo non pris en charge par cet appareil.", picture)
        assertTrue("son" in describe(PlaybackException.ERROR_CODE_DECODING_FAILED, "audio/mp4a-latm", "ERROR_CODE_DECODING_FAILED", "x"))
        assertTrue("image" in describe(PlaybackException.ERROR_CODE_DECODING_FAILED, "video/avc", "ERROR_CODE_DECODING_FAILED", "x"))
    }

    @Test
    fun audioOutputMessageMentionsTheHdmiLink() {
        val text = describe(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED, "audio/eac3", "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED", null)
        assertTrue("HDMI" in text)
    }

    @Test
    fun unknownErrorKeepsThePlayerWording() {
        assertEquals("ERROR_CODE_TIMEOUT : délai dépassé", describe(PlaybackException.ERROR_CODE_TIMEOUT, null, "ERROR_CODE_TIMEOUT", "délai dépassé"))
        assertEquals("ERROR_CODE_TIMEOUT : ", describe(PlaybackException.ERROR_CODE_TIMEOUT, null, "ERROR_CODE_TIMEOUT", null))
    }
}
