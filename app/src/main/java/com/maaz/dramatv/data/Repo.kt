package com.maaz.dramatv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.net.VpnService
import com.maaz.dramatv.net.VpnManager
import kotlinx.coroutines.runBlocking

/** App-wide state + JSON persistence (no database needed). */
object Repo {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val lock = Any()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val channels = MutableStateFlow<List<Channel>>(emptyList())
    val videos = MutableStateFlow<List<Video>>(emptyList())
    val progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val favorites = MutableStateFlow<Set<String>>(emptySet())
    val status = MutableStateFlow("")
    val busy = MutableStateFlow(false)

    val apiKey = MutableStateFlow("")
    val adBlock = MutableStateFlow(true)
    val customDomains = MutableStateFlow("")
    val vpnConfig = MutableStateFlow("")
    val vpnPerApp = MutableStateFlow(true)
    val playTeasers = MutableStateFlow(true)
    /** Highest episode number of each drama the user has already seen listed (drives the NEW badge). */
    val seen = MutableStateFlow<Map<String, Int>>(emptyMap())

    private fun file(name: String) = File(app.filesDir, name)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("dramatv", Context.MODE_PRIVATE)
        apiKey.value = prefs.getString("apiKey", "") ?: ""
        adBlock.value = prefs.getBoolean("adBlock", true)
        customDomains.value = prefs.getString("domains", "") ?: ""
        vpnConfig.value = prefs.getString("vpnConf", "") ?: ""
        vpnPerApp.value = prefs.getBoolean("vpnPerApp", true)
        playTeasers.value = prefs.getBoolean("teasers", true)
        favorites.value = (prefs.getStringSet("favs", emptySet()) ?: emptySet()).toSet()
        try {
            val o = JSONObject(prefs.getString("seen", "{}") ?: "{}")
            seen.value = o.keys().asSequence().associateWith { o.getInt(it) }
        } catch (e: Exception) { }

        // After an app update: drop the cached video list (it is rebuilt from the channels) so old-format data can never
        // cause odd behaviour. Channels, favourites and watch progress are kept.
        val build = try {
            @Suppress("DEPRECATION") app.packageManager.getPackageInfo(app.packageName, 0).versionCode
        } catch (e: Exception) { 0 }
        if (prefs.getInt("lastBuild", 0) != build) {
            file("videos.json").delete()
            prefs.edit().putInt("lastBuild", build).putLong("lastRefresh", 0L).apply()
        }
        try { File(app.cacheDir, "updates").deleteRecursively() } catch (e: Exception) { }

        try {
            val a = JSONArray(file("channels.json").takeIf { it.exists() }?.readText() ?: "[]")
            channels.value = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Channel(
                    o.getString("id"), o.getString("title"), o.optString("thumb").ifBlank { null }, o.optBoolean("pl"),
                    o.optString("cat").ifBlank { "Dramas" }, o.optBoolean("vpn"),
                )
            }
        } catch (e: Exception) { }
        try {
            val a = JSONArray(file("videos.json").takeIf { it.exists() }?.readText() ?: "[]")
            videos.value = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Video.create(o.getString("i"), o.getString("c"), o.getString("t"), o.optLong("p"), o.optLong("d"))
            }
        } catch (e: Exception) { }
        try {
            val o = JSONObject(file("progress.json").takeIf { it.exists() }?.readText() ?: "{}")
            val m = HashMap<String, Progress>()
            o.keys().forEach { k ->
                val p = o.getJSONObject(k)
                m[k] = Progress(p.getLong("p"), p.getLong("d"), p.getLong("u"))
            }
            progress.value = m
        } catch (e: Exception) { }

        if (System.currentTimeMillis() - prefs.getLong("lastRefresh", 0L) > 30 * 60 * 1000L) refreshAll()
    }

    // ---------- settings ----------
    /** Pairing PIN for the phone companion (stable until the user regenerates it). */
    val pin: String
        get() = prefs.getString("pin", null)
            ?: (100000..999999).random().toString().also { prefs.edit().putString("pin", it).apply() }

    fun resetPin() { prefs.edit().remove("pin").apply() }

    fun setApiKey(v: String) { apiKey.value = v.trim(); prefs.edit().putString("apiKey", v.trim()).apply() }
    fun setAdBlock(v: Boolean) { adBlock.value = v; prefs.edit().putBoolean("adBlock", v).apply() }
    fun setCustomDomains(v: String) { customDomains.value = v; prefs.edit().putString("domains", v).apply() }
    fun setVpnConfig(v: String) { vpnConfig.value = v; prefs.edit().putString("vpnConf", v).apply() }
    fun setVpnPerApp(v: Boolean) { vpnPerApp.value = v; prefs.edit().putBoolean("vpnPerApp", v).apply() }

    fun setPlayTeasers(v: Boolean) { playTeasers.value = v; prefs.edit().putBoolean("teasers", v).apply() }

    fun markSeen(key: String, ep: Int) {
        if (ep <= (seen.value[key] ?: 0)) return
        seen.value = seen.value + (key to ep)
        val o = JSONObject()
        seen.value.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("seen", o.toString()).apply()
    }

    fun toggleFavorite(key: String, newestEp: Int = 0) {
        if (key !in favorites.value && newestEp > 0 && key !in seen.value) markSeen(key, newestEp)
        val s = favorites.value.toMutableSet()
        if (!s.add(key)) s.remove(key)
        favorites.value = s
        prefs.edit().putStringSet("favs", s).apply()
    }

    // ---------- persistence ----------
    private fun saveChannels() = synchronized(lock) {
        val a = JSONArray()
        channels.value.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("thumb", it.thumb ?: "").put("pl", it.isPlaylist)
                .put("cat", it.category).put("vpn", it.useVpn))
        }
        file("channels.json").writeText(a.toString())
    }

    private fun saveVideos() = synchronized(lock) {
        val a = JSONArray()
        videos.value.forEach {
            a.put(JSONObject().put("i", it.id).put("c", it.channelId).put("t", it.title).put("p", it.published).put("d", it.durationSec))
        }
        file("videos.json").writeText(a.toString())
    }

    private fun saveProgressFile() = synchronized(lock) {
        val o = JSONObject()
        progress.value.forEach { (k, p) -> o.put(k, JSONObject().put("p", p.pos).put("d", p.dur).put("u", p.updated)) }
        file("progress.json").writeText(o.toString())
    }

    fun saveProgress(videoId: String, posSec: Long, durSec: Long) {
        if (durSec < 60 || posSec < 5) return
        progress.value = progress.value + (videoId to Progress(posSec, durSec, System.currentTimeMillis()))
        scope.launch { saveProgressFile() }
    }

    fun clearHistory() {
        progress.value = emptyMap()
        scope.launch { saveProgressFile() }
    }

    // ---------- channels ----------
    suspend fun addChannel(input: String, category: String = "Dramas"): String = withContext(Dispatchers.IO) {
        val t = YouTube.Trace()
        val ch = YouTube.resolve(input, apiKey.value, t).copy(category = category)
        if (channels.value.any { it.id == ch.id }) return@withContext "\"${ch.title}\" is already added"
        channels.value = channels.value + ch
        saveChannels()
        try {
            val n = refreshChannel(ch, true)
            val w = YouTube.warning
            "Added \"${ch.title}\" ($category) - $n videos found" + if (w.isNotBlank()) ". $w" else ""
        } catch (e: Exception) {
            // keep the channel; the user can press Refresh later
            "Added \"${ch.title}\" but couldn't load its videos yet: ${e.message}. Press Refresh on the channel to retry."
        }
    }

    fun addChannelAsync(input: String, category: String = "Dramas") {
        if (busy.value) return
        busy.value = true
        status.value = "Adding channel..."
        scope.launch {
            status.value = try { addChannel(input, category) } catch (e: Exception) { "Couldn't add: ${e.message}" }
            busy.value = false
        }
    }

    fun setCategory(id: String, category: String) {
        channels.value = channels.value.map { if (it.id == id) it.copy(category = category) else it }
        scope.launch { saveChannels() }
    }

    fun setChannelVpn(id: String, on: Boolean) {
        channels.value = channels.value.map { if (it.id == id) it.copy(useVpn = on) else it }
        scope.launch { saveChannels() }
    }

    /** Channels marked "VPN" are fetched through the VPN too (switched on for the fetch, then off again). */
    private fun <T> withChannelVpn(ch: Channel, block: () -> T): T {
        val conf = vpnConfig.value
        if (!ch.useVpn || VpnManager.state.value == "Connected" || VpnManager.systemVpnActive(app)) return block()
        if (conf.isBlank()) return block()
        if (VpnService.prepare(app) != null) {
            status.value = "${ch.title}: open one of its videos once to allow the VPN permission, then refresh."
            return block()
        }
        VpnManager.autoConnected = true
        VpnManager.connect(app, conf, vpnPerApp.value)
        val ok = runBlocking { VpnManager.awaitConnected(25000) }
        if (ok) Thread.sleep(1500)
        try {
            return block()
        } finally {
            if (VpnManager.autoConnected) { VpnManager.autoConnected = false; VpnManager.disconnect() }
        }
    }

    private fun refreshChannel(ch: Channel, first: Boolean): Int = withChannelVpn(ch) { refreshChannelNow(ch, first) }

    private fun refreshChannelNow(ch: Channel, first: Boolean): Int {
        val known = videos.value.filter { it.channelId == ch.id }.map { it.id }.toSet()
        val fetched = YouTube.fetchVideos(ch, apiKey.value, known, first || known.isEmpty() || known.size < 150, YouTube.Trace())
        val existing = videos.value.map { it.id }.toHashSet()
        val add = fetched.filter { it.id !in existing }
        // older entries saved without a duration get it now, so teasers vs. real episodes are re-judged
        val upd = fetched.filter { it.durationSec > 0 }.associateBy { it.id }
        val old = videos.value
        val needsUpd = old.any { it.durationSec == 0L && upd.containsKey(it.id) }
        if (add.isNotEmpty() || needsUpd) {
            videos.value = old.map { v -> if (v.durationSec == 0L) upd[v.id] ?: v else v } + add
            saveVideos()
        }
        return videos.value.count { it.channelId == ch.id }
    }

    fun refreshAll() {
        if (busy.value) return
        busy.value = true
        scope.launch {
            val errors = ArrayList<String>()
            for (ch in channels.value) {
                status.value = "Updating ${ch.title}..."
                try {
                    refreshChannel(ch, false)
                    if (YouTube.warning.isNotBlank()) errors.add(YouTube.warning)
                } catch (e: Exception) {
                    errors.add("${ch.title}: ${e.message}")
                }
            }
            prefs.edit().putLong("lastRefresh", System.currentTimeMillis()).apply()
            status.value = if (errors.isEmpty()) "Up to date" else errors.distinct().joinToString(" | ")
            busy.value = false
        }
    }

    fun refreshOne(ch: Channel) {
        if (busy.value) return
        busy.value = true
        scope.launch {
            status.value = try {
                refreshChannel(ch, false)
                YouTube.warning.ifBlank { "${ch.title} updated" }
            } catch (e: Exception) {
                "${ch.title}: ${e.message}"
            }
            busy.value = false
        }
    }

    fun removeChannel(ch: Channel) {
        channels.value = channels.value.filter { it.id != ch.id }
        videos.value = videos.value.filter { it.channelId != ch.id }
        scope.launch { saveChannels(); saveVideos() }
    }
}
