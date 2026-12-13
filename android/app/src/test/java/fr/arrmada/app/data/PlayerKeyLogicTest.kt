package fr.arrmada.app.data

import android.view.KeyEvent
import fr.arrmada.app.data.PlayerKeyLogic.Action
import fr.arrmada.app.data.PlayerKeyLogic.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Touches pendant la lecture : OK fait ce que l'écran propose, sinon pause ; menu ouvert, Lecture/Pause relance. */
class PlayerKeyLogicTest {

    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    @Test
    fun okPausesWhenNothingIsOffered() {
        assertEquals(Action.PAUSE_MENU, PlayerKeyLogic.action(ok, Screen()))
        assertEquals(Action.PAUSE_MENU, PlayerKeyLogic.action(KeyEvent.KEYCODE_ENTER, Screen()))
        assertEquals(Action.PAUSE_MENU, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Screen()))
    }

    @Test
    fun okDoesWhatTheScreenOffersInOrder() {
        // Tout affiché : l'épisode suivant passe d'abord, puis la qualité, puis l'intro
        assertEquals(Action.PLAY_NEXT, PlayerKeyLogic.action(ok, Screen(upNextShown = true, qualityCardShown = true, skipShown = true)))
        assertEquals(Action.ACCEPT_QUALITY, PlayerKeyLogic.action(ok, Screen(qualityCardShown = true, skipShown = true)))
        assertEquals(Action.SKIP_SEGMENT, PlayerKeyLogic.action(ok, Screen(skipShown = true)))
        // Lecture/Pause n'accepte rien : il met en pause
        assertEquals(Action.PAUSE_MENU, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Screen(skipShown = true)))
    }

    @Test
    fun arrowsAndMediaKeys() {
        assertEquals(Action.SEEK_BACK, PlayerKeyLogic.action(KeyEvent.KEYCODE_DPAD_LEFT, Screen()))
        assertEquals(Action.SEEK_FORWARD, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Screen()))
        assertEquals(Action.SHOW_BAR, PlayerKeyLogic.action(KeyEvent.KEYCODE_DPAD_UP, Screen()))
        assertEquals(Action.PLAY, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY, Screen()))
        assertEquals(Action.EXIT, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_STOP, Screen()))
        assertEquals(Action.NONE, PlayerKeyLogic.action(KeyEvent.KEYCODE_VOLUME_UP, Screen()))
    }

    @Test
    fun nextKeyOnlyWhenSomethingFollows() {
        assertEquals(Action.PLAY_NEXT, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_NEXT, Screen(hasNext = true)))
        assertEquals(Action.NONE, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_NEXT, Screen()))
    }

    @Test
    fun playPauseResumesFromTheMenu() {
        // Menu pause ouvert : la touche qui a mis en pause relance la lecture
        val menu = Screen(menuShown = true)
        assertEquals(Action.RESUME, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, menu))
        assertEquals(Action.RESUME, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY, menu))
        assertEquals(Action.RESUME, PlayerKeyLogic.action(KeyEvent.KEYCODE_SPACE, menu))
    }

    @Test
    fun theMenuKeepsItsOwnKeys() {
        // OK clique sur l'élément qui a le focus, les flèches s'y déplacent, Pause n'a rien
        // à faire (déjà en pause) : rien de tout ça n'est intercepté par le lecteur,
        // même avec une carte de qualité ou un épisode suivant en attente
        val menu = Screen(menuShown = true, qualityCardShown = true, skipShown = true, hasNext = true)
        listOf(
            ok, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_REWIND,
        ).forEach { key -> assertEquals("touche $key", Action.NONE, PlayerKeyLogic.action(key, menu)) }
    }

    @Test
    fun aHeldKeyTogglesOnlyOnce() {
        // Touche maintenue : Android répète l'appui. Seul le premier met en pause ou relance,
        // sinon le menu s'ouvrirait et se refermerait en boucle tant que le doigt reste appuyé
        val held = 1
        assertEquals(Action.NONE, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Screen(menuShown = true), repeat = held))
        assertEquals(Action.NONE, PlayerKeyLogic.action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Screen(), repeat = held))
        assertEquals(Action.NONE, PlayerKeyLogic.action(ok, Screen(), repeat = held))
        // Les flèches, elles, accélèrent quand on reste appuyé : la répétition garde son effet
        assertEquals(Action.SEEK_BACK, PlayerKeyLogic.action(KeyEvent.KEYCODE_DPAD_LEFT, Screen(), repeat = held))
    }

    @Test
    fun confirmKeys() {
        assertTrue(PlayerKeyLogic.isConfirm(ok))
        assertTrue(PlayerKeyLogic.isConfirm(KeyEvent.KEYCODE_ENTER))
        assertFalse(PlayerKeyLogic.isConfirm(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }
}
