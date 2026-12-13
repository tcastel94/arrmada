package fr.arrmada.app.data

import android.view.KeyEvent

/**
 * Touches de la télécommande pendant la lecture, sans écran : testé en JVM.
 * Le lecteur demande « quelle action pour cette touche ? », puis l'exécute ;
 * la règle tient ici, en un seul endroit.
 *
 * OK fait d'abord ce que l'écran propose (carte « Épisode suivant », carte
 * de qualité, bouton « Passer l'intro »), sinon il met en pause.
 *
 * Menu pause ouvert : il garde ses touches (OK clique sur le bouton qui a le
 * focus, les flèches s'y déplacent) ; seule Lecture/Pause est prise par le
 * lecteur, pour relancer : la touche qui a mis en pause remet en lecture.
 */
object PlayerKeyLogic {
    enum class Action {
        PLAY_NEXT, // épisode / film suivant, tout de suite
        ACCEPT_QUALITY, // « Passer en 1080p » accepté
        SKIP_SEGMENT, // fin de l'intro / du récap
        PAUSE_MENU, // pause + menu pause
        PLAY, // reprise (touche Lecture seule)
        RESUME, // menu pause ouvert : le refermer et relancer la lecture
        SEEK_BACK, // −10 s (plus en restant appuyé)
        SEEK_FORWARD, // +30 s
        SHOW_BAR, // ↑ / ↓ : barre de progression quelques secondes
        EXIT, // Stop : quitter la lecture
        NONE, // touche laissée à Android
    }

    /** Ce que l'écran affiche au moment de l'appui. */
    data class Screen(
        val upNextShown: Boolean = false, // carte « Épisode suivant »
        val qualityCardShown: Boolean = false, // carte « Passer en 1080p ? »
        val skipShown: Boolean = false, // bouton « Passer l'intro / le récap »
        val hasNext: Boolean = false, // un épisode / film suivant existe
        val menuShown: Boolean = false, // menu pause ouvert
    )

    /** OK de la télécommande (et Entrée d'un clavier). */
    fun isConfirm(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER

    /** Action d'un appui (touche enfoncée) sur [keyCode] ; [repeat] : rang de la répétition (touche maintenue). */
    fun action(keyCode: Int, screen: Screen, repeat: Int = 0): Action {
        val action = firstPress(keyCode, screen)
        // Touche maintenue : pause et reprise ne basculent qu'au premier appui (sinon le menu
        // s'ouvre et se referme en boucle) ; les flèches gardent leurs répétitions (accélération)
        return if (repeat > 0 && (action == Action.PAUSE_MENU || action == Action.RESUME)) Action.NONE else action
    }

    /** Action du premier appui sur [keyCode], selon ce que l'écran affiche. */
    private fun firstPress(keyCode: Int, screen: Screen): Action {
        if (screen.menuShown) {
            return when (keyCode) {
                // Lecture/Pause bascule, Lecture relance, Espace (clavier) fait comme Lecture/Pause
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_SPACE -> Action.RESUME
                else -> Action.NONE // laissée au menu
            }
        }
        if (isConfirm(keyCode)) {
            when {
                screen.upNextShown -> return Action.PLAY_NEXT
                screen.qualityCardShown -> return Action.ACCEPT_QUALITY
                screen.skipShown -> return Action.SKIP_SEGMENT
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> Action.PAUSE_MENU
            KeyEvent.KEYCODE_MEDIA_PLAY -> Action.PLAY
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> Action.SEEK_BACK
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> Action.SEEK_FORWARD
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> Action.SHOW_BAR
            // Rien à enchaîner : la touche Suivant est laissée à Android
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (screen.hasNext) Action.PLAY_NEXT else Action.NONE
            KeyEvent.KEYCODE_MEDIA_STOP -> Action.EXIT
            else -> Action.NONE
        }
    }
}
