package com.mytv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.net.VpnService
import com.mytv.net.VpnManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/** App-wide state + JSON persistence (no database needed). */
object Repo {
    private const val ARY_ID = "UC4JCksJF76g_MdzPVBJoC3Q"
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val lock = Any()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val channels = MutableStateFlow<List<Channel>>(emptyList())
    val videos = MutableStateFlow<List<Video>>(emptyList())
    /** Videos found by the in-app YouTube search that are not part of the library; the player looks them up here. */
    val adhoc = java.util.concurrent.ConcurrentHashMap<String, Video>()
    val progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val favorites = MutableStateFlow<Set<String>>(emptySet())
    val status = MutableStateFlow("")
    val busy = MutableStateFlow(false)
    /** False until the saved library has been read from disk (the app shows a splash meanwhile). */
    val ready = MutableStateFlow(false)
    val loadProgress = MutableStateFlow(0.03f)
    val loadStage = MutableStateFlow("Starting")
    /** Dramas grouped into series, built off the main thread whenever channels or videos change. */
    val series = MutableStateFlow<List<Series>>(emptyList())

    /** What each channel's refresh is doing right now / did last: state = queued | running | done | error. */
    data class RefreshInfo(val state: String, val text: String, val at: Long = System.currentTimeMillis())
    val refreshInfo = MutableStateFlow<Map<String, RefreshInfo>>(emptyMap())
    private fun setInfo(id: String, state: String, text: String) { refreshInfo.value = refreshInfo.value + (id to RefreshInfo(state, text)) }

    /** Channel order is the saved order of [channels]; with auto-sort on, the most-watched channels float to the top. */
    val autoSort = MutableStateFlow(false)
    val uiScale = MutableStateFlow(0.9f)
    val sortModes = MutableStateFlow<Map<String, String>>(emptyMap())
    private val useCounts = HashMap<String, Int>()
    fun usesOf(id: String): Int = useCounts[id] ?: 0

    val apiKey = MutableStateFlow("")
    val adBlock = MutableStateFlow(true)
    val customDomains = MutableStateFlow("")
    val vpnConfig = MutableStateFlow("")
    val vpnPerApp = MutableStateFlow(true)
    val proxy = MutableStateFlow("")
    val playTeasers = MutableStateFlow(true)
    /** Highest episode number of each drama the user has already seen listed (drives the NEW badge). */
    val seen = MutableStateFlow<Map<String, Int>>(emptyMap())

    private fun file(name: String) = File(app.filesDir, name)
    fun filesPath(): File = app.filesDir

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        YouTube.ctx = app
        prefs = app.getSharedPreferences("dramatv", Context.MODE_PRIVATE)
        apiKey.value = prefs.getString("apiKey", "") ?: ""
        adBlock.value = prefs.getBoolean("adBlock", true)
        customDomains.value = prefs.getString("domains", "") ?: ""
        vpnConfig.value = (prefs.getString("vpnConf", "") ?: "").ifBlank { DefaultVpn.CONF }
        vpnPerApp.value = prefs.getBoolean("vpnPerApp", true)
        proxy.value = prefs.getString("proxy", "") ?: ""
        playTeasers.value = prefs.getBoolean("teasers", true)
        autoSort.value = prefs.getBoolean("autoSort", false)
        if (!prefs.getBoolean("scaleV5", false)) { prefs.edit().putFloat("uiScale", 1.0f).putBoolean("scaleV5", true).apply() }
        uiScale.value = prefs.getFloat("uiScale", 0.9f)
        sortModes.value = prefs.all.filterKeys { it.startsWith("sort_") }.mapKeys { it.key.removePrefix("sort_") }.mapValues { it.value.toString() }
        favorites.value = (prefs.getStringSet("favs", emptySet()) ?: emptySet()).toSet()
        try {
            val o = JSONObject(prefs.getString("seen", "{}") ?: "{}")
            seen.value = o.keys().asSequence().associateWith { o.getInt(it) }
        } catch (e: Exception) { }
        try {
            val o = JSONObject(prefs.getString("uses", "{}") ?: "{}")
            o.keys().forEach { useCounts[it] = o.getInt(it) }
        } catch (e: Exception) { }

        // the heavy part (reading and parsing thousands of saved videos) runs in the background so the first screen appears at once
        scope.launch {
            // everything (channels, indexed videos, favourites, progress) is kept across updates; only the downloaded APK is cleaned up
            try { File(app.cacheDir, "updates").deleteRecursively() } catch (e: Exception) { }
            loadFiles()
            // the first screen must appear at once; network refresh waits until the user has had a few quiet seconds
            launch {
                delay(20_000)
                syncCatalog()
                if (System.currentTimeMillis() - prefs.getLong("lastRefresh", 0L) > 30 * 60 * 1000L) refreshAll()
            }
            combine(channels, videos) { c, v -> c to v }.conflate().collect { (c, v) ->
                loadStage.value = "Organising dramas"; loadProgress.value = 0.88f
                series.value = withContext(Dispatchers.Default) { dramaSeries(c, v) }
                loadProgress.value = 1f
                ready.value = true
            }
        }
    }

    private fun loadFiles() {
        loadStage.value = "Reading channels"; loadProgress.value = 0.08f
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
        if (!prefs.getBoolean("aryVpnOff", false)) {
            // ARY Digital HD plays fine from Pakistan (tested in the browser); the dead tunnel was what broke it
            channels.value = channels.value.map { if (DefaultVpn.isAry(it.title)) it.copy(useVpn = false) else it }
            prefs.edit().putBoolean("aryVpnOff", true).apply()
            saveChannels()
        }
        if (!prefs.getBoolean("aryRemoved", false)) {
            // ARY Digital HD no longer serves full episodes on YouTube
            channels.value = channels.value.filter { it.id != ARY_ID }
            prefs.edit().putBoolean("aryRemoved", true).apply()
            saveChannels()
        }
        loadStage.value = "Reading watch history"; loadProgress.value = 0.15f
        try {
            val o = JSONObject(file("progress.json").takeIf { it.exists() }?.readText() ?: "{}")
            val m = HashMap<String, Progress>()
            o.keys().forEach { k ->
                val p = o.getJSONObject(k)
                m[k] = Progress(p.getLong("p"), p.getLong("d"), p.getLong("u"))
            }
            progress.value = m
        } catch (e: Exception) { }
        try {
            // streaming parse: no JSONObject per video, which roughly halves the time on a TV's slow CPU
            val f = file("videos.json")
            if (f.exists()) {
                loadStage.value = "Loading videos"
                val buckets = HashMap<String, ArrayList<Video>>()
                val len = f.length().coerceAtLeast(1)
                android.util.JsonReader(java.io.InputStreamReader(java.io.BufferedInputStream(f.inputStream(), 64 * 1024), Charsets.UTF_8)).use { rd ->
                    rd.beginArray()
                    var i = 0
                    while (rd.hasNext()) {
                        var id = ""; var c = ""; var t = ""; var p = 0L; var d = 0L; var s: String? = null; var k = ""; var e: Int? = null; var fl = 0
                        rd.beginObject()
                        while (rd.hasNext()) {
                            when (rd.nextName()) {
                                "i" -> id = rd.nextString(); "c" -> c = rd.nextString(); "t" -> t = rd.nextString()
                                "p" -> p = rd.nextLong(); "d" -> d = rd.nextLong(); "s" -> s = rd.nextString()
                                "k" -> k = rd.nextString(); "e" -> e = rd.nextInt(); "f" -> fl = rd.nextInt()
                                else -> rd.skipValue()
                            }
                        }
                        rd.endObject()
                        val v = if (s != null) Video.restore(id, c, t, p, d, s, k, e, fl and 1 != 0, fl and 2 != 0)
                        else Video.create(id, c, t, p, d)
                        // keep only the newest few per channel while reading, so an oversized old file can never exhaust memory
                        val b = buckets.getOrPut(c) { ArrayList() }
                        b.add(v)
                        val cap = capFor(c)
                        if (b.size > cap * 2) { b.sortByDescending { it.published }; while (b.size > cap) b.removeAt(b.lastIndex) }
                        if (++i % 500 == 0) loadProgress.value = 0.2f + 0.6f * (i / 6000f).coerceAtMost(1f)
                    }
                    rd.endArray()
                }
                videos.value = trimmed(buckets.values.flatten())
            }
            if (!prefs.getBoolean("newsPurge1", false)) {
                // older builds filled the News tab with ordinary clips; only the live stream from the catalogue belongs there
                val news = channels.value.filter { it.category == "News" }.map { it.id }.toSet()
                if (news.isNotEmpty()) videos.value = videos.value.filter { it.channelId !in news }
                // the News list is now the top 10; drop the three extra ones an earlier build added
                val drop = setOf("UCElJZvY_RVra6qjD8WSQYog", "UCcmpeVbSSQlZRvHfdC-CRwg", "UCX8kFx3ulhQqUwnsWv0yIsQ")
                if (channels.value.any { it.id in drop }) { channels.value = channels.value.filter { it.id !in drop }; saveChannels() }
                prefs.edit().putBoolean("newsPurge1", true).apply()
            }
        } catch (e: Exception) { }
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
    fun setProxy(v: String) { proxy.value = v.trim(); prefs.edit().putString("proxy", v.trim()).apply(); com.mytv.net.ProxyManager.apply(v) }
    fun setSort(cat: String, mode: String) { sortModes.value = sortModes.value + (cat to mode); prefs.edit().putString("sort_$cat", mode).apply() }
    fun setUiScale(v: Float) { uiScale.value = v; prefs.edit().putFloat("uiScale", v).apply() }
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

    /** How many videos are kept per channel: a drama channel needs its episode history, everything else only the newest. */
    private fun capFor(channelId: String): Int =
        if (channels.value.firstOrNull { it.id == channelId }?.category == "Dramas") 800 else 60

    private fun trimmed(list: List<Video>): List<Video> {
        var changed = false
        val out = ArrayList<Video>(list.size)
        for ((c, l) in list.groupBy { it.channelId }) {
            val cap = capFor(c)
            if (l.size > cap) { changed = true; out.addAll(l.sortedByDescending { it.published }.take(cap)) } else out.addAll(l)
        }
        return if (changed) out else list
    }

    private fun saveVideos() = synchronized(lock) {
        val t = trimmed(videos.value)
        if (t !== videos.value) videos.value = t
        // written straight to disk piece by piece: building one giant string is what ran the TV out of memory
        val tmp = file("videos.json.tmp")
        android.util.JsonWriter(java.io.BufferedWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(tmp), Charsets.UTF_8), 65536)).use { w ->
            w.beginArray()
            for (v in t) {
                w.beginObject()
                w.name("i").value(v.id); w.name("c").value(v.channelId); w.name("t").value(v.title)
                w.name("p").value(v.published); w.name("d").value(v.durationSec)
                w.name("s").value(v.series); w.name("k").value(v.seriesKey)
                w.name("f").value(((if (v.isEpisode) 1 else 0) or (if (v.isTeaser) 2 else 0)).toLong())
                v.episode?.let { w.name("e").value(it.toLong()) }
                w.endObject()
            }
            w.endArray()
        }
        tmp.renameTo(file("videos.json"))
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
    private val jobLock = Mutex()
    private val jobs = AtomicInteger(0)

    /** Runs background channel work one job at a time, so pressing Refresh on two channels never gets silently ignored. */
    private fun runJob(block: suspend () -> Unit) {
        jobs.incrementAndGet()
        busy.value = true
        scope.launch {
            try { jobLock.withLock { block() } } finally { if (jobs.decrementAndGet() == 0) busy.value = false }
        }
    }

    suspend fun addChannel(input: String, category: String = "Dramas"): String = withContext(Dispatchers.IO) {
        val t = YouTube.Trace()
        val ch = YouTube.resolve(input, apiKey.value, t).copy(category = category)
        finishAdd(ch, category, "")
    }

    private fun finishAdd(ch0: Channel, category: String, how: String): String {
        val ch = ch0
        if (channels.value.any { it.id == ch.id }) return "\"${ch.title}\" is already added"
        channels.value = channels.value + ch
        saveChannels()
        return try {
            val n = refreshChannel(ch, true)
            val w = YouTube.warning
            "Added \"${ch.title}\" ($category$how) - $n videos found" + if (w.isNotBlank()) ". $w" else ""
        } catch (e: Exception) {
            // keep the channel; the user can press Refresh later
            "Added \"${ch.title}\" but couldn't load its videos yet: ${e.message}. Press Refresh on the channel to retry."
        }
    }

    fun addChannelAsync(input: String, category: String = "Dramas") {
        status.value = "Adding channel..."
        runJob {
            status.value = try { addChannel(input, category) } catch (e: Exception) { "Couldn't add: ${e.message}" }
        }
    }

    /** Adds channels from the built-in directory, one after another, each checked for being the official one. */
    fun addRecommended(recs: List<Rec>, category: String) {
        if (recs.isEmpty()) return
        runJob {
            val notes = ArrayList<String>()
            recs.forEachIndexed { i, r ->
                status.value = "Checking ${r.name} (${i + 1}/${recs.size})..."
                try {
                    val off = withContext(Dispatchers.IO) { YouTube.resolveOfficial(r.name, r.handle, r.id, apiKey.value, YouTube.Trace()) }
                    val ch = off.channel.copy(category = category)
                    if (channels.value.any { it.id == ch.id }) notes.add("${r.name}: already added")
                    else {
                        status.value = "Adding ${ch.title} (${i + 1}/${recs.size})..."
                        notes.add(withContext(Dispatchers.IO) { finishAdd(ch, category, ", ${off.note}") })
                    }
                } catch (e: Exception) {
                    notes.add("${r.name}: ${e.message}")
                }
            }
            status.value = notes.joinToString("  |  ")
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

    // ---------- channel order ----------
    /** Called when a video of this channel is played; with auto-sort on, busier channels move up. */
    fun recordUse(channelId: String) {
        useCounts[channelId] = (useCounts[channelId] ?: 0) + 1
        prefs.edit().putString("uses", JSONObject(useCounts as Map<*, *>).toString()).apply()
        if (autoSort.value) applyAutoSort()
    }

    private fun applyAutoSort() {
        val cur = channels.value
        val sorted = cur.sortedByDescending { useCounts[it.id] ?: 0 }   // stable: ties keep their manual order
        if (sorted != cur) { channels.value = sorted; scope.launch { saveChannels() } }
    }

    fun setAutoSort(on: Boolean) {
        autoSort.value = on
        prefs.edit().putBoolean("autoSort", on).apply()
        if (on) applyAutoSort()
    }

    /** Swaps a channel with its neighbour in the list the user is looking at. Moving by hand turns auto-sort off. */
    fun swapChannels(id: String, neighborId: String) {
        val l = channels.value.toMutableList()
        val i = l.indexOfFirst { it.id == id }
        val j = l.indexOfFirst { it.id == neighborId }
        if (i < 0 || j < 0) return
        java.util.Collections.swap(l, i, j)
        channels.value = l
        if (autoSort.value) { autoSort.value = false; prefs.edit().putBoolean("autoSort", false).apply() }
        scope.launch { saveChannels() }
    }

    // ---------- refreshing ----------
    /** Channels marked "VPN" are fetched through the VPN too (switched on for the fetch, then off again). */
    private fun <T> withChannelVpn(ch: Channel, block: () -> T): T {
        // Listing a channel's videos is not country-locked and now bypasses the VPN (see YouTube.http), so no tunnel is needed here.
        if (true) return block()
        val conf = vpnConfig.value
        if (true || !ch.useVpn || VpnManager.state.value == "Connected" || VpnManager.systemVpnActive(app)) return block()
        if (conf.isBlank()) return block()
        if (VpnService.prepare(app) != null) {
            status.value = "${ch.title}: open one of its videos once to allow the VPN permission, then refresh."
            return block()
        }
        setInfo(ch.id, "running", "Connecting the VPN...")
        VpnManager.autoConnected = true
        VpnManager.connect(app, conf, vpnPerApp.value)
        val ok = runBlocking { VpnManager.awaitConnected(25000) }
        if (ok) {
            setInfo(ch.id, "running", "Checking the VPN connection...")
            runBlocking { VpnManager.waitForTraffic(15000) }
        }
        try {
            return block()
        } finally {
            if (VpnManager.autoConnected) { VpnManager.autoConnected = false; VpnManager.disconnect() }
        }
    }

    private fun gone(ch: Channel) = channels.value.none { it.id == ch.id }

    private fun refreshChannel(ch: Channel, first: Boolean): Int {
        val before = videos.value.count { it.channelId == ch.id }
        setInfo(ch.id, "running", "Starting...")
        try {
            val n = withChannelVpn(ch) { refreshChannelNow(ch, first) }
            val added = n - before
            setInfo(
                ch.id, "done",
                if (added > 0) "Updated: $added new video${if (added == 1) "" else "s"} ($n total)" else "Already up to date ($n videos)",
            )
            return n
        } catch (e: java.util.concurrent.CancellationException) {
            refreshInfo.value = refreshInfo.value - ch.id    // removed by the user: just stop quietly
            return 0
        } catch (e: Exception) {
            setInfo(ch.id, "error", "Failed: ${e.message}")
            throw e
        }
    }

    /** Adds this channel's videos from the shared catalogue (no YouTube crawling needed). */
    private fun mergeCatalog(chId: String, save: Boolean = true): Int {
        val fromCat = Catalog.videosFor(chId)
        val news = channels.value.firstOrNull { it.id == chId }?.category == "News"
        if (news) {
            // news channels show only what is live right now, never clips: the catalogue's list replaces whatever was there
            videos.value = videos.value.filter { it.channelId != chId } + fromCat
            if (save) saveVideos()
            return fromCat.size
        }
        if (fromCat.isEmpty()) return 0
        val have = videos.value.asSequence().filter { it.channelId == chId }.map { it.id }.toHashSet()
        if (channels.value.none { it.id == chId }) return 0
        val add = fromCat.filter { it.id !in have }
        if (add.isNotEmpty()) { videos.value = videos.value + add; if (save) saveVideos() }
        return add.size
    }

    /** Subscriber counts per channel id (from the catalogue), for the "Most popular" sort. */
    val subs = MutableStateFlow<Map<String, Long>>(emptyMap())

    /**
     * First run (and whenever the catalogue gains channels): adds the built-in top-10 lists. A channel is only ever
     * added once, so one you delete stays deleted.
     */
    private fun seedFromCatalog() {
        val e = Catalog.entries()
        if (e.isEmpty()) return
        subs.value = e.associate { it.id to it.subs }
        val done = (prefs.getString("seeded", "") ?: "").split(",").filter { it.isNotBlank() }.toHashSet()
        val fresh = e.filter { it.id !in done }
        if (fresh.isEmpty()) return
        val have = channels.value.map { it.id }.toHashSet()
        val add = fresh.filter { it.id !in have }.map { Channel(it.id, it.title, it.thumb, false, it.cat) }
        if (add.isNotEmpty()) { channels.value = channels.value + add; saveChannels() }
        prefs.edit().putString("seeded", (done + fresh.map { it.id }).joinToString(",")).apply()
    }

    /** Pulls the newest shared catalogue and tops up every channel you follow that is in it. */
    fun syncCatalog() {
        try {
            if (!Catalog.ensure()) return
            seedFromCatalog()
            // one write at the end instead of one per channel, so the screen does not stutter after start-up
            channels.value.forEach { if (Catalog.hasChannel(it.id)) mergeCatalog(it.id, save = false) }
            saveVideos()
        } catch (e: Exception) { }
    }

    private fun refreshChannelNow(ch: Channel, first: Boolean): Int {
        if (ch.category == "News" || Catalog.hasChannel(ch.id)) {
            // channels in the shared catalogue never touch YouTube from the TV: the catalogue is rebuilt every few hours
            // on a server, and a TV that scrapes dozens of channel pages at every start looks like a bot to YouTube
            if (Catalog.ensure()) mergeCatalog(ch.id)
            return videos.value.count { it.channelId == ch.id }
        }
        if (videos.value.none { it.channelId == ch.id } && Catalog.ensure()) {
            setInfo(ch.id, "running", "Loading from the shared catalogue...")
            mergeCatalog(ch.id)
        }
        val known = videos.value.filter { it.channelId == ch.id }.map { it.id }.toSet()
        val fetched = YouTube.fetchVideos(
            ch, apiKey.value, known, !Catalog.hasChannel(ch.id) && (first || known.isEmpty() || known.size < 150),
            YouTube.Trace({ setInfo(ch.id, "running", it) }, { gone(ch) }),
        )
        if (gone(ch)) throw java.util.concurrent.CancellationException("channel removed")
        if (gone(ch)) throw java.util.concurrent.CancellationException("channel removed")
        val existing = videos.value.map { it.id }.toHashSet()
        val add = fetched.filter { it.id !in existing }
        // older entries saved without a duration get it now, so teasers vs. real episodes are re-judged
        val upd = fetched.filter { it.durationSec > 0 }.associateBy { it.id }
        val old = videos.value
        val needsUpd = old.any { it.durationSec == 0L && upd.containsKey(it.id) }
        if (add.isNotEmpty() || needsUpd) {
            setInfo(ch.id, "running", "Saving ${add.size} new videos...")
            videos.value = old.map { v -> if (v.durationSec == 0L) upd[v.id] ?: v else v } + add
            saveVideos()
        }
        return videos.value.count { it.channelId == ch.id }
    }

    @Volatile private var allRunning = false

    fun refreshAll() {
        if (allRunning) return
        allRunning = true
        val list = channels.value
        list.forEach { setInfo(it.id, "queued", "Waiting for its turn...") }
        runJob {
            try {
                val errors = ArrayList<String>()
                list.forEachIndexed { i, ch ->
                    status.value = "Updating ${i + 1}/${list.size}: ${ch.title}"
                    try {
                        withContext(Dispatchers.IO) { refreshChannel(ch, false) }
                        if (YouTube.warning.isNotBlank()) errors.add(YouTube.warning)
                    } catch (e: Exception) {
                        errors.add("${ch.title}: ${e.message}")
                    }
                }
                prefs.edit().putLong("lastRefresh", System.currentTimeMillis()).apply()
                status.value = if (errors.isEmpty()) "All ${list.size} channels up to date" else errors.distinct().joinToString(" | ")
            } finally {
                allRunning = false
            }
        }
    }

    fun refreshOne(ch: Channel) {
        val cur = refreshInfo.value[ch.id]?.state
        if (cur == "running" || cur == "queued") return   // already on its way
        setInfo(ch.id, "queued", if (busy.value) "Waiting for the current update to finish..." else "Starting...")
        runJob {
            status.value = "Updating ${ch.title}..."
            status.value = try {
                withContext(Dispatchers.IO) { refreshChannel(ch, false) }
                YouTube.warning.ifBlank { "${ch.title} updated" }
            } catch (e: Exception) {
                "${ch.title}: ${e.message}"
            }
        }
    }

    fun removeChannel(ch: Channel) {
        channels.value = channels.value.filter { it.id != ch.id }
        videos.value = videos.value.filter { it.channelId != ch.id }
        refreshInfo.value = refreshInfo.value - ch.id
        scope.launch { saveChannels(); saveVideos() }
    }
}
