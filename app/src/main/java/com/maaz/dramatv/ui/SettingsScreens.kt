package com.maaz.dramatv.ui

import android.app.Activity
import android.content.Context
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.net.AdBlocker
import com.maaz.dramatv.net.SetupServer
import com.maaz.dramatv.net.VpnManager
import kotlinx.coroutines.runBlocking

// ------------------------------------------------------------------ Settings

@Composable
fun SettingsScreen(onVpn: () -> Unit, onPhone: () -> Unit) {
    val apiKey by Repo.apiKey.collectAsState()
    val adOn by Repo.adBlock.collectAsState()
    val domains by Repo.customDomains.collectAsState()
    val blocked by AdBlocker.blocked.collectAsState()
    val vpnState by VpnManager.state.collectAsState()
    val teasersOn by Repo.playTeasers.collectAsState()
    var keyText by remember { mutableStateOf(apiKey) }
    var domText by remember { mutableStateOf(domains) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Txt("Settings", 28, bold = true)

        Section("Ad blocker") {
            Txt(
                "Blocks third-party ad networks and trackers for everything this app loads. " +
                    "YouTube's own in-video ads come from the YouTube player itself and are not removed " +
                    "(that would break YouTube's terms). Use the Skip Ad button in the player for skippable ones.",
                15, C.sub,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton(if (adOn) "Ad blocker: ON" else "Ad blocker: OFF", { Repo.setAdBlock(!adOn) }, primary = adOn)
                Txt("$blocked requests blocked this session", 15, C.sub)
            }
            OutlinedTextField(
                value = domText,
                onValueChange = { domText = it },
                minLines = 2,
                placeholder = { Txt("Extra domains to block, one per line", 15, C.sub) },
                modifier = Modifier.fillMaxWidth(),
            )
            TvButton("Save block list", { Repo.setCustomDomains(domText) })
            Txt(
                "Optional, whole-TV blocking: in Android TV Settings > Network > Private DNS, enter dns.adguard-dns.com " +
                    "(free AdGuard DNS). It filters ads and trackers in other apps too.",
                14, C.sub,
            )
        }

        Section("VPN") {
            Txt("Unblock dramas that are geo-restricted. Status: $vpnState", 15, C.sub)
            TvButton("Open VPN settings", onVpn, primary = true)
        }

        Section("YouTube API key (optional, free)") {
            Txt(
                "Without a key, each channel only shows its latest ~15 uploads. With a free key the app loads " +
                    "the whole back catalogue (every episode). Create one at console.cloud.google.com: " +
                    "enable \"YouTube Data API v3\" and create an API key.",
                15, C.sub,
            )
            OutlinedTextField(
                value = keyText,
                onValueChange = { keyText = it },
                singleLine = true,
                placeholder = { Txt("AIza...", 15, C.sub) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Save key", { Repo.setApiKey(keyText) })
                TvButton("Type it on my phone instead", onPhone)
            }
        }

        Section("Library") {
            Txt(
                "When a channel uploads a teaser such as \"Episode 13 Teaser\", it is kept out of the episode list and " +
                    "played automatically right after Episode 12 finishes.",
                15, C.sub,
            )
            TvButton(if (teasersOn) "Play next-episode teasers: ON" else "Play next-episode teasers: OFF", { Repo.setPlayTeasers(!teasersOn) }, primary = teasersOn)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Refresh all channels", { Repo.refreshAll() })
                TvButton("Clear watch history", { Repo.clearHistory() })
            }
        }
    }
}

// ------------------------------------------------------------------ VPN

private val knownVpnApps = listOf(
    "Proton VPN (free plan)" to "com.protonvpn.android",
    "Windscribe (free 10 GB/month)" to "com.windscribe.vpn",
    "NordVPN" to "com.nordvpn.android",
    "Surfshark" to "com.surfshark.vpnclient.android",
    "Hotspot Shield" to "hotspotshield.android.vpn",
)

@Composable
fun VpnScreen(onPhone: () -> Unit) {
    val ctx = LocalContext.current
    val conf by Repo.vpnConfig.collectAsState()
    val perApp by Repo.vpnPerApp.collectAsState()
    val state by VpnManager.state.collectAsState()
    val endpoint = VpnManager.endpoint(conf)
    val installed = remember { knownVpnApps.filter { launchIntent(ctx, it.second) != null } }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) VpnManager.connect(ctx, conf, perApp)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Txt("VPN", 28, bold = true)

        Section("Built-in WireGuard VPN") {
            Txt("Status: $state", 20, if (state == "Connected") C.accent else C.text, true)
            Txt(
                if (endpoint != null) "Config saved. Server: $endpoint" else "No config yet. Import a WireGuard .conf from a VPN provider.",
                15, C.sub,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    "Connect",
                    {
                        if (conf.isBlank()) return@TvButton
                        val i = VpnService.prepare(ctx)
                        if (i != null) launcher.launch(i) else VpnManager.connect(ctx, conf, perApp)
                    },
                    primary = true,
                )
                TvButton("Disconnect", { VpnManager.disconnect() })
                TvButton("Import config from phone", onPhone)
            }
            TvButton(
                if (perApp) "Only route DramaTV through VPN: ON (recommended)" else "Route the whole TV through VPN",
                { Repo.setVpnPerApp(!perApp) },
            )
            if (conf.isNotBlank()) TvButton("Delete saved config", { VpnManager.disconnect(); Repo.setVpnConfig("") })
        }

        Section("Where to get a free WireGuard config") {
            Txt(
                "1. On your phone or PC, sign in to a provider that offers a free plan with WireGuard configs " +
                    "(Proton VPN's free servers are one example; check their site for the current free locations).",
                15, C.sub,
            )
            Txt("2. Download a WireGuard .conf for a server in the country where the drama is available.", 15, C.sub)
            Txt("3. Choose \"Import config from phone\", open the shown link on your phone and paste the config.", 15, C.sub)
            Txt("Free plans are slow and limited; a real VPN subscription works the same way.", 15, C.sub)
        }

        Section("Or use a VPN app installed on this TV") {
            if (installed.isEmpty()) {
                Txt(
                    "No VPN app found. Install one from the Play Store on your TV (Proton VPN and Windscribe both have free plans " +
                        "and Android TV apps). Turn it on, then come back and play.",
                    15, C.sub,
                )
            } else {
                installed.forEach { (name, pkg) ->
                    TvButton("Open $name", { launchIntent(ctx, pkg)?.let { ctx.startActivity(it) } })
                }
            }
        }
    }
}

private fun launchIntent(ctx: Context, pkg: String) =
    ctx.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: ctx.packageManager.getLaunchIntentForPackage(pkg)

// ------------------------------------------------------------------ Add from phone

@Composable
fun PhoneScreen() {
    val pin = remember { (1000..9999).random().toString() }
    var ip by remember { mutableStateOf<String?>(null) }
    val log = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        ip = SetupServer.localIp()
        val h = Handler(Looper.getMainLooper())
        fun note(m: String): String { h.post { log.add(0, m) }; return m }
        val server = SetupServer(
            port = 8765,
            pin = pin,
            onChannel = { v -> note(try { runBlocking { Repo.addChannel(v) } } catch (e: Exception) { "Couldn't add: ${e.message}" }) },
            onKey = { v -> Repo.setApiKey(v); note("API key saved") },
            onVpn = { v ->
                val err = VpnManager.validate(v)
                if (err == null) { Repo.setVpnConfig(v); note("VPN config saved - open VPN settings on the TV and press Connect") }
                else note("That config isn't valid: $err")
            },
            onDomains = { v -> Repo.setCustomDomains(v); note("Block list saved") },
        )
        server.start()
        onDispose { server.stop() }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Txt("Add from your phone", 28, bold = true)
        Txt("Your phone must be on the same Wi-Fi as this TV. Open this address in your phone's browser:", 17, C.sub)
        Txt(if (ip != null) "http://$ip:8765/$pin" else "Couldn't read the TV's Wi-Fi address - check the network connection.", 34, C.accent, true)
        Txt("There you can add channels, paste your API key and import a VPN config using your phone's keyboard.", 16, C.sub)
        Txt("Activity", 20, bold = true, modifier = Modifier.padding(top = 10.dp))
        log.take(8).forEach { Txt(it, 15) }
    }
}
