package tn.dartv.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrefsTest {
    private lateinit var app: Application

    @Before fun clean() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("dartv", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun oldSingleAccountIsKeptWithItsData() {
        app.getSharedPreferences("dartv", Context.MODE_PRIVATE).edit()
            .putString("server", "http://exemple.tn").putString("user", "u1").putString("pass", "p1")
            .putString("favs", "5,7").putString("format", "m3u8").putStringSet("hidden", setOf("9"))
            .commit()
        val p = Prefs(app)
        assertEquals(Account("http://exemple.tn", "u1", "p1"), p.account)
        assertEquals("exemple.tn", p.active!!.label)
        assertEquals(listOf(5, 7), p.favorites)
        assertEquals("m3u8", p.format)
        assertEquals(setOf("9"), p.hidden)
    }

    @Test fun eachProviderKeepsItsOwnFavorites() {
        val p = Prefs(app)
        p.account = Account("http://a.tn", "u", "x")
        p.favorites = listOf(1, 2)
        val first = p.activeId!!
        p.account = Account("http://b.tn:8080", "v", "y")
        assertEquals(emptyList<Int>(), p.favorites)
        p.favorites = listOf(3)
        assertEquals(listOf("a.tn", "b.tn"), p.accounts.map { it.label })
        p.activeId = first
        assertEquals(listOf(1, 2), p.favorites)
    }

    @Test fun sameServerAndUserUpdatesInsteadOfDuplicating() {
        val p = Prefs(app)
        p.account = Account("http://a.tn", "u", "old")
        p.account = Account("http://a.tn", "u", "new")
        assertEquals(1, p.accounts.size)
        assertEquals("new", p.account!!.password)
        p.account = Account("http://a.tn", "w", "z")
        assertEquals(listOf("a.tn · u", "a.tn · w"), p.accounts.map { it.label })
    }

    @Test fun removingAProviderErasesItsData() {
        val p = Prefs(app)
        p.account = Account("http://a.tn", "u", "x")
        p.favorites = listOf(1)
        val id = p.activeId!!
        p.removeAccount(id)
        assertNull(p.account)
        assertEquals(0, p.accounts.size)
        p.activeId = id
        assertEquals(emptyList<Int>(), p.favorites)
    }
}
