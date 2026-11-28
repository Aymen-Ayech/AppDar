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
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(applicationContext)
                .memoryCache { coil.memory.MemoryCache.Builder(applicationContext).maxSizePercent(0.15).build() }
                .diskCache {
                    coil.disk.DiskCache.Builder()
                        .directory(cacheDir.resolve("logos"))
                        .maxSizeBytes(64L * 1024 * 1024)
                        .build()
                }
                .allowRgb565(true)
                .crossfade(false)
                .respectCacheHeaders(false)
                .build(),
        )
        setContent { DarTvApp(vm) }
    }

    override fun onStart() {
        super.onStart()
        RemoteHub.activityStarted(this, vm)
        vm.boxControlEnabled = RemoteHub.box != null
        vm.checkUpdateIfStale()
    }

    override fun onStop() {
        RemoteHub.activityStopped(this)
        super.onStop()
    }
}
