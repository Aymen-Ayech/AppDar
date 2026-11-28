package tn.dartv.remote

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import tn.dartv.AppViewModel
import tn.dartv.MainActivity
import tn.dartv.data.DiagLog
import tn.dartv.data.Prefs
import java.lang.ref.WeakReference
import java.net.Inet4Address

/**
 * Point central de la télécommande web : le serveur tourne tant que DarTV est à l'écran
 * OU que le contrôle de la box (accessibilité) est activé.
 */
object RemoteHub {
    private var appContext: Context? = null
    private var activityRef: WeakReference<MainActivity>? = null
    @Volatile var vm: AppViewModel? = null
        private set
    private var server: RemoteServer? = null
    @Volatile var port = 0
        private set
    private val main = Handler(Looper.getMainLooper())

    val activity: MainActivity? get() = activityRef?.get()
    val box: BoxControlService? get() = BoxControlService.instance

    fun prefs(): Prefs? = appContext?.let { Prefs(it) }

    @Synchronized fun activityStarted(a: MainActivity, model: AppViewModel) {
        appContext = a.applicationContext
        activityRef = WeakReference(a)
        vm = model
        ensure()
    }

    /**
     * N'efface la référence que si c'est bien l'écran actuel qui s'arrête : quand la box
     * relance DarTV (sortie de veille, appli rouverte), le nouvel écran démarre AVANT que
     * l'ancien ne s'arrête, et l'ancien effaçait alors le nouveau — la télécommande
     * croyait DarTV fermée alors qu'elle était affichée.
     */
    @Synchronized fun activityStopped(a: MainActivity) {
        if (activityRef?.get() !== a) return
        activityRef = null
        ensure()
        vm = null
    }

    fun onServiceChanged() {
        BoxControlService.instance?.let { appContext = it.applicationContext }
        ensure()
    }

    @Synchronized private fun ensure() {
        val ctx = appContext ?: return
        val needed = activity != null || box != null
        if (needed && server == null) {
            val s = RemoteServer(RemoteBridge(ctx))
            port = s.start()
            server = s
            if (port == 0) main.post { DiagLog.error("Télécommande web : aucun port libre") }
        } else if (!needed && server != null) {
            server?.stop()
            server = null
            port = 0
        }
        val url = url(ctx)
        main.post { vm?.remoteUrl = url }
    }

    fun url(ctx: Context): String? {
        if (port == 0) return null
        val ip = runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.getLinkProperties(cm.activeNetwork)?.linkAddresses
                ?.map { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull() ?: return null
        return "http://$ip:$port"
    }
}
