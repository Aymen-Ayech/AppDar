package tn.dartv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import tn.dartv.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Mise à jour intégrée : vérifie la dernière version publiée sur GitHub, la télécharge et l'installe. */
class Updater(private val context: Context) {

    data class Remote(val code: Int, val name: String)

    val installedCode: Long
        get() {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        }

    val installedName: String
        get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", XtreamApi.USER_AGENT)
        }

    /** Version publiée, ou null si introuvable. */
    fun fetchRemote(): Remote? {
        val c = open(BuildConfig.UPDATE_BASE + "version.txt")
        try {
            if (c.responseCode !in 200..299) return null
            val parts = c.inputStream.bufferedReader().use { it.readText() }.trim().split(Regex("\\s+"))
            val code = parts.getOrNull(0)?.toIntOrNull() ?: return null
            return Remote(code, parts.getOrNull(1) ?: "1.0.$code")
        } finally {
            c.disconnect()
        }
    }

    /** Télécharge l'APK dans le cache de l'appli. */
    fun download(onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "DarTV.apk")
        val c = open(BuildConfig.UPDATE_BASE + "DarTV.apk")
        try {
            if (c.responseCode !in 200..299) throw XtreamException("Téléchargement impossible (${c.responseCode})")
            val total = c.contentLengthLong
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return out
    }

    /** Android doit autoriser DarTV à installer des applis (demandé une seule fois). */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
