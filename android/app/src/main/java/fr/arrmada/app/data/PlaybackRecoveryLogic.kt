package fr.arrmada.app.data

import kotlin.math.abs

/**
 * Que faire quand le lecteur tombe en erreur : reprendre sur place, sauter un
 * passage abîmé, ou passer la main aux secours « de format » (conversion par
 * Jellyfin) et, en dernier, au message d'erreur.
 *
 * Pourquoi : Kodi (ffmpeg) avale sans rien dire une trame abîmée, une sortie
 * HDMI qui se resynchronise ou une coupure réseau d'une seconde. Le lecteur
 * d'Android, lui, s'arrête net à la première de ces pannes. Avant cette
 * règle, un arrêt en plein épisode finissait presque toujours sur l'écran
 * « Lecture interrompue » (ou sur une conversion inutile), alors que relancer
 * la lecture au même endroit suffit le plus souvent.
 *
 * Comme un service relancé par son superviseur : on redémarre sur place, un
 * nombre limité de fois ; si la panne revient au même endroit, on saute le
 * passage ; au-delà, on arrête d'insister et on le dit.
 *
 * Logique pure (sans Android) : testée sur la JVM. Le lecteur classe l'erreur
 * ([Kind], PlaybackErrors.kt) et exécute la décision (StreamSwitcher).
 */
object PlaybackRecoveryLogic {

    /** Ce qui a lâché. */
    enum class Kind {
        AUDIO_DECODER, // décodeur du son : trame abîmée, décodeur d'Android qui plante
        VIDEO_DECODER, // décodeur de l'image
        AUDIO_OUTPUT, // sortie son : HDMI qui se resynchronise, ampli qui change de mode
        CONTAINER, // morceau du fichier illisible
        NETWORK, // serveur ou réseau : coupure, réponse en erreur
        MEMORY, // mémoire de l'appli pleine pendant le chargement (le serveur, lui, répond)
        OTHER,
    }

    /** Ce que le lecteur doit faire. */
    enum class Action {
        SOFTWARE_AUDIO, // son décodé par l'appli (FFmpeg), au même endroit
        RETRY, // relancer au même endroit, après un court délai
        SKIP_AHEAD, // même panne au même endroit : sauter le passage abîmé
        ESCALATE, // plus rien à tenter sur place : conversion par Jellyfin, sinon message
    }

    /** Une reprise déjà tentée : à quelle heure (horloge), et où dans le titre. */
    data class Attempt(val atMs: Long, val positionMs: Long)

    /** Reprises comptées sur cette durée : une lecture qui a tenu 5 min repart de zéro. */
    const val WINDOW_MS = 5 * 60_000L

    /** Au-delà, sur [WINDOW_MS], on n'insiste plus : le fichier ou l'installation a un vrai souci. */
    const val MAX_ATTEMPTS = 6

    /** Deux pannes à moins de 15 s d'écart dans le titre : « au même endroit ». */
    const val SAME_SPOT_MS = 15_000L

    /** Sortie son ou réseau : tentatives au même endroit avant d'abandonner (environ 10 s en tout). */
    const val PATIENT_RETRIES = 3

    /** Sortie son refusée avant même la première image : tentatives avant la conversion. */
    const val START_OUTPUT_RETRIES = 2

    /** Reprises récentes (sur [WINDOW_MS]) : les seules qui comptent. */
    fun recent(attempts: List<Attempt>, nowMs: Long): List<Attempt> = attempts.filter { nowMs - it.atMs in 0..WINDOW_MS }

    /** Parmi les reprises récentes, celles tentées au même endroit du titre que [positionMs]. */
    fun sameSpot(attempts: List<Attempt>, nowMs: Long, positionMs: Long): Int =
        recent(attempts, nowMs).count { abs(it.positionMs - positionMs) <= SAME_SPOT_MS }

    /**
     * Décision pour une erreur de sorte [kind] à [positionMs].
     *
     * [started] : le titre a déjà affiché une image (au moins une fois). Sinon
     * c'est le fichier lui-même que l'appareil ne sait pas lire : inutile de
     * relancer, les secours de format prennent la suite tout de suite. Seule
     * exception, la sortie son : au lancement, l'ampli peut encore être en
     * train de s'allumer (préréglage), on lui laisse quelques secondes.
     *
     * [softwareAudioAvailable] : FFmpeg est là et n'a pas encore été essayé
     * sur ce titre.
     */
    fun decide(
        kind: Kind,
        started: Boolean,
        softwareAudioAvailable: Boolean,
        attempts: List<Attempt>,
        nowMs: Long,
        positionMs: Long,
    ): Action {
        // Décodeur audio d'Android en échec : FFmpeg, plus tolérant, reprend au même endroit
        if (kind == Kind.AUDIO_DECODER && softwareAudioAvailable) return Action.SOFTWARE_AUDIO
        val tried = recent(attempts, nowMs)
        if (!started) {
            return if (kind == Kind.AUDIO_OUTPUT && tried.size < START_OUTPUT_RETRIES) Action.RETRY else Action.ESCALATE
        }
        if (tried.size >= MAX_ATTEMPTS) return Action.ESCALATE
        val here = sameSpot(attempts, nowMs, positionMs)
        return when (kind) {
            // Rien d'abîmé dans le fichier : c'est une question de temps
            // (HDMI, réseau) ou de place (la relance vide l'avance chargée) : jamais de saut
            Kind.AUDIO_OUTPUT, Kind.NETWORK, Kind.MEMORY -> if (here < PATIENT_RETRIES) Action.RETRY else Action.ESCALATE
            // Donnée abîmée : une relance, puis on saute le passage (deux sauts au plus)
            else -> when (here) {
                0 -> Action.RETRY
                1, 2 -> Action.SKIP_AHEAD
                else -> Action.ESCALATE
            }
        }
    }

    /**
     * Délai avant de relancer. Décodeur : presque rien, il suffit de le
     * recréer. Sortie son et réseau : le temps que l'HDMI ou le serveur
     * reviennent, de plus en plus long ([sameSpot] : tentatives déjà faites ici).
     */
    fun delayMs(kind: Kind, sameSpot: Int): Long = when (kind) {
        Kind.AUDIO_OUTPUT -> listOf(1_500L, 3_000L, 5_000L)[sameSpot.coerceIn(0, 2)]
        Kind.NETWORK -> listOf(2_000L, 4_000L, 6_000L)[sameSpot.coerceIn(0, 2)]
        else -> 300L
    }

    /** Longueur du saut : 5 s d'abord, 15 s si la panne est encore là juste après. */
    fun skipMs(sameSpot: Int): Long = if (sameSpot <= 1) 5_000L else 15_000L

    /**
     * Où reprendre après un saut de [skipMs] depuis [positionMs]. null : le
     * saut dépasserait la fin du titre ([durationMs], 0 si inconnue), il n'y a
     * plus rien à lire après le passage abîmé.
     */
    fun skipTarget(positionMs: Long, skipMs: Long, durationMs: Long): Long? {
        val target = positionMs.coerceAtLeast(0) + skipMs
        return if (durationMs > 0 && target >= durationMs - 1_000) null else target
    }

    /** Petit message affiché pendant la reprise (court : Android TV coupe après deux lignes). */
    fun message(kind: Kind, action: Action, skipMs: Long = 0): String? = when (action) {
        Action.SOFTWARE_AUDIO, Action.ESCALATE -> null // dit ailleurs (pistes vérifiées, secours de format)
        Action.SKIP_AHEAD -> "Passage illisible : saut de ${skipMs / 1000} s"
        Action.RETRY -> when (kind) {
            Kind.AUDIO_OUTPUT -> "Sortie son perdue : reprise…"
            Kind.NETWORK -> "Serveur injoignable un instant : reprise…"
            Kind.MEMORY -> "Mémoire de l’appareil pleine : reprise…"
            else -> "Accroc de lecture : reprise au même endroit"
        }
    }
}
