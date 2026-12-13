package fr.arrmada.app.ui.player

import android.os.SystemClock
import fr.arrmada.app.data.PlayerGateLogic
import kotlinx.coroutines.delay

/**
 * Sas des lecteurs vidéo : un seul à la fois (règle et raisons dans
 * PlayerGateLogic).
 *
 * Chaque écran qui crée un lecteur Media3 le déclare ([opened]) et signale
 * sa libération ([closed]) ; l'écran de lecture attend que la voie soit
 * libre ([awaitFree]) avant de créer le sien. Comme un fichier verrou entre
 * deux instances d'un même service : la nouvelle ne démarre que lorsque
 * l'ancienne a tout rendu.
 *
 * Un seul sas pour toute l'appli (ArrMadaApplication.playerGate) : il
 * survit aux écrans, c'est ce qui lui permet de voir l'ancien lecteur depuis
 * l'écran du nouveau. [clock] : horloge qui ne recule jamais (temps écoulé
 * depuis le démarrage de l'appareil), remplaçable dans un test.
 */
class PlayerGate(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private var open = 0
    private var lastClosedAt = 0L

    /** Un lecteur vient d'être créé. */
    @Synchronized
    fun opened() {
        open++
    }

    /** Un lecteur vient d'être libéré (release) : le délai de grâce commence. */
    @Synchronized
    fun closed() {
        open = (open - 1).coerceAtLeast(0)
        lastClosedAt = clock()
    }

    @Synchronized
    private fun waitMs(): Long = PlayerGateLogic.waitMs(open, lastClosedAt, clock())

    /** Un lecteur compté ouvert n'a jamais été libéré (écran abandonné en route) : on repart de zéro. */
    @Synchronized
    private fun forget() {
        open = 0
    }

    /**
     * Attend que plus aucun lecteur ne soit ouvert, puis le délai de grâce.
     * Jamais plus de PlayerGateLogic.MAX_WAIT_MS : au-delà, on passe quand
     * même. Rend le temps attendu (ms), pour le journal de lecture.
     */
    suspend fun awaitFree(): Long {
        val start = clock()
        while (true) {
            val wait = waitMs()
            if (wait <= 0L) break
            if (PlayerGateLogic.giveUp(clock() - start)) {
                forget()
                break
            }
            delay(wait)
        }
        return clock() - start
    }
}
