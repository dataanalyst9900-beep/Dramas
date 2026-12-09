package com.maaz.dramatv.net

import android.content.Context
import com.maaz.dramatv.data.Repo
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

/**
 * Built-in WireGuard VPN. You import a WireGuard .conf from any provider that gives free
 * configs (Proton VPN free servers, for example) and this app connects through it.
 * In "only this app" mode just MyTV's traffic uses the tunnel; the rest of the TV is untouched.
 */
object VpnManager {
    val state = MutableStateFlow("Disconnected")
    private var backend: GoBackend? = null

    /** True when the app itself switched the VPN on for a channel (so it also switches it off afterwards). */
    @Volatile var autoConnected = false

    /** Where the internet sees this app coming from right now, e.g. "NL  203.0.113.5" (empty = unknown). */
    val exit = MutableStateFlow("")
    /** Two-letter country of [exit], e.g. "NL". */
    @Volatile var exitCountry = ""

    /** Asks Cloudflare which country/IP the app's traffic leaves from. Returns "CC  ip", or null when nothing got through. */
    suspend fun probe(): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val c = java.net.URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 7000
            c.readTimeout = 7000
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val loc = Regex("(?m)^loc=(\\w+)").find(body)?.groupValues?.get(1) ?: return@withContext null
            val ip = Regex("(?m)^ip=(\\S+)").find(body)?.groupValues?.get(1) ?: ""
            exitCountry = loc
            "$loc  $ip".also { exit.value = it }
        } catch (e: Exception) {
            null
        }
    }

    /** "sent 1.2 KB, received 0 B" for the tunnel: received = 0 means the server never answered (handshake failed). */
    fun traffic(): String = try {
        val st = backend?.getStatistics(tunnel)
        if (st == null) "no tunnel" else "sent ${st.totalTx()} B, received ${st.totalRx()} B"
    } catch (e: Throwable) { "unknown" }

    fun receivedBytes(): Long = try { backend?.getStatistics(tunnel)?.totalRx() ?: 0L } catch (e: Throwable) { 0L }

    /** The country the TV's normal (non-VPN) connection leaves from, so a VPN that exits in the same country can be spotted. */
    suspend fun homeCountry(ctx: Context): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            val net = cm.allNetworks.firstOrNull { n ->
                val c = cm.getNetworkCapabilities(n)
                c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
            } ?: return@withContext null
            val c = net.openConnection(java.net.URL("https://www.cloudflare.com/cdn-cgi/trace")) as java.net.HttpURLConnection
            c.connectTimeout = 7000
            c.readTimeout = 7000
            val body = c.inputStream.bufferedReader().use { it.readText() }
            Regex("(?m)^loc=(\\w+)").find(body)?.groupValues?.get(1)
        } catch (e: Exception) {
            null
        }
    }

    /** After "Connected": keeps testing until real data flows through the tunnel (the handshake can lag behind the status). */
    suspend fun waitForTraffic(timeoutMs: Long): String? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            probe()?.let { return it }
            kotlinx.coroutines.delay(1000)
        }
        return null
    }

    /** Waits until connected (true) or failed / timed out (false). */
    suspend fun awaitConnected(timeoutMs: Long): Boolean {
        var waited = 0L
        while (waited < timeoutMs) {
            val s = state.value
            if (s == "Connected") return true
            if (s.startsWith("Failed")) return false
            kotlinx.coroutines.delay(300)
            waited += 300
        }
        return state.value == "Connected"
    }

    private val tunnel = object : Tunnel {
        override fun getName(): String = "mytv"
        override fun onStateChange(newState: Tunnel.State) {
            state.value = if (newState == Tunnel.State.UP) "Connected" else "Disconnected"
            if (newState != Tunnel.State.UP) { exit.value = ""; exitCountry = "" }
        }
    }

    /** True when any VPN is already active on the device (for example a VPN app you started yourself). */
    fun systemVpnActive(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    } catch (e: Exception) { false }

    fun endpoint(conf: String): String? =
        Regex("(?im)^\\s*Endpoint\\s*=\\s*(.+)$").find(conf)?.groupValues?.get(1)?.trim()

    private fun withPerApp(conf: String, pkg: String): String {
        if (Regex("(?im)^\\s*IncludedApplications\\s*=").containsMatchIn(conf)) return conf
        return conf.replaceFirst(Regex("(?im)^\\s*\\[Interface\\]\\s*$"), "[Interface]\nIncludedApplications = $pkg")
    }

    /** Returns an error message, or null if the config parses. */
    fun validate(conf: String): String? = try {
        Config.parse(ByteArrayInputStream(conf.toByteArray()))
        null
    } catch (e: Exception) {
        e.message ?: "Invalid WireGuard config"
    }

    fun connect(ctx: Context, conf: String, perApp: Boolean) {
        val appCtx = ctx.applicationContext
        state.value = "Connecting..."
        Repo.scope.launch {
            try {
                val text = if (perApp) withPerApp(conf, appCtx.packageName) else conf
                val cfg = Config.parse(ByteArrayInputStream(text.toByteArray()))
                val b = backend ?: GoBackend(appCtx).also { backend = it }
                b.setState(tunnel, Tunnel.State.UP, cfg)
            } catch (e: Exception) {
                state.value = "Failed: ${e.message}"
            }
        }
    }

    /**
     * Some providers' servers answer only on certain UDP ports, and some internet providers block 51820 (WireGuard's default).
     * Tries the common ports one by one with the saved server; returns the config of the first port that really carries
     * data, or null when none does (then the provider blocks WireGuard or the server is dead).
     */
    suspend fun findWorkingPort(ctx: Context, conf: String, perApp: Boolean, progress: (String) -> Unit): String? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val re = Regex("(?im)^(\\s*Endpoint\\s*=\\s*)(.+):(\\d+)\\s*$")
            val m = re.find(conf) ?: return@withContext null
            val ports = (listOf(m.groupValues[3]) + listOf("51820", "443", "4500", "500", "1224", "88")).distinct()
            for ((n, p) in ports.withIndex()) {
                progress("Trying UDP port $p  (${n + 1}/${ports.size})...")
                val c = conf.replaceFirst(re) { "${it.groupValues[1]}${it.groupValues[2]}:$p" }
                try { backend?.setState(tunnel, Tunnel.State.DOWN, null) } catch (e: Throwable) { }
                connect(ctx, c, perApp)
                if (!awaitConnected(8000)) continue
                if (waitForTraffic(9000) != null) return@withContext c
            }
            try { backend?.setState(tunnel, Tunnel.State.DOWN, null); state.value = "Disconnected" } catch (e: Throwable) { }
            null
        }

    fun disconnect() {
        Repo.scope.launch {
            try {
                backend?.setState(tunnel, Tunnel.State.DOWN, null)
                state.value = "Disconnected"
            } catch (e: Exception) {
                state.value = "Failed: ${e.message}"
            }
        }
    }
}
