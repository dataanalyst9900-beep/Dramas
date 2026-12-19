package com.mytv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from the GitHub release "latest" (the same one the build workflow publishes).
 * Every build has a higher build number; if the release is newer than the installed app, it is
 * downloaded and Android's installer opens. The repository must be public for this to work.
 */
object Updater {
    private const val REPO = "dataanalyst9900-beep/Dramas"
    private const val ASSET = "MyTV.apk"

    data class Info(val build: Int, val url: String, val name: String = "")

    val available = MutableStateFlow<Info?>(null)
    /** 0..100 while the APK downloads (-1 = size unknown); null when idle. Drives the full-screen download page. */
    val progress = MutableStateFlow<Int?>(null)
    val state = MutableStateFlow("")

    private fun installedName(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    /** The public version number (like 1.0) of the newest release; empty if unknown. */
    private fun latestName(ctx: Context): String = try {
        val n = open(ctx, "https://github.com/$REPO/releases/download/latest/name.txt")
        n.setRequestProperty("Accept", "*/*")
        if (n.responseCode == 200) n.inputStream.bufferedReader().use { it.readText() }.trim().take(12) else ""
    } catch (e: Exception) { "" }

    @Suppress("DEPRECATION")
    private fun installedBuild(ctx: Context): Long {
        val i = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()
    }

    /** Update traffic never goes through the VPN: use the normal Wi-Fi/Ethernet network directly. */
    @Suppress("DEPRECATION")
    private fun plainNetwork(ctx: Context): android.net.Network? = try {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.firstOrNull { n ->
            val c = cm.getNetworkCapabilities(n)
            c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
        }
    } catch (e: Exception) { null }

    private fun open(ctx: Context, url: String): HttpURLConnection {
        val u = URL(url)
        val c = (plainNetwork(ctx)?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "MyTV-updater")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return c
    }

    /** Looks for a newer build. Returns the new build number or null. */
    suspend fun check(ctx: Context): Info? = withContext(Dispatchers.IO) {
        try {
            state.value = "Checking for updates..."
            // first the plain download address: unlike api.github.com it has no per-address request limit (that limit is what gave HTTP 403)
            try {
                val v = open(ctx, "https://github.com/$REPO/releases/download/latest/version.txt")
                v.setRequestProperty("Accept", "*/*")
                if (v.responseCode == 200) {
                    val build = v.inputStream.bufferedReader().use { it.readText() }.trim().toIntOrNull()
                    if (build != null) {
                        return@withContext if (build > installedBuild(ctx)) {
                            val nm = latestName(ctx)
                            val info = Info(build, "https://github.com/$REPO/releases/download/latest/$ASSET", nm)
                            available.value = info
                            state.value = "Update available" + (if (nm.isNotEmpty()) ": version $nm (you have ${installedName(ctx)})" else ".")
                            info
                        } else {
                            available.value = null
                            state.value = "You have the latest version (${installedName(ctx)})"
                            null
                        }
                    }
                }
            } catch (e: Exception) { }
            val c = open(ctx, "https://api.github.com/repos/$REPO/releases/tags/latest")
            if (c.responseCode == 404) {
                state.value = "Update check failed: release not visible (the GitHub repository must be public)."
                return@withContext null
            }
            if (c.responseCode >= 400) {
                state.value = "Update check failed (HTTP ${c.responseCode})" + if (c.responseCode == 403) ": GitHub's request limit for this internet connection - try again later." else "."
                return@withContext null
            }
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val build = Regex("(?i)build\\s*(\\d+)").find(j.optString("name"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val assets = j.optJSONArray("assets")
            var url = ""
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == ASSET) url = a.optString("browser_download_url")
            }
            if (build > installedBuild(ctx) && url.isNotBlank()) {
                val info = Info(build, url)
                available.value = info
                state.value = "Update available."
                info
            } else {
                available.value = null
                state.value = "You have the latest version (${installedName(ctx)})"
                null
            }
        } catch (e: Exception) {
            state.value = "Update check failed: ${e.message}"
            null
        }
    }

    /** Downloads the new APK and opens Android's installer. */
    suspend fun install(ctx: Context) {
        val info = available.value ?: check(ctx) ?: return
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            state.value = "Allow \"Install unknown apps\" for this app, then press Update again."
            try {
                app.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) { }
            return
        }
        progress.value = -1
        val file = withContext(Dispatchers.IO) {
            try {
                var url = info.url
                var c = open(app, url)
                c.instanceFollowRedirects = true
                if (c.responseCode >= 400) { state.value = "Download failed (HTTP ${c.responseCode})"; return@withContext null }
                val total = c.contentLength.toLong()
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val f = File(dir, "update.apk")
                var done = 0L
                var lastPct = -1
                c.inputStream.use { ins ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct) { lastPct = pct; progress.value = pct; state.value = "Downloading update... $pct%" }
                            }
                        }
                    }
                }
                f
            } catch (e: Exception) {
                state.value = "Download failed: ${e.message}"
                null
            }
        }
        progress.value = null
        if (file == null) return
        try {
            val uri = FileProvider.getUriForFile(app, app.packageName + ".updates", file)
            app.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            state.value = "Installer opened - confirm the install."
        } catch (e: Exception) {
            state.value = "Couldn't open the installer: ${e.message}"
        }
    }
}
