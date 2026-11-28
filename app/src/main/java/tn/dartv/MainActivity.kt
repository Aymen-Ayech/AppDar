package tn.dartv

import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import tn.dartv.data.DiagLog
import tn.dartv.remote.RemoteBridge
import tn.dartv.remote.RemoteServer
import tn.dartv.ui.DarTvApp
import java.net.Inet4Address

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var remote: RemoteServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DarTvApp(vm) }
    }

    /** La télécommande web n'est active que lorsque DarTV est à l'écran. */
    override fun onStart() {
        super.onStart()
        val server = RemoteServer(RemoteBridge(this, vm))
        val port = server.start()
        remote = server
        val ip = localIp()
        vm.remoteUrl = if (port > 0 && ip != null) "http://$ip:$port" else null
        if (port == 0) DiagLog.error("Télécommande web : aucun port libre")
    }

    override fun onStop() {
        remote?.stop()
        remote = null
        vm.remoteUrl = null
        super.onStop()
    }

    private fun localIp(): String? = runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.getLinkProperties(cm.activeNetwork)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()
}
