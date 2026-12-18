package com.maaz.dramatv.data

import org.json.JSONObject
import java.io.File

/**
 * The shared, already-filtered video list for the top channels. A scheduled job on GitHub builds it a few times a day
 * (episodes sorted from teasers, durations checked) and publishes one small file; every app just downloads that
 * file instead of crawling YouTube itself.
 */
object Catalog {
    private const val URL_RAW = "https://raw.githubusercontent.com/dataanalyst9900-beep/Dramas/data/catalog.json"
    private const val URL_CDN = "https://cdn.jsdelivr.net/gh/dataanalyst9900-beep/Dramas@data/catalog.json"

    @Volatile private var json: JSONObject? = null
    @Volatile private var triedAt = 0L

    private fun file() = YouTube.ctx?.let { File(it.filesDir, "catalog.json") }

    private fun parse(text: String): JSONObject? = try {
        JSONObject(text).takeIf { it.optInt("v") == 1 && it.has("videos") }
    } catch (e: Exception) { null }

    /** Reads the saved copy (instant), and downloads a fresh one when it is older than [maxAgeMs]. */
    @Synchronized
    fun ensure(maxAgeMs: Long = 3 * 3600 * 1000L): Boolean {
        if (json == null) json = try { file()?.takeIf { it.exists() }?.readText()?.let { parse(it) } } catch (e: Exception) { null }
        val age = System.currentTimeMillis() - (json?.optLong("t") ?: 0L)
        if (json != null && age < maxAgeMs) return true
        if (System.currentTimeMillis() - triedAt < 10 * 60 * 1000L) return json != null   // don't hammer when offline
        triedAt = System.currentTimeMillis()
        for (u in listOf(URL_RAW, URL_CDN)) {
            try {
                val text = YouTube.getText(u)
                val j = parse(text) ?: continue
                json = j
                try { file()?.writeText(text) } catch (e: Exception) { }
                return true
            } catch (e: Exception) { }
        }
        return json != null
    }

    class Entry(val id: String, val title: String, val thumb: String?, val cat: String, val subs: Long)

    /** Every channel the shared catalogue carries (the built-in top lists), with subscriber counts for the Popular sort. */
    fun entries(): List<Entry> {
        val a = json?.optJSONArray("channels") ?: return emptyList()
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Entry(o.getString("id"), o.optString("title", o.optString("name")), o.optString("thumb").ifBlank { null }, o.optString("cat", "Dramas"), o.optLong("subs"))
        }
    }

    fun subsOf(id: String): Long = entries().firstOrNull { it.id == id }?.subs ?: 0L

    fun hasChannel(id: String): Boolean {
        val a = json?.optJSONArray("channels") ?: return false
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") == id) return true
        return false
    }

    fun videosFor(channelId: String): List<Video> {
        val a = json?.optJSONArray("videos") ?: return emptyList()
        val out = ArrayList<Video>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("c") != channelId) continue
            val f = o.optInt("f")
            out.add(
                Video.restore(
                    o.getString("i"), channelId, o.getString("t"), o.optLong("p"), o.optLong("d"),
                    o.getString("s"), o.getString("k"), if (o.has("e")) o.getInt("e") else null,
                    f and 1 != 0, f and 2 != 0,
                )
            )
        }
        return out
    }
}
