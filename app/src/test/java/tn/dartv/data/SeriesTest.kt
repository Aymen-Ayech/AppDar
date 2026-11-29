package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SeriesTest {

    @Test fun parsesSeriesListNewestFirst() {
        val raw = """[{"name":"FR - L'Institut (2025) (US)","series_id":"52459","cover":"https://x/a.jpg","plot":"Mystère","genre":"Drame","releaseDate":"2025-07-13","last_modified":"100","rating":"8"},
                     {"name":"AR-TN - حال واحوال","series_id":7,"cover":"","releaseDate":"2025 (تونس)","last_modified":"300","rating":"0"},
                     {"name":"sans id"}]"""
        val list = SeriesData.newest(SeriesData.parseList(raw, "c"), 10)
        assertEquals(listOf(7, 52459), list.map { it.id })
        assertEquals("حال واحوال", list[0].title)
        assertEquals("2025", list[0].year)
        assertNull(list[0].cover)
        assertEquals("L'Institut", list[1].title)
        assertEquals(8.0, list[1].rating!!, 0.0)
    }

    @Test fun parsesEpisodesInOrder() {
        val raw = """{"seasons":[],"info":{"name":"X"},"episodes":{
            "2":[{"id":"21","episode_num":"1","title":"X - S02E01 - Retour","container_extension":"mkv","season":2,"info":{"duration":"00:45:00","plot":"p"}}],
            "1":[{"id":"12","episode_num":2,"title":"X - S01E02","container_extension":"mp4","season":1,"info":{}},
                 {"id":"11","episode_num":1,"title":"Pilote","container_extension":"mp4","season":1,"info":{"movie_image":"http://x/e.jpg"}}]}}"""
        val eps = SeriesData.parseEpisodes(raw)
        assertEquals(listOf(11, 12, 21), eps.map { it.id })
        assertEquals("http://x/e.jpg", eps[0].image)
        val s = Series(1, "X", null, null, 0, "c")
        assertEquals("Retour", SeriesData.episodeTitle(eps[2], s))
        assertEquals("Épisode 2", SeriesData.episodeTitle(eps[1], s))
        assertEquals("Pilote", SeriesData.episodeTitle(eps[0], s))
    }

    @Test fun episodesAsArrayOfSeasons() {
        val raw = """{"episodes":[[{"id":"5","episode_num":"1","title":"A"}],[{"id":"6","episode_num":"1","title":"B"}]]}"""
        assertEquals(listOf(1, 2), SeriesData.parseEpisodes(raw).map { it.season })
    }

    @Test fun picksSeriesRows() {
        val cats = listOf(
            Category("1681", "FRANCE SERIES ⁴ᴷ ³⁸⁴⁰ᴾ"),
            Category("153", "FRANCE SÉRIES"),
            Category("1709", "مسلسلات تونسية"),
            Category("436", "مسلسلات تركية مدبلجة"),
            Category("383", "يعرض الآن عربي"),
            Category("214", "FRANCE ENFANTS"),
        )
        val p = Vod.pick(cats, "series").associate { it.first.key to it.second.id }
        assertEquals("153", p["s_fr"])
        assertEquals("1709", p["s_tn"])
        assertEquals("436", p["s_tr_dub"])
        assertEquals("383", p["s_ar_now"])
        assertEquals("214", Vod.pick(cats, "kids_series").associate { it.first.key to it.second.id }["ks_fr"])
    }

    @Test fun resumeRoundTrip() {
        val s = Series(9, "FR - X (2020)", "http://x/c.jpg", null, 0, "c", "plot", "Drame", "2020")
        val back = SeriesData.resumeFromJson(SeriesData.resumeToJson(listOf(SeriesResume(s, 77, 2, 5, 30_000, 60_000))))
        assertEquals(77, back[0].episodeId)
        assertEquals(2, back[0].season)
        assertEquals("X", back[0].series.title)
        assertEquals(0.5f, back[0].fraction, 0.001f)
    }
}
