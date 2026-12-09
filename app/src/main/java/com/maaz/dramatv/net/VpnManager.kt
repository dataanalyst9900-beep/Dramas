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

    /** Everything except the home network (192.168/16, 172.16/12, 10/8 apart from the VPN's own 10.2/16), so the phone companion keeps working with the VPN on. */
    private const val INTERNET_NOT_LAN = "0.0.0.0/5, 8.0.0.0/7, 10.2.0.0/16, 11.0.0.0/8, 12.0.0.0/6, 16.0.0.0/4, 32.0.0.0/3, 64.0.0.0/2, 128.0.0.0/3, 160.0.0.0/5, 168.0.0.0/6, 172.0.0.0/12, 172.32.0.0/11, 172.64.0.0/10, 172.128.0.0/9, 173.0.0.0/8, 174.0.0.0/7, 176.0.0.0/4, 192.0.0.0/9, 192.128.0.0/11, 192.160.0.0/13, 192.169.0.0/16, 192.170.0.0/15, 192.172.0.0/14, 192.176.0.0/12, 192.192.0.0/10, 193.0.0.0/8, 194.0.0.0/7, 196.0.0.0/6, 200.0.0.0/5, 208.0.0.0/4, 224.0.0.0/3"

    private fun keepLan(conf: String): String =
        Regex("(?im)^(\\s*AllowedIPs\\s*=.*)$").replace(conf) { m ->
            if (m.value.contains("0.0.0.0/0")) m.value.replace("0.0.0.0/0", INTERNET_NOT_LAN) else m.value
        }

    private fun withPerApp(conf0: String, pkg: String): String {
        val conf = keepLan(conf0)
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
                val c = re.replace(conf) { "${it.groupValues[1]}${it.groupValues[2]}:$p" }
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
