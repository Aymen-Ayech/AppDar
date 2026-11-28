package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupRulesTest {
    @Test fun keepsFranceAndTunisiaInfoSportFilms() {
        listOf(
            "FR | INFO", "FRANCE NEWS", "|FR| SPORTS", "FR: BEIN SPORTS", "FR - CINÉMA", "FR FILMS",
            "TN | INFO", "TUNISIE SPORT", "AR | BEIN SPORTS", "ARABIC MOVIES", "AR: NEWS", "تونس أخبار",
        ).forEach { assertTrue(it, GroupRules.isDefaultVisible(it)) }
    }

    @Test fun hidesTheRest() {
        listOf(
            "UK | SPORTS", "DE NEWS", "FR | ENFANTS", "FR | DOCUMENTAIRES", "TN | GENERAL",
            "FR XXX ADULT", "ITALIA CINEMA", "AFRICA", "FRANCE", "ARGENTINA SPORT",
        ).forEach { assertFalse(it, GroupRules.isDefaultVisible(it)) }
    }

    @Test fun ordersInfoSportFilmsThenCountry() {
        val sorted = listOf("AR | FILMS", "FR SPORT", "TN INFO", "FR INFO", "FR FILMS")
            .sortedBy { GroupRules.rank(it) }
        assertEquals(listOf("FR INFO", "TN INFO", "FR SPORT", "FR FILMS", "AR | FILMS"), sorted)
    }
}
