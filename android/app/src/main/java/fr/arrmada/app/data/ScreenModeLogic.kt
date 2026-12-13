package fr.arrmada.app.data

/**
 * Mode « écran d'appoint » (tablette sous la TV) : règles sans Android,
 * testées seules (ScreenModeLogicTest). L'activité est screen/ScreenActivity.
 *
 * Le mode écran remplace Fully Kiosk Browser : la tablette affiche la page
 * `/ecran` du serveur en plein écran, toujours allumée, et c'est l'appli qui
 * règle le rétroéclairage (sans licence payante).
 */
object ScreenModeLogic {

    /**
     * Adresse de la page de l'écran. Le serveur expose l'API ET la web app
     * sur le même port (passerelle du conteneur, docker/gateway.js : 8420 et
     * 3420 mènent au même endroit) : l'adresse saisie à la mise en route suffit.
     */
    fun pageUrl(serverUrl: String?): String? {
        val base = serverUrl?.trim()?.trimEnd('/')?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        return base?.let { "$it/ecran" }
    }

    /**
     * Rétroéclairage demandé par la page (échelle de Fully Kiosk, 0 à 255) →
     * luminosité de la fenêtre Android (0 à 1). Jamais 0 : certaines
     * tablettes éteignent alors complètement l'écran, et un toucher ne le
     * rallumerait plus.
     */
    fun windowBrightness(value: Int): Float = (value.coerceIn(0, 255) / 255f).coerceAtLeast(MIN_BRIGHTNESS)

    const val MIN_BRIGHTNESS = 0.01f

    /** Après un échec de chargement (serveur redémarré, Wi-Fi coupé), nouvel essai dans… */
    const val RETRY_MS = 15_000L

    /**
     * Sortie cachée du mode écran : 5 touchers dans le coin en haut à gauche
     * en moins de 3 s. Un enfant qui tapote l'écran ne tombe pas dessus ; un
     * adulte qui connaît le geste, si.
     */
    class CornerTaps(private val needed: Int = 5, private val withinMs: Long = 3_000) {
        private val times = ArrayDeque<Long>()

        /** Note un toucher à [nowMs] ; vrai quand le geste est complet (et repart de zéro). */
        fun tap(nowMs: Long): Boolean {
            times.addLast(nowMs)
            while (times.isNotEmpty() && nowMs - times.first() > withinMs) times.removeFirst()
            if (times.size >= needed) {
                times.clear()
                return true
            }
            return false
        }
    }
}
