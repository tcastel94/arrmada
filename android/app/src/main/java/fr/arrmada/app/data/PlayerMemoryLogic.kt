package fr.arrmada.app.data

/**
 * Combien de film le lecteur garde d'avance en mémoire.
 *
 * Android donne à chaque appli une mémoire plafonnée (192 Mo sur la Shield).
 * Le réglage d'origine de Media3 ignore ce plafond : il vise 50 s d'avance ou
 * environ 137 Mio, ce qui vient en premier. Avec un flux à 20 Mb/s et le reste
 * de l'appli en mémoire, le plafond est atteint avant la cible : le
 * chargement plante (OutOfMemoryError), la lecture va au bout de son avance,
 * s'arrête, reprend, et recommence environ une minute plus tard.
 *
 * Comme la limite mémoire d'un conteneur : on fixe la part du lecteur d'après
 * ce dont l'appli dispose vraiment, au lieu d'attendre qu'elle déborde.
 *
 * Logique pure (sans Android) : testée sur la JVM.
 */
object PlayerMemoryLogic {

    /**
     * Cible habituelle de Media3 pour une vidéo et son audio (2 000 + 200 blocs
     * de 64 Kio). Jamais plus : au-delà, l'avance n'apporte rien.
     */
    const val MAX_BUFFER_BYTES = 2_200 * 64 * 1024

    /**
     * Part de la mémoire laissée au lecteur : un tiers. Le reste de l'appli en
     * occupait environ 80 Mo lors de la panne (estimation), et un morceau de flux HLS
     * commencé (environ 8 Mo) est toujours chargé en entier, même plafond atteint.
     */
    private const val HEAP_SHARE = 3

    /** Avance maximale, en octets, pour une appli limitée à [heapBytes]. */
    fun bufferBytes(heapBytes: Long): Int = (heapBytes / HEAP_SHARE).coerceAtMost(MAX_BUFFER_BYTES.toLong()).toInt()
}
