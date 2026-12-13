package fr.arrmada.app.data

import kotlinx.serialization.Serializable

/**
 * Rapport de lecture envoyé au serveur (POST /api/tv/player-log) : ce que le
 * lecteur a fait, ligne par ligne, pour comprendre après coup une panne de
 * son ou d'image sans brancher de câble sur la TV.
 *
 * [event] : « error » (erreur du lecteur, avec ce qui a été tenté), « recovered »
 * (la lecture est repartie), « gave_up » (écran « Lecture interrompue ») ou
 * « summary » (fin du titre). [play] : identifiant de la lecture, le même
 * pour tous les rapports d'un titre (pour les recoller dans les journaux).
 */
@Serializable
data class PlayerReport(
    val event: String,
    val play: String = "",
    val title: String = "",
    val kind: String = "", // « movie », « episode » ou « file »
    val detail: String = "",
    val position: Int = 0, // secondes
    val incidents: Int = 0, // erreurs et accrocs comptés depuis le début du titre
    val app: String = "", // version de l'appli
    val model: String = "", // appareil (« NVIDIA SHIELD Android TV · Android 11 »)
    val lines: List<String> = emptyList(),
)

/**
 * Lignes du journal de lecture en attente d'envoi : une petite file bornée,
 * comme un tampon de journal qu'on vide vers le serveur à chaque rapport.
 *
 * Bornée ([max] lignes, les plus anciennes tombent : la panne est à la fin)
 * et protégée du bavardage : un même signal répété (images sautées, trous
 * dans le son) n'écrit qu'une ligne toutes les [RARE_EVERY_MS], avec le
 * nombre de répétitions passées sous silence.
 *
 * Sans Android : testée sur la JVM. Les heures viennent de l'appelant
 * (temps écoulé depuis le début de la lecture, position dans le titre).
 */
class JournalBuffer(private val max: Int = MAX_LINES) {
    private val lines = ArrayDeque<String>()
    private var dropped = 0
    private val lastAt = HashMap<String, Long>()
    private val silenced = HashMap<String, Int>()

    /** Ajoute une ligne : « +01:23.4 [12:05] texte » ([positionMs] null : pas de position). */
    @Synchronized
    fun add(elapsedMs: Long, positionMs: Long?, text: String) {
        val position = positionMs?.takeIf { it >= 0 }?.let { " [" + clock(it) + "]" }.orEmpty()
        lines.addLast((stamp(elapsedMs) + position + " " + text.replace('\n', ' ')).take(MAX_LINE_LENGTH))
        while (lines.size > max) {
            lines.removeFirst()
            dropped++
        }
    }

    /**
     * Signal qui peut se répéter des centaines de fois ([key] : sa famille) :
     * une ligne au plus toutes les [RARE_EVERY_MS], les autres sont comptées.
     */
    @Synchronized
    fun addRare(key: String, elapsedMs: Long, positionMs: Long?, text: String) {
        val last = lastAt[key]
        if (last != null && elapsedMs - last in 0 until RARE_EVERY_MS) {
            silenced[key] = (silenced[key] ?: 0) + 1
            return
        }
        val skipped = silenced.remove(key) ?: 0
        lastAt[key] = elapsedMs
        add(elapsedMs, positionMs, if (skipped > 0) "$text (+$skipped autres entre-temps)" else text)
    }

    /** Lignes en attente (rien de vidé). */
    @Synchronized
    fun size(): Int = lines.size

    /** Rend les lignes en attente et vide la file ; dit combien de lignes anciennes sont tombées. */
    @Synchronized
    fun drain(): List<String> {
        val out = ArrayList<String>(lines.size + 1)
        if (dropped > 0) out += "… $dropped lignes plus anciennes non gardées"
        out += lines
        lines.clear()
        dropped = 0
        return out
    }

    companion object {
        const val MAX_LINES = 200
        const val MAX_LINE_LENGTH = 400
        const val RARE_EVERY_MS = 10_000L

        /** Temps écoulé depuis le début de la lecture : « +01:23.4 ». */
        fun stamp(elapsedMs: Long): String {
            val ms = elapsedMs.coerceAtLeast(0)
            return "+%02d:%02d.%d".format(ms / 60_000, ms / 1000 % 60, ms % 1000 / 100)
        }

        /** Position dans le titre : « 12:05 », ou « 1:02:05 » au-delà d'une heure. */
        fun clock(positionMs: Long): String {
            val s = positionMs.coerceAtLeast(0) / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
        }
    }
}
