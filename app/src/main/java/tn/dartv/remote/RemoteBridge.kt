package tn.dartv.remote

import android.content.Context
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
import tn.dartv.data.SystemCheck
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Relie la télécommande web à l'appli et à la box.
 * - Routes DarTV (chaînes, favoris, onglets…) : quand DarTV est à l'écran.
 * - Routes « box » (touches, texte, capture, clic, applis) : partout, si le contrôle
 *   de la box est activé dans Paramètres → Accessibilité → DarTV.
 */
class RemoteBridge(private val ctx: Context) : RemoteServer.Api {

    private val main = Handler(Looper.getMainLooper())

    override val pin: String get() = RemoteHub.prefs()?.remotePin ?: "------"

    override fun page(): ByteArray = ctx.assets.open("remote.html").use { it.readBytes() }

    private fun ok() = RemoteServer.Response.json("{\"ok\":true}")
    private fun err(code: Int, msg: String) = RemoteServer.Response.error(code, msg)
    private val needDarTv get() = err(409, "Ouvrez DarTV sur la télé pour cette commande")
    private val needBox get() = err(409, "Activez « Contrôle de la box » : Paramètres → Accessibilité → DarTV")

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
        val vm = RemoteHub.vm
        val activity = RemoteHub.activity
        val box = RemoteHub.box
        val dartvOnScreen = vm != null && activity != null

        return when (path) {
            "/api" -> RemoteServer.Response.json(HELP)
            "/api/state" -> RemoteServer.Response.json(onMain { state(if (dartvOnScreen) vm else null, box) }.toString())

            // ---------- Touches : dans DarTV si elle est à l'écran, sinon sur toute la box
            "/api/key" -> {
                val k = query["k"] ?: return err(400, "Paramètre k manquant")
                val systemKey = k in setOf("home", "accueil", "recents", "notifications", "settings")
                val done = when {
                    dartvOnScreen && !systemKey -> onMain { dartvKey(activity!!, k) }
                    box != null -> box.key(k)
                    else -> return needBox
                }
                if (done) ok() else err(400, "Touche sans effet : $k")
            }

            // ---------- Texte : champ actif de DarTV, sinon champ sélectionné de n'importe quelle appli
            "/api/text" -> {
                val t = query["t"]
                val target = if (dartvOnScreen) onMain { vm!!.currentTextTarget() } else null
                when {
                    target != null -> RemoteServer.Response.json(onMain {
                        if (t != null) target.set(if (query["mode"] == "append") target.get() + t else t)
                        JSONObject().put("target", target.label).put("secret", target.secret)
                            .put("value", if (target.secret) "" else target.get()).put("written", t != null)
                    }.toString())
                    box != null -> {
                        val written = t != null && box.setText(t)
                        RemoteServer.Response.json(
                            JSONObject().put("target", "Champ sélectionné sur la box").put("secret", false)
                                .put("value", "").put("written", written).toString(),
                        )
                    }
                    else -> RemoteServer.Response.json(
                        JSONObject().put("target", JSONObject.NULL).put("secret", false).put("value", "").put("written", false).toString(),
                    )
                }
            }

            // ---------- Capture : tout l'écran si possible, sinon l'interface DarTV
            "/api/screenshot" -> {
                box?.screenshot()?.let { return RemoteServer.Response.jpeg(it) }
                if (activity != null) dartvScreenshot(activity)?.let { return RemoteServer.Response.png(it) }
                err(500, "Capture impossible")
            }

            "/api/system" -> RemoteServer.Response.json(onMain {
                val r = SystemCheck.run(ctx)
                JSONObject().put("verdict", r.verdict).put("items", JSONArray().apply {
                    r.items.forEach { put(JSONObject().put("label", it.label).put("value", it.value).put("problem", it.problem)) }
                })
            }.toString())

            // ---------- Contrôle de toute la box
            "/api/box/screen" -> box?.let { RemoteServer.Response.json(it.screenJson().toString()) } ?: needBox
            "/api/box/click" -> {
                val i = query["i"]?.toIntOrNull() ?: return err(400, "Paramètre i manquant")
                val b = box ?: return needBox
                if (b.clickIndex(i)) ok() else err(404, "Élément introuvable : relisez l'écran")
            }
            "/api/box/tap" -> {
                val b = box ?: return needBox
                val (w, h) = b.screenSize()
                val x = query["x"]?.toIntOrNull() ?: query["fx"]?.toFloatOrNull()?.let { (it * w).toInt() }
                val y = query["y"]?.toIntOrNull() ?: query["fy"]?.toFloatOrNull()?.let { (it * h).toInt() }
                if (x == null || y == null) return err(400, "Paramètres x,y ou fx,fy manquants")
                if (b.tap(x, y)) ok() else err(400, "Clic sans effet")
            }
            "/api/box/apps" -> box?.let { RemoteServer.Response.json(it.apps().toString()) } ?: needBox
            "/api/box/open" -> {
                val pkg = query["package"] ?: return err(400, "Paramètre package manquant")
                val b = box ?: return needBox
                if (b.openApp(pkg)) ok() else err(404, "Appli introuvable")
            }

            // ---------- Routes propres à DarTV
            else -> {
                if (!dartvOnScreen) return needDarTv
                dartvRoute(path, query, vm!!)
            }
        }
    }

    private fun dartvRoute(path: String, query: Map<String, String>, vm: AppViewModel): RemoteServer.Response =
        when (path) {
            "/api/tab" -> {
                val t = Tab.entries.firstOrNull { it.name.equals(query["name"], true) || it.label.equals(query["name"], true) }
                if (t == null) err(400, "Onglet inconnu") else { onMain { vm.goToTab(t) }; ok() }
            }
            // Hors du thread principal : la recherche ne doit pas figer l'écran.
            "/api/search" -> RemoteServer.Response.json(search(vm, query["q"].orEmpty()).toString())
            // Diagnostic : programme brut d'une chaîne, et matchs du jour trouvés.
            "/api/epg" -> {
                val id = query["id"]?.toIntOrNull()
                if (id == null) err(400, "Paramètre id manquant")
                else RemoteServer.Response.json(runCatching { vm.rawEpg(id) }.getOrElse { JSONObject().put("error", it.message) }.toString())
            }
            // Mémoire utilisée par DarTV (pour mesurer avant / après une mise à jour).
            "/api/memory" -> {
                val mi = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
                val rt = Runtime.getRuntime()
                RemoteServer.Response.json(
                    JSONObject()
                        .put("pssMb", mi.totalPss / 1024)
                        .put("javaUsedMb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024))
                        .put("javaMaxMb", rt.maxMemory() / (1024 * 1024))
                        .put("nativeMb", android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024))
                        .toString(),
                )
            }
            "/api/catalog" -> runCatching {
                RemoteServer.Response.json(vm.catalogJson(query["action"].orEmpty(), query["category_id"]))
            }.getOrElse { err(400, it.message ?: "Erreur") }
            "/api/matches" -> RemoteServer.Response.json(onMain {
                JSONArray().apply {
                    vm.matches.forEach { m ->
                        put(
                            JSONObject().put("home", m.home).put("away", m.away).put("competition", m.competition)
                                .put("start", m.start / 1000).put("end", m.end / 1000)
                                .put("channels", JSONArray().apply { m.channels.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } }),
                        )
                    }
                }
            }.toString())
            "/api/favorites" -> RemoteServer.Response.json(onMain { channels(vm, vm.favoriteChannels()) }.toString())
            "/api/recent" -> RemoteServer.Response.json(onMain { channels(vm, vm.recentChannels()) }.toString())
            "/api/play" -> {
                val id = query["id"]?.toIntOrNull()
                when {
                    id == null -> err(400, "Paramètre id manquant")
                    onMain { vm.playChannel(id) } -> ok()
                    else -> err(404, "Chaîne introuvable")
                }
            }
            "/api/favorite" -> {
                val id = query["id"]?.toIntOrNull()
                if (id == null) err(400, "Paramètre id manquant") else { onMain { vm.toggleFavorite(id) }; ok() }
            }
            "/api/login" -> {
                val server = query["server"].orEmpty()
                val user = query["user"].orEmpty()
                val pass = query["pass"].orEmpty()
                when {
                    server.isBlank() || user.isBlank() || pass.isBlank() -> err(400, "Remplissez les trois champs")
                    onMain { if (vm.screen != Screen.Login) false else { vm.remoteLogin = Triple(server, user, pass); true } } -> ok()
                    else -> err(409, "Déjà connecté : utilisez Réglages → Changer de compte d'abord")
                }
            }
            else -> err(404, "Route inconnue")
        }

    private fun channelJson(vm: AppViewModel, c: Channel) = JSONObject()
        .put("id", c.id)
        .put("name", c.name)
        .put("group", vm.groupLabel(c.categoryId))
        .put("icon", c.icon ?: JSONObject.NULL)
        .put("favorite", vm.isFavorite(c.id))

    private fun channels(vm: AppViewModel, list: List<Channel>) =
        JSONArray().apply { list.take(100).forEach { put(channelJson(vm, it)) } }

    private fun search(vm: AppViewModel, q: String): JSONArray {
        val key = vm.normalize(q.trim())
        if (key.length < 2) return JSONArray()
        return channels(vm, vm.searchAll(key, limit = 60))
    }

    private fun state(vm: AppViewModel?, box: BoxControlService?): JSONObject {
        val o = JSONObject()
            .put("dartv", vm != null)
            .put("box", JSONObject().put("enabled", box != null).put("package", box?.currentPackage() ?: JSONObject.NULL))
        if (vm == null) return o.put("loggedIn", true)
        val s = vm.screen
        return o
            .put("version", vm.installedVersion)
            .put("screen", s::class.simpleName)
            .put("tab", vm.selectedTab.name)
            .put("world", vm.world.name)
            .put("vodTab", vm.vodTab.name)
            .put("playing", vm.nowPlaying?.let { channelJson(vm, it) } ?: JSONObject.NULL)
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

    private fun dartvKey(activity: android.app.Activity, k: String): Boolean {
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

    /** Capture de l'interface DarTV seule (la vidéo apparaît en noir). */
    private fun dartvScreenshot(activity: android.app.Activity): ByteArray? {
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
        val scaled = if (w > 960) Bitmap.createScaledBitmap(bmp, 960, h * 960 / w, true) else bmp
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    companion object {
        private val HELP = """
            {"auth":"en-tête X-Pin: <code à 6 chiffres> ou ?pin=<code>",
             "routes":{
              "GET /api/state":"état : DarTV à l'écran ?, appli affichée sur la box, chaîne en cours, compte, évènements",
              "GET /api/screenshot":"capture de l'écran (toute la box si le contrôle est activé)",
              "POST /api/key?k=up|down|left|right|ok|back|home|recents|notifications|settings|chup|chdown|menu":"appuyer sur une touche",
              "GET|POST /api/text?t=texte&mode=replace|append":"écrire dans le champ sélectionné (DarTV ou n'importe quelle appli)",
              "GET /api/box/screen":"éléments affichés sur la box (texte, type, position, cliquable) avec un numéro i",
              "POST /api/box/click?i=12":"cliquer l'élément n° i de la dernière lecture",
              "POST /api/box/tap?fx=0.5&fy=0.3":"cliquer à une position (fractions de l'écran) ou ?x=…&y=… en pixels",
              "GET /api/box/apps":"applis installées", "POST /api/box/open?package=…":"ouvrir une appli",
              "GET /api/system":"bilan mode développeur / restrictions de la box",
              "POST /api/login?server=…&user=…&pass=…":"connecter DarTV au compte IPTV",
              "POST /api/tab?name=HOME|FRANCE|ARAB|SPORT|FILMS|KIDS|MORE|GUIDE|SETTINGS":"onglet DarTV",
              "GET /api/search?q=texte":"chercher une chaîne", "GET /api/favorites":"favoris", "GET /api/recent":"récentes",
              "POST /api/play?id=123":"lancer une chaîne", "POST /api/favorite?id=123":"ajouter/retirer un favori"}}
        """.trimIndent()
    }
}
