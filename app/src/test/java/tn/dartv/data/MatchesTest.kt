package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchesTest {
    private val h = 3_600_000L
    private val now = 100 * h

    @Test fun readsCommonTitleShapes() {
        assertEquals(Matches.Teams("Fribourg", "Leipzig", null), Matches.parse("Fribourg / Leipzig"))
        assertEquals(Matches.Teams("PSG", "Marseille", "Ligue 1"), Matches.parse("Ligue 1 : PSG – Marseille"))
        assertEquals(Matches.Teams("Real Madrid", "Séville", null), Matches.parse("Real Madrid vs Séville (direct)"))
        assertEquals(Matches.Teams("Lens", "Lille", null), Matches.parse("Direct : Lens - Lille"))
        assertEquals(Matches.Teams("الهلال", "النصر", null), Matches.parse("الهلال × النصر"))
        assertEquals("Premier League", Matches.parse("Arsenal - Chelsea - Premier League")?.competition)
        // Programme des beIN arabes.
        assertEquals(
            Matches.Teams("Arsenal", "Manchester City", "English Premier League"),
            Matches.parse("Arsenal vs Manchester City - English Premier League 2026/2027 - Week 1"),
        )
        assertEquals(
            Matches.Teams("PSG", "Lorient", "French Ligue 1"),
            Matches.parse("PSG vs Lorient - French Ligue 1 2026/2027 - Week 12"),
        )
        assertNull(Matches.parse("UEFA UCL  Magazine 2026/2027 -MD5 Review"))
    }

    @Test fun ignoresShowsAndOtherSports() {
        assertNull(Matches.parse("beIN SPORTS, le plus grand des spectacles"))
        assertNull(Matches.parse("Canal Football Club"))
        assertNull(Matches.parse("NFL Extra"))
        assertNull(Matches.parse("Saran / Caen", "Starligue, handball"))
        assertNull(Matches.parse("NBA : Lakers - Celtics"))
        assertNull(Matches.parse("Résumé : PSG - Marseille"))
        assertNull(Matches.parse("2024 - 2025"))
    }

    @Test fun mergesChannelsAndKeepsFirstBroadcast() {
        val fr = Channel(1, 1, "FR: BEIN SPORTS 1", null, "a")
        val ar = Channel(2, 2, "AR: BEIN SPORTS 1", null, "b")
        val live = EpgEntry("Fribourg / Leipzig", now - h / 2, now + h)
        val replay = EpgEntry("Fribourg / Leipzig", now + 5 * h, now + 7 * h)
        val later = EpgEntry("Lens - Lille", now + 2 * h, now + 4 * h)
        val ended = EpgEntry("Nice - Lyon", now - 3 * h, now - h)
        val m = Matches.collect(
            listOf(fr to listOf(ended, live, later, replay), ar to listOf(live.copy(start = live.start + 60_000))),
            now,
            now + 10 * h,
        )
        assertEquals(listOf("Fribourg", "Lens"), m.map { it.home })
        assertEquals(listOf(fr, ar), m[0].channels)
        assertEquals(true, m[0].isLive(now))
        assertEquals(false, m[1].isLive(now))
    }
}
