package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** La lecture en flux doit donner exactement le même résultat que l'ancienne lecture en mémoire. */
@RunWith(RobolectricTestRunner::class)
class ChannelParserTest {
    private val json = """
        [{"num":1,"name":" beIN Sports 1 ","stream_type":"live","stream_id":101,"stream_icon":"http://x/l.png","category_id":"7","tv_archive":0},
         {"num":"2","name":"BFM TV","stream_id":"102","stream_icon":"","category_id":7,"epg_channel_id":null},
         {"num":3,"name":"Sans id","category_id":"7"},
         {"num":4,"name":"Wataniya","stream_id":104.0,"stream_icon":null,"category_id":"9","extra":{"a":[1,2]}}]
    """.trimIndent()

    @Test fun streamingParserMatchesInMemoryParser() {
        val f = File.createTempFile("streams", ".json").apply { writeText(json) }
        val streamed = XtreamApi.parseChannels(f)
        assertEquals(XtreamApi.parseChannels(json), streamed)
        assertEquals(listOf(101, 102, 104), streamed.map { it.id })
        assertEquals("beIN Sports 1", streamed[0].name)
        assertNull(streamed[1].icon)
        assertEquals("7", streamed[1].categoryId)
        f.delete()
    }
}
