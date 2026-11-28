package tn.dartv.remote

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
class RemoteServerTest {
    private val calls = mutableListOf<String>()
    private val server = RemoteServer(object : RemoteServer.Api {
        override val pin = "4821"
        override fun page() = "<html>DarTV</html>".toByteArray()
        override fun handle(method: String, path: String, query: Map<String, String>): RemoteServer.Response {
            calls += "$method $path ${query["k"] ?: query["q"] ?: ""}"
            return RemoteServer.Response.json("{\"ok\":true}")
        }
    })
    private var port = 0

    @Before fun start() { port = server.start() }
    @After fun stop() = server.stop()

    private fun request(path: String, pin: String? = null, method: String = "GET"): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        pin?.let { c.setRequestProperty("X-Pin", it) }
        val code = c.responseCode
        val body = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        return code to body
    }

    @Test fun servesPageWithoutCode() {
        val (code, body) = request("/")
        assertEquals(200, code)
        assertTrue(body.contains("DarTV"))
    }

    @Test fun refusesApiWithoutOrWithWrongCode() {
        assertEquals(401, request("/api/state").first)
        assertEquals(401, request("/api/state", pin = "0000").first)
        assertTrue(calls.isEmpty())
    }

    @Test fun acceptsCodeInHeaderOrQuery() {
        assertEquals(200, request("/api/key?k=up", pin = "4821", method = "POST").first)
        assertEquals(200, request("/api/search?q=bein%20sport&pin=4821").first)
        assertEquals(listOf("POST /api/key up", "GET /api/search bein sport"), calls)
    }

    @Test fun locksAfterTooManyWrongCodes() {
        repeat(8) { request("/api/state", pin = "1111") }
        assertEquals(429, request("/api/state", pin = "4821").first)
    }

    @Test fun unknownPathIs404() {
        assertEquals(404, request("/etc/passwd").first)
    }
}
