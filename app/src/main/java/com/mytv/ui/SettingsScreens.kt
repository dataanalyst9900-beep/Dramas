package com.mytv.ui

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
import com.mytv.data.Repo
import com.mytv.net.AdBlocker
import com.mytv.net.Remote
import com.mytv.net.RemoteHost
import com.mytv.net.VpnManager
import kotlinx.coroutines.launch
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Txt("Settings", 32, bold = true)
        var tab by remember { mutableStateOf("General") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("General", "Network", "Content", "Phone").forEach { Chip(it, tab == it) { tab = it } }
        }

        if (tab == "General") UpdateSection()
        if (tab == "General") {
            val actx = androidx.compose.ui.platform.LocalContext.current
            var dnsOn by remember { mutableStateOf(com.mytv.net.AdGuard.isOn(actx)) }
            val can = com.mytv.net.AdGuard.canWrite(actx)
            Section("Ad blocking (AdGuard DNS)") {
                Txt(
                    if (dnsOn) "On - ads and trackers are blocked for every app on this TV." else if (can) "Off." else "Needs a one-time permission. Run this once from your computer, then reopen the app:",
                    16, C.sub,
                )
                if (!can) Txt(com.mytv.net.AdGuard.GRANT, 15)
                if (can) TvButton(if (dnsOn) "Turn off" else "Turn on", {
                    val want = !dnsOn
                    actx.getSharedPreferences("dramatv", android.content.Context.MODE_PRIVATE).edit().putBoolean("adguardAuto", want).apply()
                    if (com.mytv.net.AdGuard.set(actx, want)) dnsOn = want
                })
            }
        }

        if (tab == "General") {
            val sctx = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var signed by remember { mutableStateOf(com.mytv.net.YtAuth.signedIn()) }
            var shown by remember { mutableStateOf<com.mytv.net.YtAuth.Code?>(null) }
            var msg by remember { mutableStateOf("") }
            Section("Playback status") { Txt("Bot-check token: " + com.mytv.net.PoToken.note + (com.mytv.net.Extractor.lastResolveNote.takeIf { it.isNotEmpty() }?.let { "\n$it" } ?: "") + (com.mytv.net.Extractor.lastPlayNote.takeIf { it.isNotEmpty() }?.let { "\nLast playback problem: $it" } ?: ""), 15, C.sub) }
            Section("YouTube sign-in (fixes \"prove you're not a bot\")") {
                Txt(
                    if (signed) "Signed in. Videos that YouTube blocks as bot traffic now play through your account (360p)."
                    else shown?.let { "On your phone or PC open  ${it.url}  and enter the code  ${it.userCode}" }
                        ?: "Not signed in. A free Google account is enough; the sign-in stays on this TV.",
                    16, C.sub,
                )
                if (msg.isNotEmpty()) Txt(msg, 15, C.sub)
                if (signed) TvButton("Sign out", { com.mytv.net.YtAuth.signOut(); signed = false; shown = null })
                else if (shown == null) TvButton("Sign in", {
                    msg = "Getting a code..."
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            val c = com.mytv.net.YtAuth.begin()
                            shown = c; msg = ""
                            val end = System.currentTimeMillis() + c.expiresIn * 1000L
                            while (System.currentTimeMillis() < end && !signed) {
                                kotlinx.coroutines.delay(c.interval * 1000L)
                                if (com.mytv.net.YtAuth.poll(c)) signed = true
                            }
                            if (!signed) msg = "The code expired. Try again."
                        } catch (e: Exception) { msg = e.message ?: "Sign-in failed" }
                        shown = null
                    }
                })
            }
        }

        if (tab == "General") {
            val sc by Repo.uiScale.collectAsState()
            Section("Screen size") {
                Txt("Smaller shows more on screen at once; larger is easier to read from far away.", 15, C.sub)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Large" to 1.0f, "Medium" to 0.85f, "Compact" to 0.75f, "Extra compact" to 0.65f).forEach { (n, v) ->
                        Chip(n, kotlin.math.abs(sc - v) < 0.02f) { Repo.setUiScale(v) }
                    }
                }
            }
        }

        if (tab == "General") {
            val crash = remember { try { java.io.File(Repo.filesPath(), "last_crash.txt").takeIf { it.exists() }?.readText() } catch (e: Exception) { null } }
            if (crash != null) Section("Last crash report") { Txt(crash.lines().take(12).joinToString("\n") { it.take(140) }, 12, C.sub) }
        }
        if (tab == "General") Section("Library") {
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

        if (tab == "Phone") Section("Phone companion") {
            Txt("Add channels or paste an API key from your phone, and control playback.", 15, C.sub)
            TvButton("Open phone companion", onPhone, primary = true)
        }

        if (tab == "Network") Section("Ad blocker") {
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
            TvField(
                value = domText,
                onValueChange = { domText = it },
                singleLine = false,
                minLines = 2,
                placeholder = "Extra domains to block, one per line",
                modifier = Modifier.fillMaxWidth(),
                )
            TvButton("Save block list", { Repo.setCustomDomains(domText) })
            Txt(
                "Optional, whole-TV blocking: in Android TV Settings > Network > Private DNS, enter dns.adguard-dns.com " +
                    "(free AdGuard DNS). It filters ads and trackers in other apps too.",
                14, C.sub,
            )
        }

        if (tab == "General") Section("Channels") {
            Txt("Add, remove, rename and reorder channels, or add by typing on your phone.", 15, C.sub)
            TvButton("Manage channels", onVpn, primary = true)
        }
        if (tab == "Network" && false) Section("") {
        }

        if (tab == "Content") Section("YouTube API key (optional, free)") {
            Txt(
                "Without a key, each channel only shows its latest ~15 uploads. With a free key the app loads " +
                    "the whole back catalogue (every episode). Create one at console.cloud.google.com: " +
                    "enable \"YouTube Data API v3\" and create an API key.",
                15, C.sub,
            )
            TvField(
                value = keyText,
                onValueChange = { keyText = it },
                placeholder = "AIza...",
                modifier = Modifier.fillMaxWidth(),
                )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Save key", { Repo.setApiKey(keyText) })
                TvButton("Type it on my phone instead", onPhone)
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
    var warpMsg by remember { mutableStateOf("") }
    var testMsg by remember { mutableStateOf("") }
    val exit by VpnManager.exit.collectAsState()
    val warpScope = androidx.compose.runtime.rememberCoroutineScope()
    val installed = remember { knownVpnApps.filter { launchIntent(ctx, it.second) != null } }

    var portMsg by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) VpnManager.connect(ctx, conf, perApp)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Txt("VPN", 28, bold = true)

        val proxy by Repo.proxy.collectAsState()
        var pxMsg by remember { mutableStateOf("") }
        Section("Proxy (works when the VPN does not)") {
            Txt(
                "Use this if WireGuard shows 0 bytes: a SOCKS5 or HTTP proxy runs over normal TCP, which internet providers rarely block. " +
                    "Enter it like socks5://host:port or http://host:port (a paid proxy / your own server in the UAE, UK or US). Leave empty to turn off.",
                15, C.sub,
            )
            TvField(proxy, { Repo.setProxy(it) }, "socks5://host:port")
            TvButton("Test proxy", {
                pxMsg = "Testing..."
                warpScope.launch(kotlinx.coroutines.Dispatchers.IO) { pxMsg = com.mytv.net.ProxyManager.test() }
            })
            if (pxMsg.isNotBlank()) Txt(pxMsg, 16, C.text)
        }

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
                "Test connection (which country do I appear from?)",
                {
                    testMsg = "Testing..."
                    warpScope.launch {
                        val r = VpnManager.probe()
                        val home = VpnManager.homeCountry(ctx)
                        testMsg = if (r == null) "Nothing got through (" + VpnManager.traffic() + "). Received 0 B means the server never answered: " +
                            "your provider may block WireGuard, or the server/config is dead - try a hotspot or a new config."
                        else "MyTV currently appears from: $r" + (home?.let { "   (your normal connection: $it)" } ?: "") +
                            (if (home != null && home == VpnManager.exitCountry) "\nThis is the SAME country, so this VPN will not unblock anything. Use a config for another country." else "")
                    }
                },
            )
            TvButton(
                "Find a working port (fixes \"connected but 0 bytes\")",
                {
                    if (conf.isBlank()) { portMsg = "Import a config first."; return@TvButton }
                    if (VpnService.prepare(ctx) != null) { portMsg = "Press Connect once and allow the VPN permission, then try again."; return@TvButton }
                    portMsg = "Starting..."
                    warpScope.launch {
                        val c = VpnManager.findWorkingPort(ctx, conf, perApp) { portMsg = it }
                        if (c != null) {
                            Repo.setVpnConfig(c)
                            portMsg = "Working! Server ${VpnManager.endpoint(c)} answers - saved and connected."
                        } else {
                            portMsg = "No port answered. Your internet provider is probably blocking WireGuard, or this server is dead. " +
                                "Try: (1) the TV on your phone's hotspot, (2) a different server/country config, (3) the Proton VPN app on the TV with Stealth."
                        }
                    }
                },
            )
            if (portMsg.isNotBlank()) Txt(portMsg, 16, C.text)
            if (testMsg.isNotBlank()) Txt(testMsg, 16, C.text)
            else if (exit.isNotBlank()) Txt("Appearing from: $exit", 15, C.green)
            TvButton(
                if (perApp) "Only route MyTV through VPN: ON (recommended)" else "Route the whole TV through VPN",
                { Repo.setVpnPerApp(!perApp) },
            )
            TvButton(
                "Get free Cloudflare WARP config",
                {
                    warpMsg = "Registering with Cloudflare..."
                    warpScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        warpMsg = try {
                            val c = com.mytv.net.Warp.createConfig()
                            val bad = VpnManager.validate(c)
                            if (bad != null) "Got a config but it isn't valid: $bad" else { Repo.setVpnConfig(c); "Saved. Press Connect." }
                        } catch (e: Exception) {
                            "Couldn't get a WARP config: ${e.message}"
                        }
                    }
                },
            )
            if (warpMsg.isNotBlank()) Txt(warpMsg, 15, C.text)
            Txt("WARP is free and needs no account, but it exits in your own country, so it won't unlock videos blocked by country.", 13, C.sub)
            if (conf.isNotBlank()) TvButton("Delete saved config", { VpnManager.disconnect(); Repo.setVpnConfig("") })
        }

        Section("Where to get a free WireGuard config") {
            Txt(
                "1. On your phone or PC, sign in to a provider that offers a free plan with WireGuard configs " +
                    "(Proton VPN's free servers are one example; check their site for the current free locations).",
                15, C.sub,
            )
            Txt(
                "2. Download a WireGuard .conf for a server in a DIFFERENT country than your own (for Proton free: USA, Netherlands or Japan). " +
                    "A server in your own country unblocks nothing. Use \"Test connection\" above to confirm the country.",
                15, C.sub,
            )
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

// ------------------------------------------------------------------ Phone companion

@Composable
fun PhoneScreen() {
    val ip = remember { RemoteHost.localIp() }
    var pin by remember { mutableStateOf(Repo.pin) }
    val log by Remote.log.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Txt("Phone companion", 28, bold = true)
        Txt(
            "Install MyTV Remote on your phone (MyTVRemote.apk, from the same GitHub release). " +
                "It finds this TV on your Wi-Fi by itself; you only type this PIN once:",
            17, C.sub,
        )
        Txt("PIN  $pin", 44, C.accent, true)
        Txt(if (ip != null) "TV address: $ip" else "Couldn't read the TV's Wi-Fi address - check the network connection.", 20)
        Txt(
            "No app? Open http://$ip:8765/$pin in any phone browser to add channels or an API key.",
            16, C.sub,
        )
        TvButton("Generate a new PIN", { Repo.resetPin(); pin = Repo.pin })
        Txt("Recent activity", 20, bold = true, modifier = Modifier.padding(top = 10.dp))
        log.take(8).forEach { Txt(it, 15) }
    }
}
