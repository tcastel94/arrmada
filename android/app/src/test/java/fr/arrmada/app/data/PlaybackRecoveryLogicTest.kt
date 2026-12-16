package fr.arrmada.app.data

import fr.arrmada.app.data.PlaybackRecoveryLogic.Action
import fr.arrmada.app.data.PlaybackRecoveryLogic.Attempt
import fr.arrmada.app.data.PlaybackRecoveryLogic.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Erreur du lecteur : reprise sur place, saut du passage abîmé, ou secours de format. */
class PlaybackRecoveryLogicTest {

    private val now = 10_000_000L
    private val minute12 = 12 * 60_000L // position dans l'épisode

    private fun decide(
        kind: Kind,
        started: Boolean = true,
        software: Boolean = false,
        attempts: List<Attempt> = emptyList(),
        position: Long = minute12,
    ) = PlaybackRecoveryLogic.decide(kind, started, software, attempts, now, position)

    /** [count] reprises tentées à l'instant, à la position [position]. */
    private fun tries(count: Int, position: Long = minute12) = List(count) { Attempt(now - 1_000L * (count - it), position) }

    @Test
    fun `decodeur audio d'Android en echec, FFmpeg reprend le son`() {
        assertEquals(Action.SOFTWARE_AUDIO, decide(Kind.AUDIO_DECODER, software = true))
        // Y compris au lancement (MP3 d'un vieil AVI qui ne démarre pas)
        assertEquals(Action.SOFTWARE_AUDIO, decide(Kind.AUDIO_DECODER, started = false, software = true))
    }

    @Test
    fun `FFmpeg deja essaye, le son est relance sur place au lieu de finir en erreur`() {
        assertEquals(Action.RETRY, decide(Kind.AUDIO_DECODER))
        assertEquals(Action.SKIP_AHEAD, decide(Kind.AUDIO_DECODER, attempts = tries(1)))
    }

    @Test
    fun `panne en plein episode, on relance au meme endroit`() {
        for (kind in Kind.entries) assertEquals(kind.name, Action.RETRY, decide(kind))
    }

    @Test
    fun `fichier qui ne demarre pas, pas de relance mais les secours de format`() {
        for (kind in listOf(Kind.VIDEO_DECODER, Kind.CONTAINER, Kind.NETWORK, Kind.OTHER, Kind.AUDIO_DECODER)) {
            assertEquals(kind.name, Action.ESCALATE, decide(kind, started = false))
        }
    }

    @Test
    fun `sortie son refusee au lancement, l'ampli a quelques secondes pour s'allumer`() {
        assertEquals(Action.RETRY, decide(Kind.AUDIO_OUTPUT, started = false))
        assertEquals(Action.RETRY, decide(Kind.AUDIO_OUTPUT, started = false, attempts = tries(1, 0)))
        // Toujours refusée : c'est le format que l'ampli n'accepte pas → conversion
        assertEquals(Action.ESCALATE, decide(Kind.AUDIO_OUTPUT, started = false, attempts = tries(2, 0)))
    }

    @Test
    fun `sortie son ou reseau, trois tentatives au meme endroit puis on arrete`() {
        for (kind in listOf(Kind.AUDIO_OUTPUT, Kind.NETWORK)) {
            assertEquals(Action.RETRY, decide(kind, attempts = tries(1)))
            assertEquals(Action.RETRY, decide(kind, attempts = tries(2)))
            assertEquals(Action.ESCALATE, decide(kind, attempts = tries(3)))
        }
    }

    @Test
    fun `memoire pleine, on relance sans jamais sauter un passage du film`() {
        assertEquals(Action.RETRY, decide(Kind.MEMORY, attempts = tries(1)))
        assertEquals(Action.RETRY, decide(Kind.MEMORY, attempts = tries(2)))
        assertEquals(Action.ESCALATE, decide(Kind.MEMORY, attempts = tries(3)))
    }

    @Test
    fun `passage abime, une relance puis deux sauts puis on arrete`() {
        for (kind in listOf(Kind.VIDEO_DECODER, Kind.AUDIO_DECODER, Kind.CONTAINER, Kind.OTHER)) {
            assertEquals(Action.SKIP_AHEAD, decide(kind, attempts = tries(1)))
            assertEquals(Action.SKIP_AHEAD, decide(kind, attempts = tries(2)))
            assertEquals(Action.ESCALATE, decide(kind, attempts = tries(3)))
        }
    }

    @Test
    fun `une panne ailleurs dans l'episode ne compte pas comme au meme endroit`() {
        // Reprise à la minute 2, nouvelle panne à la minute 12 : simple relance
        assertEquals(Action.RETRY, decide(Kind.VIDEO_DECODER, attempts = tries(2, position = 2 * 60_000L)))
        // À 15 s près : c'est le même passage
        assertEquals(Action.SKIP_AHEAD, decide(Kind.VIDEO_DECODER, attempts = tries(1, position = minute12 - 15_000)))
        assertEquals(Action.RETRY, decide(Kind.VIDEO_DECODER, attempts = tries(1, position = minute12 - 15_001)))
    }

    @Test
    fun `trop de pannes en cinq minutes, on n'insiste plus`() {
        // 6 reprises récentes, chacune à un endroit différent de l'épisode
        val spread = List(6) { Attempt(now - 10_000L * (it + 1), it * 60_000L) }
        assertEquals(Action.ESCALATE, decide(Kind.NETWORK, attempts = spread))
        assertEquals(Action.RETRY, decide(Kind.NETWORK, attempts = spread.drop(1)))
    }

    @Test
    fun `les reprises de plus de cinq minutes sont oubliees`() {
        val old = List(6) { Attempt(now - PlaybackRecoveryLogic.WINDOW_MS - 1 - it, minute12) }
        assertEquals(Action.RETRY, decide(Kind.VIDEO_DECODER, attempts = old))
        assertEquals(0, PlaybackRecoveryLogic.sameSpot(old, now, minute12))
        // Horloge de l'appareil reculée entre-temps : une reprise « du futur » ne compte pas
        assertEquals(0, PlaybackRecoveryLogic.recent(listOf(Attempt(now + 60_000, minute12)), now).size)
    }

    @Test
    fun `delai de relance, court pour un decodeur, patient pour la sortie son et le reseau`() {
        assertEquals(300L, PlaybackRecoveryLogic.delayMs(Kind.VIDEO_DECODER, 0))
        assertEquals(300L, PlaybackRecoveryLogic.delayMs(Kind.AUDIO_DECODER, 2))
        assertEquals(listOf(1_500L, 3_000L, 5_000L), (0..2).map { PlaybackRecoveryLogic.delayMs(Kind.AUDIO_OUTPUT, it) })
        assertEquals(listOf(2_000L, 4_000L, 6_000L), (0..2).map { PlaybackRecoveryLogic.delayMs(Kind.NETWORK, it) })
        // Jamais hors de la liste
        assertEquals(5_000L, PlaybackRecoveryLogic.delayMs(Kind.AUDIO_OUTPUT, 9))
        assertEquals(1_500L, PlaybackRecoveryLogic.delayMs(Kind.AUDIO_OUTPUT, -1))
    }

    @Test
    fun `saut du passage abime, 5 s puis 15 s, jamais au-dela de la fin`() {
        assertEquals(5_000L, PlaybackRecoveryLogic.skipMs(1))
        assertEquals(15_000L, PlaybackRecoveryLogic.skipMs(2))
        assertEquals(65_000L, PlaybackRecoveryLogic.skipTarget(60_000, 5_000, durationMs = 1_400_000))
        // Durée inconnue (fichier de l'écran Vidéos) : on saute quand même
        assertEquals(65_000L, PlaybackRecoveryLogic.skipTarget(60_000, 5_000, durationMs = 0))
        // Le saut tomberait après la fin : plus rien à lire
        assertNull(PlaybackRecoveryLogic.skipTarget(1_397_000, 5_000, durationMs = 1_400_000))
    }

    @Test
    fun `message de reprise, selon ce qui a lache`() {
        assertEquals("Sortie son perdue : reprise…", PlaybackRecoveryLogic.message(Kind.AUDIO_OUTPUT, Action.RETRY))
        assertEquals("Serveur injoignable un instant : reprise…", PlaybackRecoveryLogic.message(Kind.NETWORK, Action.RETRY))
        assertEquals("Mémoire de l’appareil pleine : reprise…", PlaybackRecoveryLogic.message(Kind.MEMORY, Action.RETRY))
        assertEquals("Accroc de lecture : reprise au même endroit", PlaybackRecoveryLogic.message(Kind.VIDEO_DECODER, Action.RETRY))
        assertEquals("Passage illisible : saut de 15 s", PlaybackRecoveryLogic.message(Kind.CONTAINER, Action.SKIP_AHEAD, 15_000))
        // Dits ailleurs : pistes vérifiées (FFmpeg), secours de format
        assertNull(PlaybackRecoveryLogic.message(Kind.AUDIO_DECODER, Action.SOFTWARE_AUDIO))
        assertNull(PlaybackRecoveryLogic.message(Kind.OTHER, Action.ESCALATE))
    }
}
