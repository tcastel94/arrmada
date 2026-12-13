package fr.arrmada.app.data

import fr.arrmada.app.data.HomeLayoutLogic.Row
import fr.arrmada.app.data.HomeLayoutLogic.Slot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rangées de l'accueil : ordre et rangées masquées, lecture tolérante du réglage. */
class HomeLayoutLogicTest {

    @Test
    fun defaultWhenNothingSaved() {
        assertEquals(HomeLayoutLogic.DEFAULT, HomeLayoutLogic.parse(null))
        assertEquals(HomeLayoutLogic.DEFAULT, HomeLayoutLogic.parse(""))
        assertEquals(Row.entries.toList(), HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT))
    }

    @Test
    fun roundTripKeepsOrderAndHiddenRows() {
        val slots = listOf(
            Slot(Row.RECENT), Slot(Row.RESUME), Slot(Row.WATCHLIST, visible = false), Slot(Row.FOR_YOU), Slot(Row.UPCOMING, visible = false),
        )
        val text = HomeLayoutLogic.serialize(slots)
        assertEquals("recent,resume,-watchlist,foryou,-upcoming", text)
        // Rangée absente du réglage enregistré (ajoutée depuis) : à la fin, visible ;
        // « En ce moment », elle, se glisse sous « Reprendre »
        assertEquals(
            listOf(Slot(Row.RECENT), Slot(Row.RESUME), Slot(Row.NOW), Slot(Row.WATCHLIST, visible = false), Slot(Row.FOR_YOU), Slot(Row.UPCOMING, visible = false), Slot(Row.SAGAS)),
            HomeLayoutLogic.parse(text),
        )
        assertEquals(listOf(Row.RECENT, Row.RESUME, Row.FOR_YOU), HomeLayoutLogic.visible(slots))
    }

    @Test
    fun tolerantParsing() {
        val slots = HomeLayoutLogic.parse("upcoming, inconnu ,-resume,upcoming")
        assertEquals(
            listOf(Slot(Row.NOW), Slot(Row.UPCOMING), Slot(Row.RESUME, visible = false), Slot(Row.SAGAS), Slot(Row.WATCHLIST), Slot(Row.RECENT), Slot(Row.FOR_YOU)),
            slots,
        )
    }

    @Test
    fun nowRowSitsUnderResumeByDefault() {
        assertEquals(listOf(Row.RESUME, Row.NOW), HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT).take(2))
    }

    @Test
    fun nowRowIsInsertedIntoAnOlderSetting() {
        // Réglage d'avant la 2.15 : sous « Reprendre », visible ; les autres inconnues restent à la fin
        assertEquals(
            "resume,now,watchlist,-recent,foryou,upcoming,sagas",
            HomeLayoutLogic.serialize(HomeLayoutLogic.parse("resume,watchlist,-recent,foryou,upcoming")),
        )
        // « Reprendre » masquée : en tête
        assertEquals("now,-resume,recent", HomeLayoutLogic.serialize(HomeLayoutLogic.parse("-resume,recent")).substringBefore(",sagas"))
        // « Reprendre » absente du réglage (fichier abîmé) : en tête aussi
        assertEquals(Row.NOW, HomeLayoutLogic.parse("recent,sagas,watchlist,foryou,upcoming").first().row)
    }

    @Test
    fun nowRowKeepsThePlaceTheOwnerGaveIt() {
        // Déjà rangée (et masquée) par le propriétaire : ni déplacée, ni réaffichée, ni doublée
        assertEquals("recent,-now,resume", HomeLayoutLogic.serialize(HomeLayoutLogic.parse("recent,-now,resume,now")).substringBefore(",sagas"))
    }

    @Test
    fun toggleHidesThenShows() {
        val hidden = HomeLayoutLogic.toggle(HomeLayoutLogic.DEFAULT, Row.FOR_YOU)
        assertEquals(false, hidden.first { it.row == Row.FOR_YOU }.visible)
        assertEquals(HomeLayoutLogic.DEFAULT, HomeLayoutLogic.toggle(hidden, Row.FOR_YOU))
    }

    @Test
    fun moveUpButNotTheFirst() {
        val moved = HomeLayoutLogic.moveUp(HomeLayoutLogic.DEFAULT, Row.RECENT)
        assertEquals(listOf(Row.RESUME, Row.NOW, Row.SAGAS, Row.RECENT, Row.WATCHLIST, Row.FOR_YOU, Row.UPCOMING), moved.map { it.row })
        assertEquals(HomeLayoutLogic.DEFAULT, HomeLayoutLogic.moveUp(HomeLayoutLogic.DEFAULT, Row.RESUME))
    }
}
