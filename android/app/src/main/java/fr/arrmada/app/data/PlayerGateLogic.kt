package fr.arrmada.app.data

/**
 * Un seul lecteur vidéo à la fois : quand peut-on créer le suivant ?
 *
 * À l'enchaînement d'un épisode, l'écran du nouvel épisode apparaît avant
 * que celui de l'ancien ait disparu (fondu entre écrans). Sans règle, le
 * nouveau lecteur pouvait demander le décodeur vidéo et la sortie son de
 * l'appareil alors que l'ancien les tenait encore : selon qui arrivait le
 * premier, plus d'image, plus de son, ou un format « refusé ». Kodi n'avait
 * pas ce souci : il garde le même lecteur pour toute la liste de lecture.
 *
 * Comme un service qui attend que l'ancienne instance ait rendu le port
 * (fichier verrou) avant de démarrer, avec un délai de grâce : le lecteur
 * suivant n'est créé qu'une fois le précédent libéré, puis [SETTLE_MS] plus
 * tard, le temps qu'Android rende vraiment décodeur et sortie son.
 *
 * Logique pure (sans Android) : testée sur la JVM. L'attente elle-même est
 * dans PlayerGate (ui/player).
 */
object PlayerGateLogic {

    /** Délai de grâce après la libération d'un lecteur. */
    const val SETTLE_MS = 400L

    /** Un lecteur est encore ouvert : on regarde à nouveau dans… */
    const val POLL_MS = 50L

    /**
     * Attente maximale. Au-delà on passe quand même : mieux vaut tenter la
     * lecture que rester bloqué sur « Préparation de la lecture… ».
     */
    const val MAX_WAIT_MS = 3_000L

    /**
     * Combien attendre encore avant de créer un lecteur (0 : la voie est
     * libre). [openPlayers] : lecteurs créés et pas encore libérés ;
     * [lastClosedAtMs] : heure de la dernière libération (0 : aucune depuis
     * le lancement de l'appli) ; [nowMs] : même horloge.
     */
    fun waitMs(openPlayers: Int, lastClosedAtMs: Long, nowMs: Long): Long = when {
        openPlayers > 0 -> POLL_MS
        lastClosedAtMs <= 0L -> 0L
        // Horloge incohérente (libération « dans le futur ») : jamais plus que le délai de grâce
        else -> (lastClosedAtMs + SETTLE_MS - nowMs).coerceIn(0L, SETTLE_MS)
    }

    /** L'attente a assez duré ([waitedMs]) : on n'attend plus, quoi qu'il reste d'ouvert. */
    fun giveUp(waitedMs: Long): Boolean = waitedMs >= MAX_WAIT_MS
}
