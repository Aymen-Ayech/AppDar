package tn.dartv.remote

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.PixelCopy
import org.json.JSONArray
import org.json.JSONObject
import tn.dartv.AppViewModel
import tn.dartv.Screen
import tn.dartv.Tab
import tn.dartv.data.Channel
import tn.dartv.data.DiagLog
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Relie la télécommande web à l'appli : lecture de l'état, touches, recherche, lecture, capture. */
class RemoteBridge(private val activity: Activity, private val vm: AppViewModel) : RemoteServer.Api {

    private val main = Handler(Looper.getMainLooper())

    override val pin: String get() = vm.prefs.remotePin

    override fun page(): ByteArray = activity.assets.open("remote.html").use { it.readBytes() }

    /** Exécute sur le thread principal et attend le résultat. */
    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val result = AtomicReference<Result<T>>()
        val latch = CountDownLatch(1)
        main.post {
            result.set(runCatching(block))
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
        return (result.get() ?: Result.failure(IllegalStateException("Délai dépassé"))).getOrThrow()
    }

    override fun handle(method: String, path: String, query: Map<String, String>): RemoteServer.Response {
        return when (path) {
            "/api" -> RemoteServer.Response.json(HELP)
            "/api/state" -> RemoteServer.Response.json(onMain { state() }.toString())
            "/api/key" -> {
                val k = query["k"] ?: return RemoteServer.Response.error(400, "Paramètre k manquant")
                val ok = onMain { key(k) }
                if (ok) RemoteServer.Response.json("{\"ok\":true}") else RemoteServer.Response.error(400, "Touche inconnue : $k")
            }
            "/api/tab" -> {
                val t = Tab.entries.firstOrNull { it.name.equals(query["name"], true) || it.label.equals(query["name"], true) }
                    ?: return RemoteServer.Response.error(400, "Onglet inconnu")
                onMain { vm.goToTab(t) }
                RemoteServer.Response.json("{\"ok\":true}")
            }
            "/api/search" -> RemoteServer.Response.json(onMain { search(query["q"].orEmpty()) }.toString())
            "/api/favorites" -> RemoteServer.Response.json(onMain { channels(vm.favoriteChannels()) }.toString())
            "/api/recent" -> RemoteServer.Response.json(onMain { channels(vm.recentChannels()) }.toString())
            "/api/play" -> {
                val id = query["id"]?.toIntOrNull() ?: return RemoteServer.Response.error(400, "Paramètre id manquant")
                if (onMain { vm.playChannel(id) }) RemoteServer.Response.json("{\"ok\":true}")
                else RemoteServer.Response.error(404, "Chaîne introuvable")
            }
            "/api/favorite" -> {
                val id = query["id"]?.toIntOrNull() ?: return RemoteServer.Response.error(400, "Paramètre id manquant")
                onMain { vm.toggleFavorite(id) }
                RemoteServer.Response.json("{\"ok\":true}")
            }
            "/api/text" -> {
                val t = query["t"]
                RemoteServer.Response.json(onMain {
                    val target = vm.currentTextTarget()
                    if (t != null && target != null) {
                        target.set(if (query["mode"] == "append") target.get() + t else t)
                    }
                    JSONObject()
                        .put("target", target?.label ?: JSONObject.NULL)
                        .put("secret", target?.secret ?: false)
                        .put("value", if (target == null || target.secret) "" else target.get())
                        .put("written", t != null && target != null)
                }.toString())
            }
            "/api/login" -> {
                val server = query["server"].orEmpty()
                val user = query["user"].orEmpty()
                val pass = query["pass"].orEmpty()
                if (server.isBlank() || user.isBlank() || pass.isBlank()) return RemoteServer.Response.error(400, "Remplissez les trois champs")
                val ok = onMain {
                    if (vm.screen != Screen.Login) false else { vm.remoteLogin = Triple(server, user, pass); true }
                }
                if (ok) RemoteServer.Response.json("{\"ok\":true}")
                else RemoteServer.Response.error(409, "Déjà connecté : utilisez Réglages → Changer de compte d'abord")
            }
            "/api/system" -> RemoteServer.Response.json(onMain {
                val r = tn.dartv.data.SystemCheck.run(activity)
                JSONObject().put("verdict", r.verdict).put("items", JSONArray().apply {
                    r.items.forEach { put(JSONObject().put("label", it.label).put("value", it.value).put("problem", it.problem)) }
                })
            }.toString())
            "/api/screenshot" -> screenshot()?.let { RemoteServer.Response.png(it) }
                ?: RemoteServer.Response.error(500, "Capture impossible")
            else -> RemoteServer.Response.error(404, "Route inconnue")
        }
    }

    private fun channelJson(c: Channel) = JSONObject()
        .put("id", c.id)
        .put("name", c.name)
        .put("group", vm.groupLabel(c.categoryId))
        .put("icon", c.icon ?: JSONObject.NULL)
        .put("favorite", vm.isFavorite(c.id))

    private fun channels(list: List<Channel>) = JSONArray().apply { list.take(100).forEach { put(channelJson(it)) } }

    private fun search(q: String): JSONArray {
        val key = vm.normalize(q.trim())
        if (key.length < 2) return JSONArray()
        return channels(vm.searchAll(key, limit = 60))
    }

    private fun state(): JSONObject {
        val s = vm.screen
        return JSONObject()
            .put("version", vm.installedVersion)
            .put("screen", s::class.simpleName)
            .put("tab", vm.selectedTab.name)
            .put("playing", vm.nowPlaying?.let { channelJson(it) } ?: JSONObject.NULL)
            .put("channels", vm.channelCount)
            .put("visibleGroups", vm.visibleCategories.size)
            .put("format", vm.prefs.format)
            .put("lastZapMs", vm.lastZapMs ?: JSONObject.NULL)
            .put("serverPingMs", vm.serverPingMs ?: JSONObject.NULL)
            .put("account", vm.accountInfo?.let {
                JSONObject().put("status", it.status).put("expiresAt", it.expiresAt ?: JSONObject.NULL)
                    .put("maxConnections", it.maxConnections ?: JSONObject.NULL)
                    .put("activeConnections", it.activeConnections ?: JSONObject.NULL)
            } ?: JSONObject.NULL)
            .put("events", JSONArray().apply {
                DiagLog.entries.take(15).forEach {
                    put(JSONObject().put("time", it.time).put("error", it.error).put("message", it.message))
                }
            })
            .put("loggedIn", s != Screen.Login)
            .put("textTarget", vm.currentTextTarget()?.label ?: JSONObject.NULL)
    }

    private fun key(k: String): Boolean {
        val code = when (k.lowercase()) {
            "up", "haut" -> KeyEvent.KEYCODE_DPAD_UP
            "down", "bas" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left", "gauche" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right", "droite" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok", "center", "enter" -> KeyEvent.KEYCODE_DPAD_CENTER
            "back", "retour" -> KeyEvent.KEYCODE_BACK
            "chup" -> KeyEvent.KEYCODE_CHANNEL_UP
            "chdown" -> KeyEvent.KEYCODE_CHANNEL_DOWN
            "menu" -> KeyEvent.KEYCODE_MENU
            else -> return false
        }
        val t = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        activity.dispatchKeyEvent(KeyEvent(t, t + 50, KeyEvent.ACTION_UP, code, 0))
        return true
    }

    /** Capture de l'interface DarTV (la vidéo elle-même apparaît en noir). */
    private fun screenshot(): ByteArray? {
        val view = onMain { activity.window.decorView }
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val ok = if (Build.VERSION.SDK_INT >= 26) {
            val latch = CountDownLatch(1)
            var success = false
            PixelCopy.request(activity.window, bmp, { r -> success = r == PixelCopy.SUCCESS; latch.countDown() }, main)
            latch.await(5, TimeUnit.SECONDS)
            success
        } else {
            onMain { view.draw(android.graphics.Canvas(bmp)) }
            true
        }
        if (!ok) return null
        // Réduit à 960 px de large pour un transfert rapide.
        val scaled = if (w > 960) Bitmap.createScaledBitmap(bmp, 960, h * 960 / w, true) else bmp
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    companion object {
        private val HELP = """
            {"auth":"en-tête X-Pin: <code> ou ?pin=<code>",
             "routes":{
              "GET /api/state":"état de l'appli, chaîne en cours, compte, derniers évènements",
              "GET /api/screenshot":"capture PNG de l'interface",
              "GET|POST /api/text?t=texte&mode=replace|append":"lire/écrire le champ texte actif de DarTV",
              "POST /api/login?server=…&user=…&pass=…":"se connecter au compte IPTV depuis le téléphone",
              "GET /api/system":"bilan mode développeur / restrictions de la box",
              "POST /api/key?k=up|down|left|right|ok|back|chup|chdown|menu":"appuyer sur une touche",
              "POST /api/tab?name=HOME|INFO|SPORT|FILMS|MORE|GUIDE|SETTINGS":"changer d'onglet",
              "GET /api/search?q=texte":"chercher une chaîne",
              "GET /api/favorites":"favoris", "GET /api/recent":"chaînes récentes",
              "POST /api/play?id=123":"lancer une chaîne",
              "POST /api/favorite?id=123":"ajouter/retirer un favori"}}
        """.trimIndent()
    }
}
