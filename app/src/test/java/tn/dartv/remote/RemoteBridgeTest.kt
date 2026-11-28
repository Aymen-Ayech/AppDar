package tn.dartv.remote

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sans DarTV à l'écran ni contrôle de la box, les commandes sont refusées proprement. */
@RunWith(RobolectricTestRunner::class)
class RemoteBridgeTest {
    private val bridge = RemoteBridge(ApplicationProvider.getApplicationContext())

    @Test fun boxCommandsNeedAccessibility() {
        val r = bridge.handle("POST", "/api/key", mapOf("k" to "home"))
        assertEquals(409, r.code)
        assertTrue(String(r.body).contains("Accessibilit"))
        assertEquals(409, bridge.handle("GET", "/api/box/screen", emptyMap()).code)
        assertEquals(409, bridge.handle("POST", "/api/box/tap", mapOf("fx" to "0.5", "fy" to "0.5")).code)
    }

    @Test fun dartvCommandsNeedTheApp() {
        val r = bridge.handle("GET", "/api/search", mapOf("q" to "bein"))
        assertEquals(409, r.code)
        assertTrue(String(r.body).contains("Ouvrez DarTV"))
    }

    @Test fun stateAndHelpAlwaysAnswer() {
        val state = String(bridge.handle("GET", "/api/state", emptyMap()).body)
        assertTrue(state.contains("\"dartv\":false"))
        assertTrue(state.contains("\"enabled\":false"))
        assertEquals(200, bridge.handle("GET", "/api", emptyMap()).code)
    }
}
