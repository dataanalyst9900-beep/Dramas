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
 * In "only this app" mode just DramaTV's traffic uses the tunnel; the rest of the TV is untouched.
 */
object VpnManager {
    val state = MutableStateFlow("Disconnected")
    private var backend: GoBackend? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "dramatv"
        override fun onStateChange(newState: Tunnel.State) {
            state.value = if (newState == Tunnel.State.UP) "Connected" else "Disconnected"
        }
    }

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
        Repo.scope.launch {
            try {
                state.value = "Connecting..."
                val text = if (perApp) withPerApp(conf, appCtx.packageName) else conf
                val cfg = Config.parse(ByteArrayInputStream(text.toByteArray()))
                val b = backend ?: GoBackend(appCtx).also { backend = it }
                b.setState(tunnel, Tunnel.State.UP, cfg)
            } catch (e: Exception) {
                state.value = "Failed: ${e.message}"
            }
        }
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
