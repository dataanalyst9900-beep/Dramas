package com.mytv.data

import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Resolves channels and loads their videos, trying several routes so that one failing
 * (YouTube's RSS feed returns intermittent 404s) does not stop the app:
 *
 *  Channel id:  UC id in the text -> Data API (if key) -> channel page (desktop UA) -> page (mobile UA) -> resolve_url
 *  Videos:      Data API (if key) -> RSS channel feed -> RSS uploads-playlist feed -> channel /videos page
 *
 * Every step is recorded in a [Trace] so a failure tells you exactly what went wrong.
 */
object YouTube {
    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /** Set when something non-fatal went wrong (e.g. bad API key) so the UI can mention it. */
    @Volatile
    var warning: String = ""

    class Trace(val onProgress: ((String) -> Unit)? = null, val cancelled: (() -> Boolean)? = null) {
        private val steps = ArrayList<String>()
        fun progress(s: String) {
            try { onProgress?.invoke(s) } catch (e: Exception) { }
            // the channel was removed while loading: stop crawling at the next step
            if (cancelled?.invoke() == true) throw java.util.concurrent.CancellationException("channel removed")
        }
        fun add(s: String) { steps.add(s) }
        override fun toString(): String = steps.joinToString(" | ")
    }

    // ------------------------------------------------------------------ HTTP

    /** Set at start-up; lets channel look-ups skip the VPN (listing videos is never country-locked, and a dead VPN would break it). */
    @Volatile var ctx: android.content.Context? = null

    private fun plainNetwork(): android.net.Network? = try {
        val cm = ctx?.getSystemService(android.net.ConnectivityManager::class.java)
        if (cm == null || cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) != true) null
        else cm.allNetworks.firstOrNull { n ->
            val c = cm.getNetworkCapabilities(n)
            c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
        }
    } catch (e: Exception) { null }

    /** Plain GET of any address (used for the shared catalogue); goes around an active VPN like the other lookups. */
    fun getText(url: String): String = retry(2) { http(url) }

    private fun http(url: String, ua: String = UA_DESKTOP, postJson: String? = null): String {
        val u = URL(url)
        val px = com.mytv.net.ProxyManager.current
        val c = (if (px != null) u.openConnection(px) else (plainNetwork()?.openConnection(u) ?: u.openConnection())) as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 25000
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        c.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
        // lets a key restricted to "Android apps" in Google Cloud be accepted (package name + signing certificate SHA-1)
        if (url.startsWith("https://www.googleapis.com/")) {
            // fixed string on purpose: the API key is restricted to this name, whatever the app's own package is called
            c.setRequestProperty("X-Android-Package", "com.maaz.mytv")
            c.setRequestProperty("X-Android-Cert", "E97931EC8429C9FDF6495E19A9567C50BD31C103")
        }
        if (postJson != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(postJson.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code >= 400) throw IOException("HTTP $code" + apiMessage(body))
        return body
    }

    private fun apiMessage(body: String): String = try {
        " (" + JSONObject(body).getJSONObject("error").getString("message") + ")"
    } catch (e: Exception) {
        ""
    }

    private fun short(url: String) = url.removePrefix("https://").removePrefix("www.").take(48)

    private fun <T> retry(times: Int, block: () -> T): T {
        var last: Exception? = null
        repeat(times) { n ->
            try { return block() } catch (e: Exception) { last = e; if (n < times - 1) Thread.sleep(700) }
        }
        throw last ?: IOException("failed")
    }

    private fun meta(html: String, prop: String): String {
        val m = Regex("<meta property=\"$prop\" content=\"([^\"]*)\"").find(html) ?: return ""
        return Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }

    private fun parseDate(s: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(s)?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    // ------------------------------------------------------------------ RSS

    private class Feed(val title: String, val entries: List<Triple<String, String, Long>>)

    private fun rss(url: String): Feed {
        val xml = http(url)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val feedTitle = doc.documentElement.getElementsByTagName("title").item(0)?.textContent?.trim() ?: ""
        val nodes = doc.getElementsByTagName("entry")
        val list = ArrayList<Triple<String, String, Long>>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            val id = e.getElementsByTagName("yt:videoId").item(0)?.textContent?.trim() ?: continue
            val title = e.getElementsByTagName("title").item(0)?.textContent?.trim() ?: continue
            val pub = parseDate(e.getElementsByTagName("published").item(0)?.textContent?.trim() ?: "")
            list.add(Triple(id, title, pub))
        }
        return Feed(feedTitle, list)
    }

    // ------------------------------------------------------------------ resolving channels

    private class Found(val id: String, val title: String, val thumb: String?)

    private val idPatterns = listOf(
        Regex("<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})"),
        Regex("<link[^>]+rss\\+xml[^>]+channel_id=(UC[A-Za-z0-9_-]{22})"),
        Regex("\"externalId\":\"(UC[A-Za-z0-9_-]{22})\""),
        Regex("\"channelId\":\"(UC[A-Za-z0-9_-]{22})\""),
        Regex("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\""),
        Regex("channel_id=(UC[A-Za-z0-9_-]{22})"),
        Regex("/channel/(UC[A-Za-z0-9_-]{22})"),
    )

    private fun pageId(url: String, ua: String, t: Trace): Found? {
        val html = try {
            http(url, ua)
        } catch (e: Exception) {
            t.add("page ${short(url)}: ${e.message}")
            return null
        }
        for (p in idPatterns) {
            val m = p.find(html)
            if (m != null) return Found(m.groupValues[1], meta(html, "og:title"), meta(html, "og:image").ifBlank { null })
        }
        t.add("page ${short(url)}: ${html.length} chars but no channel id" + if (html.contains("consent")) " (consent page)" else "")
        return null
    }

    private fun idViaResolveUrl(url: String, t: Trace): String? = try {
        val body = JSONObject().put(
            "context",
            JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20250101.00.00").put("hl", "en"))
        ).put("url", url).toString()
        val r = JSONObject(http("https://www.youtube.com/youtubei/v1/navigation/resolve_url?prettyPrint=false", postJson = body))
        r.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.startsWith("UC") }
            .also { if (it == null) t.add("resolve_url: no browseId") }
    } catch (e: Exception) {
        t.add("resolve_url: ${e.message}")
        null
    }

    private fun idViaApi(handle: String, apiKey: String, t: Trace): Found? = try {
        val j = JSONObject(http("https://www.googleapis.com/youtube/v3/channels?part=snippet&forHandle=$handle&key=$apiKey"))
        val items = j.optJSONArray("items")
        if (items != null && items.length() > 0) {
            val o = items.getJSONObject(0)
            val th = o.getJSONObject("snippet").optJSONObject("thumbnails")?.optJSONObject("default")?.optString("url")
            Found(o.getString("id"), o.getJSONObject("snippet").optString("title"), th)
        } else {
            t.add("API: no channel for $handle")
            null
        }
    } catch (e: Exception) {
        t.add("API: ${e.message}")
        null
    }

    /** Accepts @handle, channel/playlist URLs, a UC... channel id, or a bare name. */
    fun resolve(input: String, apiKey: String, t: Trace): Channel {
        val s = input.trim()
        require(s.isNotEmpty()) { "Enter a channel link or @handle" }

        Regex("[?&]list=([A-Za-z0-9_-]{10,})").find(s)?.let { m ->
            val id = m.groupValues[1]
            val title = try { rss("https://www.youtube.com/feeds/videos.xml?playlist_id=$id").title } catch (e: Exception) { "" }
            return Channel(id, title.ifBlank { "Playlist" }, null, true)
        }

        var found: Found? = null
        val direct = Regex("UC[A-Za-z0-9_-]{22}").find(s)?.value
        if (direct != null) found = Found(direct, "", null)

        val handle = Regex("@[A-Za-z0-9._-]+").find(s)?.value ?: if (!s.contains("/") && !s.contains(".")) "@" + s.replace(" ", "") else null
        val pageUrl = when {
            s.startsWith("http", true) -> s.substringBefore('?')
            s.contains("youtube.com", true) -> "https://" + s.substringBefore('?')
            handle != null -> "https://www.youtube.com/$handle"
            else -> s
        }

        if (found == null && apiKey.isNotBlank() && handle != null) found = idViaApi(handle, apiKey, t)
        if (found == null) found = pageId(pageUrl, UA_DESKTOP, t)
        if (found == null) found = pageId(pageUrl.replace("://www.", "://m."), UA_MOBILE, t)
        if (found == null) idViaResolveUrl(pageUrl, t)?.let { found = Found(it, "", null) }

        val f = found ?: throw IOException(
            "Couldn't find that channel. Tried: $t. Try the full link, or paste the channel's ID (starts with UC)."
        )
        var title = f.title
        if (title.isBlank()) {
            title = try { rss("https://www.youtube.com/feeds/videos.xml?channel_id=${f.id}").title } catch (e: Exception) { "" }
        }
        return Channel(f.id, title.ifBlank { handle?.removePrefix("@") ?: f.id }, f.thumb)
    }

    // ------------------------------------------------------------------ finding OFFICIAL channels

    class Hit(val id: String, val title: String, val verified: Boolean, val subs: Double, val thumb: String?)

    private fun subsOf(s: String): Double {
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KMB])?\\s*subscribers", RegexOption.IGNORE_CASE).find(s) ?: return 0.0
        val n = m.groupValues[1].toDoubleOrNull() ?: return 0.0
        return n * when (m.groupValues[2].uppercase()) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 }
    }

    /** YouTube's own channel search (filtered to channels): who they are, whether they carry the verified badge, and how big they are. */
    fun searchChannels(query: String, t: Trace): List<Hit> {
        val url = "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8") + "&sp=EgIQAg%3D%3D"
        val html = try { retry(2) { http(url) } } catch (e: Exception) { t.add("search: ${e.message}"); return emptyList() }
        val json = extractJson(html, "ytInitialData") ?: run { t.add("search: no data"); return emptyList() }
        val out = ArrayList<Hit>()
        fun scan(n: Any?) {
            when (n) {
                is JSONObject -> {
                    val c = n.optJSONObject("channelRenderer")
                    if (c != null) {
                        val id = c.optString("channelId")
                        val title = text(c.optJSONObject("title"))
                        if (id.startsWith("UC") && title.isNotBlank()) {
                            val badges = c.optJSONArray("ownerBadges")?.toString() ?: ""
                            val subs = subsOf(c.optJSONObject("subscriberCountText")?.optString("simpleText") ?: "")
                                .takeIf { it > 0 } ?: subsOf(c.optJSONObject("videoCountText")?.optString("simpleText") ?: "")
                            var th = c.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.optJSONObject(0)?.optString("url")
                            if (th != null && th.startsWith("//")) th = "https:$th"
                            out.add(Hit(id, title, badges.contains("VERIFIED"), subs, th))
                        }
                    }
                    val keys = n.keys()
                    while (keys.hasNext()) scan(n.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until n.length()) scan(n.opt(i))
            }
        }
        scan(JSONObject(json))
        return out
    }

    /** Plain YouTube video search (for the in-app search box when something isn't in the library yet). */
    fun searchVideos(query: String): List<Video> {
        val url = "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8") + "&sp=EgIQAQ%3D%3D"
        val html = retry(2) { http(url) }
        val json = extractJson(html, "ytInitialData") ?: return emptyList()
        val out = ArrayList<Video>()
        val seen = HashSet<String>()
        fun scan(n: Any?) {
            if (out.size >= 24) return
            when (n) {
                is JSONObject -> {
                    val v = n.optJSONObject("videoRenderer")
                    if (v != null) {
                        val id = v.optString("videoId")
                        val title = text(v.optJSONObject("title"))
                        if (id.length == 11 && title.isNotBlank() && seen.add(id)) {
                            val who = text(v.optJSONObject("ownerText")).ifBlank { text(v.optJSONObject("longBylineText")) }
                            val dur = videoDuration(v)
                            val base = Video.create(id, "web", title, System.currentTimeMillis(), dur)
                            // the channel name is shown as the series label for one-off results
                            out.add(base.copy(series = who.ifBlank { base.series }, isEpisode = false, isTeaser = false))
                        }
                    }
                    val keys = n.keys()
                    while (keys.hasNext()) scan(n.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until n.length()) scan(n.opt(i))
            }
        }
        scan(JSONObject(json))
        return out
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun sameName(title: String, want: String): Boolean {
        val a = norm(title); val b = norm(want)
        return a.isNotEmpty() && b.isNotEmpty() && (a == b || a.startsWith(b) && a.length <= b.length + 6 || b.startsWith(a) && b.length <= a.length + 6)
    }

    class Official(val channel: Channel, val note: String)

    /**
     * Resolves a channel from the built-in directory. Channels whose handle was checked by hand are trusted once the
     * name matches. Everything else must be the verified-badge channel that YouTube search returns for that name.
     */
    fun resolveOfficial(name: String, handle: String?, id: String?, apiKey: String, t: Trace): Official {
        if (id != null || handle != null) {
            val ch = resolve(id ?: handle!!, apiKey, t)
            if (id != null || sameName(ch.title, name)) return Official(ch, "checked")
            t.add("handle $handle is now \"${ch.title}\", not $name")
        }
        val hits = searchChannels(name, t)
        val best = hits.filter { it.verified && sameName(it.title, name) }.maxByOrNull { it.subs }
        if (best != null) return Official(Channel(best.id, best.title, best.thumb), "verified badge")
        val any = hits.firstOrNull { sameName(it.title, name) }
        throw IOException(
            if (any != null) "\"$name\": the only match has no verified badge, so it may be a fake - not added."
            else "Couldn't confirm an official \"$name\" channel (${t}) - not added."
        )
    }

    // ------------------------------------------------------------------ loading videos

    fun fetchVideos(ch: Channel, apiKey: String, known: Set<String>, full: Boolean, t: Trace): List<Video> {
        warning = ""
        t.progress("Contacting YouTube...")
        if (apiKey.isNotBlank()) {
            try {
                return viaApi(ch, apiKey, known, full, t)
            } catch (e: Exception) {
                warning = "API key problem (${e.message}); used other routes."
                t.add("API: ${e.message}")
            }
        }
        // 1) the RSS feed: only ~15 newest videos but with exact dates
        val feeds = if (ch.isPlaylist) {
            listOf("playlist feed" to "https://www.youtube.com/feeds/videos.xml?playlist_id=${ch.id}")
        } else {
            listOf(
                "channel feed" to "https://www.youtube.com/feeds/videos.xml?channel_id=${ch.id}",
                "uploads feed" to "https://www.youtube.com/feeds/videos.xml?playlist_id=UU${ch.id.substring(2)}",
            )
        }
        var rssList: List<Triple<String, String, Long>> = emptyList()
        t.progress("Reading the channel feed...")
        for ((label, url) in feeds) {
            try {
                val list = retry(2) { rss(url).entries }
                if (list.isNotEmpty()) { rssList = list; break }
                t.add("$label: empty")
            } catch (e: Exception) {
                t.add("$label: ${e.message}")
            }
        }
        // 2) the channel page + its "load more" calls: the whole catalogue, no API key needed
        var web: List<Triple<String, String, Long>> = emptyList()
        try {
            t.progress("Loading the catalogue...")
            web = webCatalog(ch, known, full || known.size < 150, t)
            if (web.isEmpty()) t.add("channel page: no videos found")
        } catch (e: Exception) {
            t.add("channel page: ${e.message}")
        }
        if (web.isEmpty() && rssList.isEmpty()) throw IOException("Couldn't load videos. Tried: $t")
        if (web.isEmpty() && warning.isBlank()) warning = "Only the latest ~15 videos could be loaded (YouTube page blocked). A free API key fixes this."

        val dates = rssList.associate { it.first to it.third }
        val oldest = rssList.minOfOrNull { it.third } ?: System.currentTimeMillis()
        val out = LinkedHashMap<String, Video>()
        web.forEachIndexed { i, (id, title, dur) ->
            out[id] = Video.create(id, ch.id, title, dates[id] ?: (oldest - (i + 1) * 6 * 3_600_000L), dur)
        }
        for ((id, title, pub) in rssList) if (id !in out) out[id] = Video.create(id, ch.id, title, pub)
        return out.values.toList()
    }

    private val tokenRegex = Regex("\"continuationCommand\":\\{\"token\":\"([^\"]+)\"")

    /** Walks the channel's /videos page and its continuation pages. Returns (id, title) newest first. */
    private fun webCatalog(ch: Channel, known: Set<String>, full: Boolean, t: Trace): List<Triple<String, String, Long>> {
        val url = if (ch.isPlaylist) "https://www.youtube.com/playlist?list=${ch.id}"
        else "https://www.youtube.com/playlist?list=UU${ch.id.substring(2)}"
        val html = retry(2) { http(url) }
        val key = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
        val ver = Regex("\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: "2.20250101.00.00"
        val found = LinkedHashMap<String, Pair<String, Long>>()
        val json = extractJson(html, "ytInitialData") ?: return emptyList()
        walk(JSONObject(json), found)
        var token = tokenRegex.findAll(json).lastOrNull()?.groupValues?.get(1)
        var pages = 0
        while (token != null && pages < 80) {
            pages++
            val body = JSONObject().put(
                "context",
                JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", ver).put("hl", "en"))
            ).put("continuation", token).toString()
            val resp = try {
                retry(2) { http("https://www.youtube.com/youtubei/v1/browse?key=$key&prettyPrint=false", postJson = body) }
            } catch (e: Exception) {
                break // keep what we have
            }
            val before = found.size
            val newIds = LinkedHashMap<String, Pair<String, Long>>()
            walk(JSONObject(resp), newIds)
            var anyNew = false
            for ((id, td) in newIds) { if (id !in found) { found[id] = td; if (id !in known) anyNew = true } }
            if (found.size == before) break
            t.progress("Loading the catalogue... ${found.size} videos so far")
            token = tokenRegex.findAll(resp).lastOrNull()?.groupValues?.get(1)
            if (!full && !anyNew) break
        }
        return found.entries.map { Triple(it.key, it.value.first, it.value.second) }
    }

    private fun viaApi(ch: Channel, apiKey: String, known: Set<String>, full: Boolean, tr: Trace): List<Video> {
        val pid = if (ch.isPlaylist) ch.id else "UU" + ch.id.substring(2)
        val out = ArrayList<Video>()
        val durs = HashMap<String, Long>()
        val newIds = ArrayList<String>()
        var token: String? = null
        var pages = 0
        do {
            val url = "https://www.googleapis.com/youtube/v3/playlistItems?part=snippet&maxResults=50" +
                "&playlistId=$pid&key=$apiKey" + (token?.let { "&pageToken=$it" } ?: "")
            val j = JSONObject(http(url))
            val items = j.getJSONArray("items")
            var newOnPage = 0
            for (i in 0 until items.length()) {
                val sn = items.getJSONObject(i).getJSONObject("snippet")
                val t = sn.optString("title")
                if (t == "Private video" || t == "Deleted video" || t.isBlank()) continue
                val vid = sn.getJSONObject("resourceId").getString("videoId")
                if (vid !in known) newOnPage++
                out.add(Video.create(vid, ch.id, t, parseDate(sn.optString("publishedAt"))))
                if (vid !in durs) newIds.add(vid)
            }
            token = j.optString("nextPageToken").ifBlank { null }
            pages++
            tr.progress("Loading the catalogue... ${out.size} videos so far")
            if (!full && newOnPage == 0) break
        } while (token != null && pages < 60)
        // durations (ISO 8601, e.g. PT42M10S) decide episode vs. teaser
        for (chunk in newIds.chunked(50)) {
            try {
                val j = JSONObject(http("https://www.googleapis.com/youtube/v3/videos?part=contentDetails&id=${chunk.joinToString(",")}&key=$apiKey"))
                val a = j.getJSONArray("items")
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    durs[o.getString("id")] = isoSeconds(o.getJSONObject("contentDetails").optString("duration"))
                }
            } catch (e: Exception) { }
        }
        return out.map { if (durs[it.id] != null && durs[it.id]!! > 0) Video.create(it.id, it.channelId, it.title, it.published, durs[it.id]!!) else it }
    }

    private fun isoSeconds(d: String): Long {
        val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").find(d) ?: return 0
        return (m.groupValues[1].toLongOrNull() ?: 0) * 3600 + (m.groupValues[2].toLongOrNull() ?: 0) * 60 + (m.groupValues[3].toLongOrNull() ?: 0)
    }

    // ---- last resort: read the video list from the channel's own web page

    private fun extractJson(html: String, marker: String): String? {
        var i = html.indexOf(marker)
        if (i < 0) return null
        i = html.indexOf('{', i)
        if (i < 0) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (j in i until html.length) {
            val ch = html[j]
            if (inStr) {
                if (esc) { esc = false } else if (ch == '\\') { esc = true } else if (ch == '"') { inStr = false }
            } else {
                if (ch == '"') { inStr = true }
                else if (ch == '{') { depth++ }
                else if (ch == '}') { depth--; if (depth == 0) return html.substring(i, j + 1) }
            }
        }
        return null
    }

    private fun text(o: JSONObject?): String {
        if (o == null) return ""
        val simple = o.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = o.optJSONArray("runs")
        if (runs != null && runs.length() > 0) return runs.optJSONObject(0)?.optString("text") ?: ""
        return o.optString("content")
    }

    private val timeRegex = Regex("^(?:(\\d+):)?(\\d{1,2}):(\\d{2})$")

    private fun parseClock(t: String): Long {
        val m = timeRegex.find(t.trim()) ?: return 0
        val h = m.groupValues[1].toLongOrNull() ?: 0
        return h * 3600 + m.groupValues[2].toLong() * 60 + m.groupValues[3].toLong()
    }

    /** Duration in seconds from the specific fields YouTube uses (never from random text). */
    private fun videoDuration(v: JSONObject): Long {
        v.optString("lengthSeconds").toLongOrNull()?.let { return it }
        parseClock(v.optJSONObject("lengthText")?.optString("simpleText") ?: "").let { if (it > 0) return it }
        val ov = v.optJSONArray("thumbnailOverlays")
        if (ov != null) for (i in 0 until ov.length()) {
            val t = ov.optJSONObject(i)?.optJSONObject("thumbnailOverlayTimeStatusRenderer")?.optJSONObject("text")?.optString("simpleText")
            if (t != null) parseClock(t).let { if (it > 0) return it }
        }
        return 0
    }

    /** New-style lockup cards: the length is a badge text like "42:10" inside the thumbnail overlays. */
    private fun lockupDuration(n: Any?): Long {
        when (n) {
            is JSONObject -> {
                val badge = n.optJSONObject("thumbnailBadgeViewModel")
                if (badge != null) parseClock(badge.optString("text")).let { if (it > 0) return it }
                val keys = n.keys()
                while (keys.hasNext()) { val d = lockupDuration(n.opt(keys.next())); if (d > 0) return d }
            }
            is JSONArray -> for (i in 0 until n.length()) { val d = lockupDuration(n.opt(i)); if (d > 0) return d }
        }
        return 0
    }

    private fun walk(n: Any?, out: LinkedHashMap<String, Pair<String, Long>>) {
        when (n) {
            is JSONObject -> {
                for (key in listOf("videoRenderer", "playlistVideoRenderer")) {
                    val v = n.optJSONObject(key)
                    if (v != null) {
                        val id = v.optString("videoId")
                        val title = text(v.optJSONObject("title"))
                        if (id.length == 11 && title.isNotBlank() && id !in out) out[id] = title to videoDuration(v)
                    }
                }
                val l = n.optJSONObject("lockupViewModel")
                if (l != null && l.optString("contentType").contains("VIDEO")) {
                    val id = l.optString("contentId")
                    val title = text(l.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")?.optJSONObject("title"))
                    if (id.length == 11 && title.isNotBlank() && id !in out) out[id] = title to lockupDuration(l.optJSONObject("contentImage"))
                }
                val keys = n.keys()
                while (keys.hasNext()) walk(n.opt(keys.next()), out)
            }
            is JSONArray -> for (i in 0 until n.length()) walk(n.opt(i), out)
        }
    }

    private fun pageVideos(ch: Channel): List<Video> {
        val url = if (ch.isPlaylist) "https://www.youtube.com/playlist?list=${ch.id}" else "https://www.youtube.com/channel/${ch.id}/videos"
        val html = http(url)
        val json = extractJson(html, "ytInitialData") ?: return emptyList()
        val found = LinkedHashMap<String, Pair<String, Long>>()
        walk(JSONObject(json), found)
        val now = System.currentTimeMillis()
        // the page lists newest first and gives no exact dates: keep that order with synthetic timestamps
        return found.entries.mapIndexed { i, (id, td) -> Video.create(id, ch.id, td.first, now - i * 3_600_000L, td.second) }
    }
}
