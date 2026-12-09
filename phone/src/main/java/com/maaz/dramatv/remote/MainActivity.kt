package com.maaz.dramatv.remote

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // talk to the TV over Wi-Fi even if mobile data is also on (otherwise Android may send LAN requests nowhere)
        try {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            cm.allNetworks.firstOrNull {
                cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
            }?.let { cm.bindProcessToNetwork(it) }
        } catch (e: Exception) { }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE11D48), background = Color(0xFF0B0B10), surface = Color(0xFF0B0B10))) {
                Surface(Modifier.fillMaxSize()) { RemoteApp() }
            }
        }
    }
}

@Composable
fun RemoteApp() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("remote", Context.MODE_PRIVATE) }
    var conn by remember {
        mutableStateOf(prefs.getString("host", null)?.let { Conn(it, prefs.getString("pin", "") ?: "") })
    }
    val c = conn
    Column(Modifier.fillMaxSize()) {
        UpdateBanner()
        Box(Modifier.weight(1f)) {
            if (c == null) {
                ConnectScreen { nc ->
                    prefs.edit().putString("host", nc.host).putString("pin", nc.pin).apply()
                    conn = nc
                }
            } else {
                MainScaffold(c) {
                    prefs.edit().clear().apply()
                    conn = null
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Pairing

@Composable
fun ConnectScreen(onConnected: (Conn) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val found = remember { mutableStateListOf<Pair<String, String>>() }

    DisposableEffect(Unit) {
        val h = Handler(Looper.getMainLooper())
        val finder = TvFinder(ctx) { name, addr ->
            h.post { if (found.none { it.second == addr }) found.add(name to addr) }
        }
        finder.start()
        onDispose { finder.stop() }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text("MyTV Remote", style = MaterialTheme.typography.headlineMedium)
        Text("On the TV open MyTV > Channels > Add from phone. It shows the TV address and a PIN. Your phone must be on the same Wi-Fi.")
        if (found.isEmpty()) {
            Text("Searching for your TV on Wi-Fi...", color = Color.Gray)
        } else {
            Text("TVs found:")
            found.forEach { (n, a) -> OutlinedButton(onClick = { host = a }) { Text("$n  ($a)") } }
        }
        OutlinedTextField(
            value = host, onValueChange = { host = it.trim() }, singleLine = true,
            label = { Text("TV address (e.g. 192.168.1.25)") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pin, onValueChange = { pin = it.trim() }, singleLine = true,
            label = { Text("PIN") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Button(
            enabled = host.isNotBlank() && pin.isNotBlank() && !busy,
            onClick = {
                busy = true
                error = ""
                scope.launch {
                    try {
                        val cn = Conn(host, pin)
                        val r = api(cn, "state")
                        if (r.optBoolean("ok")) onConnected(cn) else error = r.optString("message")
                    } catch (e: Exception) {
                        error = "Couldn't reach the TV: ${e.message}"
                    }
                    busy = false
                }
            },
        ) { Text(if (busy) "Connecting..." else "Connect") }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

// ------------------------------------------------------------------ Shell

@Composable
fun MainScaffold(conn: Conn, onForget: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { m -> scope.launch { snack.showSnackbar(m) } }
    val labels = listOf("Library", "Remote", "Manage")
    val icons = listOf("📚", "🎮", "⚙")

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                labels.forEachIndexed { i, l ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(icons[i]) }, label = { Text(l) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> LibraryTab(conn, toast) { tab = 1 }
                1 -> RemoteTab(conn)
                else -> ManageTab(conn, toast, onForget)
            }
        }
    }
}

// ------------------------------------------------------------------ Library

data class LibItem(val key: String, val title: String, val channel: String, val count: Int, val newest: Int, val thumb: String)
data class EpItem(val index: Int, val ep: Int, val title: String, val watched: Boolean)

@Composable
fun LibraryTab(conn: Conn, toast: (String) -> Unit, onPlayed: () -> Unit) {
    var items by remember { mutableStateOf<List<LibItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<LibItem?>(null) }

    LaunchedEffect(Unit) {
        try {
            val arr = api(conn, "library").getJSONArray("series")
            items = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                LibItem(o.getString("key"), o.getString("title"), o.optString("channel"), o.optInt("count"), o.optInt("newest"), o.optString("thumb"))
            }
        } catch (e: Exception) {
            toast("Couldn't load library: ${e.message}")
        }
        loading = false
    }

    val sel = open
    BackHandler(enabled = sel != null) { open = null }
    if (sel != null) {
        SeriesDetail(conn, sel, toast, onBack = { open = null }, onPlayed = onPlayed)
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            label = { Text("Search dramas") }, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        val list = items.filter { q.isBlank() || it.title.contains(q, true) }
        if (loading) Text("Loading...")
        else if (items.isEmpty()) Text("No dramas yet. Add a channel in the Manage tab.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.key }) { it0 ->
                Row(
                    Modifier.fillMaxWidth().clickable { open = it0 },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = it0.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(128.dp).height(72.dp),
                    )
                    Column {
                        Text(it0.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text("${it0.count} episodes - latest Ep ${it0.newest}", color = Color.Gray)
                        Text(it0.channel, color = Color.Gray, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun SeriesDetail(conn: Conn, item: LibItem, toast: (String) -> Unit, onBack: () -> Unit, onPlayed: () -> Unit) {
    var eps by remember { mutableStateOf<List<EpItem>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.key) {
        try {
            val arr = api(conn, "series", query = "key=" + java.net.URLEncoder.encode(item.key, "UTF-8")).getJSONArray("episodes")
            eps = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                EpItem(o.getInt("index"), o.optInt("ep"), o.optString("title"), o.optBoolean("watched"))
            }
        } catch (e: Exception) {
            toast("Couldn't load episodes: ${e.message}")
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Spacer(Modifier.width(12.dp))
            Text(item.title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        }
        Text("Tap an episode to play it on the TV", color = Color.Gray, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(eps, key = { it.index }) { e ->
                Card(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            try {
                                api(conn, "play", JSONObject().put("key", item.key).put("index", e.index))
                                toast("Playing Ep ${e.ep} on the TV")
                                onPlayed()
                            } catch (ex: Exception) {
                                toast("Failed: ${ex.message}")
                            }
                        }
                    },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Episode ${e.ep}" + if (e.watched) "   (watched)" else "", style = MaterialTheme.typography.titleSmall)
                        Text(e.title, color = Color.Gray, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Remote control

private fun fmt(sec: Double): String {
    val t = if (sec.isNaN() || sec < 0) 0 else sec.toInt()
    return "%d:%02d".format(t / 60, t % 60)
}

@Composable
fun RBtn(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier) { Text(label) }
}

@Composable
fun RemoteTab(conn: Conn) {
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            try { now = api(conn, "state").optJSONObject("now") } catch (e: Exception) { }
            delay(2000)
        }
    }
    fun send(action: String, k: String, v: String) {
        scope.launch { try { api(conn, action, JSONObject().put(k, v)) } catch (e: Exception) { } }
    }
    val title = now?.optString("title").orEmpty()
    val cur = now?.optDouble("cur", 0.0) ?: 0.0
    val dur = now?.optDouble("dur", 0.0) ?: 0.0

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (title.isBlank()) "Nothing playing" else title, style = MaterialTheme.typography.titleLarge)
        if (dur > 0) {
            LinearProgressIndicator(progress = { (cur / dur).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${fmt(cur)} / ${fmt(dur)}", color = Color.Gray)
        }
        HorizontalDivider()
        Text("Navigate", color = Color.Gray)
        RBtn("Up", Modifier.width(120.dp)) { send("key", "code", "up") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RBtn("Left", Modifier.width(100.dp)) { send("key", "code", "left") }
            Button(onClick = { send("key", "code", "ok") }, modifier = Modifier.width(100.dp)) { Text("OK") }
            RBtn("Right", Modifier.width(100.dp)) { send("key", "code", "right") }
        }
        RBtn("Down", Modifier.width(120.dp)) { send("key", "code", "down") }
        RBtn("Back", Modifier.width(120.dp)) { send("key", "code", "back") }
        HorizontalDivider()
        Text("Player", color = Color.Gray)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RBtn("Prev") { send("player", "cmd", "prev") }
            RBtn("-10s") { send("player", "cmd", "seekBack") }
            Button(onClick = { send("player", "cmd", "toggle") }) { Text("Play/Pause") }
            RBtn("+10s") { send("player", "cmd", "seekFwd") }
            RBtn("Next") { send("player", "cmd", "next") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RBtn("Skip ad") { send("player", "cmd", "skipad") }
            RBtn("Exit player") { send("player", "cmd", "exit") }
        }
    }
}

// ------------------------------------------------------------------ Manage

@Composable
fun ManageTab(conn: Conn, toast: (String) -> Unit, onForget: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<JSONObject?>(null) }
    var newUrl by remember { mutableStateOf("") }
    var newCat by remember { mutableStateOf("Dramas") }
    val cats = remember { listOf("Dramas", "News", "Sports", "Vloggers", "Shows", "Music", "Other") }
    var keyText by remember { mutableStateOf("") }
    var domText by remember { mutableStateOf("") }
    var vpnText by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

    suspend fun reload() {
        try {
            val r = api(conn, "state")
            st = r
            if (!loaded) { domText = r.optString("domains"); loaded = true }
        } catch (e: Exception) { }
    }
    LaunchedEffect(Unit) {
        while (true) { reload(); delay(3000) }
    }
    fun act(action: String, body: JSONObject = JSONObject(), after: () -> Unit = {}) {
        scope.launch {
            try {
                val r = api(conn, action, body)
                toast(r.optString("message").ifBlank { "Done" })
                after()
                reload()
            } catch (e: Exception) {
                toast("Failed: ${e.message}")
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val t = try { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
            if (!t.isNullOrBlank()) act("setVpn", JSONObject().put("config", t)) else toast("Couldn't read that file")
        }
    }

    val s = st
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (s == null) {
            Text("Connecting to the TV...")
        } else {
            if (s.optString("status").isNotBlank()) {
                Text((if (s.optBoolean("busy")) "Working: " else "") + s.optString("status"), color = Color.Gray)
            }

            // ---- channels
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Channels", style = MaterialTheme.typography.titleMedium)
                    val chs = s.optJSONArray("channels")
                    if (chs == null || chs.length() == 0) Text("No channels yet.", color = Color.Gray)
                    if (chs != null) {
                        for (i in 0 until chs.length()) {
                            val ch = chs.getJSONObject(i)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(ch.optString("title"), maxLines = 1)
                                    Text("${ch.optString("category")} - ${ch.optInt("videos")} videos", color = Color.Gray)
                                }
                                OutlinedButton(onClick = { act("refresh", JSONObject().put("id", ch.optString("id"))) }) { Text("Refresh") }
                                Spacer(Modifier.width(6.dp))
                                OutlinedButton(onClick = { act("removeChannel", JSONObject().put("id", ch.optString("id"))) }) { Text("Remove") }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = {
                                    val cur = cats.indexOf(ch.optString("category"))
                                    act("setCategory", JSONObject().put("id", ch.optString("id")).put("category", cats[(cur + 1) % cats.size]))
                                }) { Text("Category: " + ch.optString("category")) }
                                Spacer(Modifier.width(10.dp))
                                Text("Use VPN", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = ch.optBoolean("useVpn"),
                                    onCheckedChange = { act("channelVpn", JSONObject().put("id", ch.optString("id")).put("on", it)) },
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                    OutlinedTextField(
                        value = newUrl, onValueChange = { newUrl = it }, singleLine = true,
                        label = { Text("Channel link or @handle") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { newCat = cats[(cats.indexOf(newCat) + 1) % cats.size] }) { Text("Add as: $newCat  (tap to change)") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (newUrl.isNotBlank()) act("addChannel", JSONObject().put("url", newUrl.trim()).put("category", newCat)) { newUrl = "" } }) { Text("Add channel") }
                        OutlinedButton(onClick = { act("refresh") }) { Text("Refresh all") }
                    }
                }
            }

            // ---- ad blocker + teasers
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Playback", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Ad blocker")
                            Text("${s.optInt("blocked")} requests blocked this session", color = Color.Gray)
                        }
                        Switch(checked = s.optBoolean("adBlock"), onCheckedChange = { act("adBlock", JSONObject().put("on", it)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Play next-episode teasers")
                            Text("Teaser for Ep N+1 plays after Ep N", color = Color.Gray)
                        }
                        Switch(checked = s.optBoolean("teasers"), onCheckedChange = { act("teasers", JSONObject().put("on", it)) })
                    }
                    OutlinedTextField(
                        value = domText, onValueChange = { domText = it }, minLines = 2,
                        label = { Text("Extra domains to block (one per line)") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { act("setDomains", JSONObject().put("text", domText)) }) { Text("Save block list") }
                }
            }

            // ---- VPN
            val vpn = s.optJSONObject("vpn")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("VPN", style = MaterialTheme.typography.titleMedium)
                    Text("Status: ${vpn?.optString("state") ?: "-"}")
                    val ep = vpn?.optString("endpoint").orEmpty()
                    Text(if (vpn?.optBoolean("hasConfig") == true) "Config saved. Server: $ep" else "No WireGuard config yet.", color = Color.Gray)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { act("vpnConnect") }) { Text("Connect") }
                        OutlinedButton(onClick = { act("vpnDisconnect") }) { Text("Disconnect") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Only route MyTV through VPN", modifier = Modifier.weight(1f))
                        Switch(checked = vpn?.optBoolean("perApp") ?: true, onCheckedChange = { act("vpnPerApp", JSONObject().put("on", it)) })
                    }
                    OutlinedButton(onClick = { act("warp") }) { Text("Get free Cloudflare WARP config") }
                    OutlinedButton(onClick = { picker.launch("*/*") }) { Text("Import .conf file from this phone") }
                    OutlinedTextField(
                        value = vpnText, onValueChange = { vpnText = it }, minLines = 3,
                        label = { Text("...or paste WireGuard config") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { if (vpnText.isNotBlank()) act("setVpn", JSONObject().put("config", vpnText)) { vpnText = "" } }) {
                        Text("Save pasted config")
                    }
                    Text(
                        "The first Connect may show a VPN permission box on the TV - accept it with the TV remote.",
                        color = Color.Gray,
                    )
                }
            }

            // ---- API key
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("YouTube API key", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (s.optBoolean("apiKeySet")) "A key is saved. Channels load their full back catalogue."
                        else "No key: channels show only their latest ~15 uploads.",
                        color = Color.Gray,
                    )
                    OutlinedTextField(
                        value = keyText, onValueChange = { keyText = it.trim() }, singleLine = true,
                        label = { Text("API key (AIza...)") }, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (keyText.isNotBlank()) act("setKey", JSONObject().put("key", keyText)) { keyText = "" } }) { Text("Save key") }
                        OutlinedButton(onClick = { act("clearHistory") }) { Text("Clear watch history") }
                    }
                }
            }

            OutlinedButton(onClick = onForget, modifier = Modifier.fillMaxWidth()) { Text("Disconnect from this TV") }
            Spacer(Modifier.size(24.dp))
        }
    }
}
