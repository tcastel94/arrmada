package fr.arrmada.app.data

import java.time.LocalDateTime

/**
 * Rangée « En ce moment » de l'accueil : ce qu'affichent les tuiles
 * « Ce soir » et « Téléchargements », et la ligne « Reste 1 h 12 · fini
 * vers 22:01 » d'un titre commencé.
 *
 * Aucune donnée nouvelle : les tuiles résument ce que l'accueil lit déjà
 * (états de lecture, médiathèque, file de téléchargements), avec les règles
 * des écrans qu'elles ouvrent ([TonightLogic], [BoardLogic]). Une tuile ne
 * peut donc pas annoncer autre chose que son écran.
 */
object HomeTilesLogic {

    /** Affiches montrées dans la tuile « Ce soir ». */
    private const val PICKS = 3

    /**
     * Tuile « Ce soir ». Pas de nombre de titres : sur une médiathèque de
     * milliers de films, presque tout tient avant 23:00, le nombre ne dit rien.
     */
    data class Tonight(
        val slot: String, // « Avant 23:00 » : l'horaire que l'écran ouvrirait d'office
        val picks: List<TonightLogic.Row>, // les trois premiers titres de cet écran
        val line: String, // « Dune · fini vers 22:14 », ou « Rien ne tient avant 23:00 »
    )

    fun tonight(all: List<TonightLogic.Row>, now: LocalDateTime): Tonight {
        val slots = TonightLogic.slots(now)
        val slot = slots[TonightLogic.defaultSlot(slots, now)]
        val picks = TonightLogic.rows(all, slot, now).take(PICKS)
        val first = picks.firstOrNull()
        val line = when {
            first == null && slot.deadline != null -> "Rien ne tient " + slot.label.replaceFirstChar { it.lowercase() }
            first == null -> "Rien à regarder pour l’instant"
            first.remaining > 0 -> "${first.title} · fini vers ${TonightLogic.clock(now.plusSeconds(first.remaining.toLong()))}"
            else -> first.title
        }
        return Tonight(slot.label, picks, line)
    }

    /** Tuile « Téléchargements » : le premier de la file, celui qui arrivera d'abord. */
    data class Downloads(
        val count: Int,
        val headline: String, // « 2 en cours », « Rien en cours »
        val title: String?,
        val progress: Float?, // 0 à 1
        val ready: String?, // « prêt vers 21:02 » ; null : durée restante inconnue
        val first: QueueItem?, // pour ses images
    )

    fun downloads(queue: List<QueueItem>, now: LocalDateTime): Downloads {
        val first = queue.firstOrNull() ?: return Downloads(0, "Rien en cours", null, null, null, null)
        // Durée absente, illisible ou nulle (fini, import en attente) : on n'annonce pas d'heure
        val seconds = Fr.seconds(first.timeLeft)?.takeIf { it > 0 }
        return Downloads(
            count = queue.size,
            headline = "${queue.size} en cours",
            title = first.title.ifBlank { null },
            progress = (first.progress / 100).toFloat().coerceIn(0f, 1f),
            ready = seconds?.let { "prêt vers " + BoardLogic.readyAt(it, now) },
            first = first,
        )
    }

    /**
     * « Reste 1 h 12 · fini vers 22:01 » pour un titre commencé ([position]
     * et [total] en secondes). null : durée inconnue, ou plus rien à voir.
     */
    fun remaining(position: Int, total: Int, now: LocalDateTime): String? {
        val left = total - position
        if (total <= 0 || left <= 0) return null
        return "Reste ${TonightLogic.duration(left)} · fini vers ${TonightLogic.clock(now.plusSeconds(left.toLong()))}"
    }
}
