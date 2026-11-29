package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VodTest {

    @Test fun cleansProviderTitles() {
        assertEquals("Warrior Kid", Vod.cleanTitle("FR - Warrior Kid (2026)"))
        assertEquals("Warrior Kid", Vod.cleanTitle("4K-FR-HDR - Warrior Kid (2026)"))
        assertEquals("الكلاب السبعة", Vod.cleanTitle("AR-EG - 7 Dogs (2026) الكلاب السبعة").substringAfter("7 Dogs ").trim())
        assertEquals("ONG", Vod.cleanTitle("FR - ONG (2026) (FR)"))
        assertEquals("Mission Impossible", Vod.cleanTitle("Mission Impossible"))
        assertEquals("2026", Vod.year("FR - Warrior Kid (2026)"))
        assertNull(Vod.year("AR-TN - فوفعة"))
    }

    @Test fun picksRowsAndSkipsHeavyVersions() {
        val cats = listOf(
            Category("1895", "FR - LE DRENIER AJOUTEE ᴰᴼᴸᴮʸ ᴬᵁᴰᴵᴼ"),
            Category("1093", "FR - LE DRENIER AJOUTEE"),
            Category("172", "FR - ENFANTS ᴰᴼᴸᴮʸ ᴬᵁᴰᴵᴼ ⁴ᴷ ³⁸⁴⁰ᴾ"),
            Category("400", "FR - ENFANTS"),
            Category("1254", "أفلام تونسيه"),
            Category("669", "أفلام عربية حديثه"),
        )
        val picked = Vod.pick(cats).associate { it.first.key to it.second.id }
        assertEquals("1093", picked["v_new"])
        assertEquals("400", Vod.pick(cats, "kids").associate { it.first.key to it.second.id }["k_fr"])
        assertEquals("1254", picked["v_tn"])
        assertEquals("669", picked["v_ar"])
        assertNull(picked["v_box"])
    }

    @Test fun parsesMoviesNewestFirst() {
        val raw = """[{"stream_id":"10","name":"FR - A (2020)","stream_icon":"http://x/a.jpg","rating":"7.5","container_extension":"mkv","added":"100"},
                     {"stream_id":11,"name":"FR - B","stream_icon":"","rating":"0","container_extension":"","added":"300"},
                     {"name":"sans id"}]"""
        val list = Vod.newest(Vod.parseMovies(raw, "c"), 10)
        assertEquals(listOf(11, 10), list.map { it.id })
        assertEquals("mp4", list[0].ext)
        assertNull(list[0].icon)
        assertNull(list[0].rating)
        assertEquals(7.5, list[1].rating!!, 0.0)
    }

    @Test fun resumeRoundTrip() {
        val m = Movie(5, "FR - A (2020)", "http://x/a.jpg", null, "mkv", 0, "c")
        val back = Vod.resumeFromJson(Vod.resumeToJson(listOf(Resume(m, 60_000, 120_000))))
        assertEquals(1, back.size)
        assertEquals(5, back[0].movie.id)
        assertEquals(0.5f, back[0].fraction, 0.001f)
    }
}
