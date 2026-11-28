package tn.dartv.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Contrôle de toute la box (n'importe quelle appli) via l'accessibilité Android,
 * sans mode développeur. Activé par l'utilisateur dans Paramètres → Accessibilité → DarTV.
 * Les commandes n'arrivent que par la télécommande web (Wi-Fi de la maison + code).
 */
class BoxControlService : AccessibilityService() {

    private val executor = Executors.newSingleThreadExecutor()

    /** Éléments de la dernière lecture d'écran, pour cliquer par numéro. */
    @Volatile private var lastNodes: List<AccessibilityNodeInfo> = emptyList()

    override fun onServiceConnected() {
        instance = this
        RemoteHub.onServiceChanged()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        RemoteHub.onServiceChanged()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        RemoteHub.onServiceChanged()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun currentPackage(): String? = rootInActiveWindow?.packageName?.toString()

    // ------------------------------------------------------------ Lecture de l'écran

    /** Liste des éléments visibles (textes, boutons, champs) avec leur position. */
    fun screenJson(): JSONObject {
        // Inclut temporairement tous les éléments, uniquement pendant la lecture demandée.
        val info = serviceInfo
        val previous = info.flags
        info.flags = previous or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        serviceInfo = info
        try {
            return readScreen()
        } finally {
            info.flags = previous
            serviceInfo = info
        }
    }

    private fun readScreen(): JSONObject {
        val root = rootInActiveWindow
        val nodes = ArrayList<AccessibilityNodeInfo>()
        val arr = JSONArray()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || nodes.size >= 300) return
            if (!n.isVisibleToUser) return
            val text = n.text?.toString()?.takeIf { it.isNotBlank() }
            val desc = n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            val interesting = text != null || desc != null || n.isClickable || n.isFocusable || n.isEditable
            if (interesting) {
                val r = Rect().also { n.getBoundsInScreen(it) }
                nodes += n
                arr.put(
                    JSONObject()
                        .put("i", nodes.size - 1)
                        .put("text", text ?: desc ?: "")
                        .put("id", n.viewIdResourceName ?: "")
                        .put("type", n.className?.toString()?.substringAfterLast('.') ?: "")
                        .put("bounds", JSONArray(listOf(r.left, r.top, r.right, r.bottom)))
                        .put("clickable", n.isClickable)
                        .put("focused", n.isFocused)
                        .put("editable", n.isEditable),
                )
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        lastNodes = nodes
        return JSONObject()
            .put("package", root?.packageName?.toString() ?: JSONObject.NULL)
            .put("nodes", arr)
    }

    // ------------------------------------------------------------ Actions

    private fun focused(): AccessibilityNodeInfo? =
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)

    private fun clickable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = n
        while (cur != null && !cur.isClickable) cur = cur.parent
        return cur
    }

    /** Touches de la télécommande. Les flèches déplacent la sélection comme le D-pad. */
    fun key(k: String): Boolean = when (k.lowercase()) {
        "back", "retour" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home", "accueil" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "settings", "quicksettings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "ok", "center", "enter" -> {
            val f = focused()
            (clickable(f) ?: f)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        }
        "up", "haut" -> move(View.FOCUS_UP, 33 /* GLOBAL_ACTION_DPAD_UP */)
        "down", "bas" -> move(View.FOCUS_DOWN, 34)
        "left", "gauche" -> move(View.FOCUS_LEFT, 35)
        "right", "droite" -> move(View.FOCUS_RIGHT, 36)
        else -> false
    }

    private fun move(direction: Int, globalDpad: Int): Boolean {
        // Android 13+ sait simuler directement le D-pad.
        if (Build.VERSION.SDK_INT >= 33 && performGlobalAction(globalDpad)) return true
        val f = focused()
        val next = f?.focusSearch(direction)
            ?: rootInActiveWindow?.let { firstFocusable(it) }
        return next?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) ?: false
    }

    private fun firstFocusable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isFocusable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) n.getChild(i)?.let { c -> firstFocusable(c)?.let { return it } }
        return null
    }

    /** Clique l'élément n° [index] de la dernière lecture d'écran. */
    fun clickIndex(index: Int): Boolean {
        val n = lastNodes.getOrNull(index) ?: return false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return (clickable(n) ?: n).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Clic à une position de l'écran (en pixels réels). */
    fun tap(x: Int, y: Int): Boolean {
        // 1) l'élément cliquable le plus petit sous le doigt
        val root = rootInActiveWindow
        var best: AccessibilityNodeInfo? = null
        var bestArea = Long.MAX_VALUE
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || !n.isVisibleToUser) return
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (!r.contains(x, y)) return
            if (n.isClickable || n.isFocusable) {
                val area = r.width().toLong() * r.height()
                if (area < bestArea) { best = n; bestArea = area }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        best?.let { node ->
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if ((clickable(node) ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        // 2) sinon un vrai « toucher » à l'écran
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Écrit du texte dans le champ sélectionné, dans n'importe quelle appli. */
    fun setText(text: String): Boolean {
        val target = focused()?.takeIf { it.isEditable } ?: findEditable(rootInActiveWindow) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) findEditable(n.getChild(i))?.let { return it }
        return null
    }

    /** Ouvre une appli installée. */
    fun openApp(pkg: String): Boolean {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: packageManager.getLaunchIntentForPackage(pkg)
            ?: return false
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun apps(): JSONArray {
        val pm = packageManager
        val seen = HashSet<String>()
        val arr = JSONArray()
        listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).forEach { cat ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0).forEach { ri ->
                val pkg = ri.activityInfo.packageName
                if (seen.add(pkg)) arr.put(JSONObject().put("package", pkg).put("name", ri.loadLabel(pm).toString()))
            }
        }
        return arr
    }

    /** Capture de tout l'écran de la box (Android 11+). */
    fun screenshot(): ByteArray? {
        if (Build.VERSION.SDK_INT < 30) return null
        var bytes: ByteArray? = null
        val latch = CountDownLatch(1)
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            executor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        result.hardwareBuffer.close()
                        if (bmp != null) {
                            val scaled = if (bmp.width > 960) Bitmap.createScaledBitmap(bmp, 960, bmp.height * 960 / bmp.width, true) else bmp
                            bytes = ByteArrayOutputStream().use { out ->
                                scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                                out.toByteArray()
                            }
                        }
                    }
                    latch.countDown()
                }

                override fun onFailure(errorCode: Int) = latch.countDown()
            },
        )
        latch.await(5, TimeUnit.SECONDS)
        return bytes
    }

    /** Taille réelle de l'écran (pour convertir un appui sur la capture en position). */
    fun screenSize(): Pair<Int, Int> {
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(m)
        return m.widthPixels to m.heightPixels
    }

    companion object {
        @Volatile var instance: BoxControlService? = null
            private set
    }
}
