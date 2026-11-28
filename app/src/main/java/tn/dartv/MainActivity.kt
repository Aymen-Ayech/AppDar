package tn.dartv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import tn.dartv.remote.RemoteHub
import tn.dartv.ui.DarTvApp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DarTvApp(vm) }
    }

    override fun onStart() {
        super.onStart()
        RemoteHub.activityStarted(this, vm)
        vm.boxControlEnabled = RemoteHub.box != null
        vm.checkUpdateIfStale()
    }

    override fun onStop() {
        RemoteHub.activityStopped()
        super.onStop()
    }
}
