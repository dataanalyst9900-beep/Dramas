package com.maaz.dramatv.data

import android.text.Html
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
 * Fetches channel info and video lists.
 *  - With a free YouTube Data API key: the channel's full upload history (paged, 50 per call).
 *  - Without a key: the public RSS feed (latest ~15 uploads, accumulated over time).
 */
object YouTube {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /** Set when the API key failed and we fell back to RSS, so the UI can tell the user. */
    @Volatile
    var warning: String = ""

    private fun http(url: String, consentCookie: Boolean = false): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 25000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        if (consentCookie) c.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code >= 400) throw IOException("HTTP $code" + apiMessage(body))
        return body
    }

    private fun apiMessage(body: String): String = try {
        " - " + JSONObject(body).getJSONObject("error").getString("message")
    } catch (e: Exception) {
        ""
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

    private class Feed(val title: String, val entries: List<Triple<String, String, Long>>)

    private fun rss(url: String): Feed {
        val xml = http(url)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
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

    /** Accepts @handle, channel/playlist URLs, a UC... channel id, or a bare name. */
    fun resolve(input: String, apiKey: String): Channel {
        val s = input.trim()
        require(s.isNotEmpty()) { "Enter a channel link or @handle" }

        Regex("[?&]list=([A-Za-z0-9_-]{10,})").find(s)?.let { m ->
            val id = m.groupValues[1]
            val feed = rss("https://www.youtube.com/feeds/videos.xml?playlist_id=$id")
            return Channel(id, feed.title.ifBlank { "Playlist $id" }, null, true)
        }

        var found: String? = Regex("UC[A-Za-z0-9_-]{22}").find(s)?.value
        var title = ""
        var thumb: String? = null

        if (found == null) {
            val pageUrl = when {
                s.startsWith("http", true) -> s.substringBefore('?')
                s.startsWith("@") -> "https://www.youtube.com/$s"
                s.contains("youtube.com", true) -> "https://" + s.substringBefore('?')
                else -> "https://www.youtube.com/@" + s.replace(" ", "")
            }
            val html = try { http(pageUrl, true) } catch (e: Exception) { "" }
            found = Regex("<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})")
                .find(html)?.groupValues?.get(1)
                ?: Regex("\"externalId\":\"(UC[A-Za-z0-9_-]{22})\"").find(html)?.groupValues?.get(1)
                ?: Regex("\"channelId\":\"(UC[A-Za-z0-9_-]{22})\"").find(html)?.groupValues?.get(1)
            title = meta(html, "og:title")
            thumb = meta(html, "og:image").ifBlank { null }

            if (found == null && apiKey.isNotBlank()) {
                val handle = Regex("@[A-Za-z0-9._-]+").find(s)?.value ?: ("@" + s)
                val j = JSONObject(
                    http("https://www.googleapis.com/youtube/v3/channels?part=snippet&forHandle=$handle&key=$apiKey")
                )
                val items = j.optJSONArray("items")
                if (items != null && items.length() > 0) {
                    val it0 = items.getJSONObject(0)
                    found = it0.getString("id")
                    title = it0.getJSONObject("snippet").optString("title")
                }
            }
        }

        val cid = found ?: throw IOException(
            "Couldn't find that channel. Try the full link, e.g. https://www.youtube.com/@ARYDigital"
        )
        if (title.isBlank()) {
            title = try { rss("https://www.youtube.com/feeds/videos.xml?channel_id=$cid").title } catch (e: Exception) { "" }
        }
        return Channel(cid, title.ifBlank { cid }, thumb, false)
    }

    fun fetchVideos(ch: Channel, apiKey: String, known: Set<String>, full: Boolean): List<Video> {
        warning = ""
        if (apiKey.isNotBlank()) {
            try {
                return viaApi(ch, apiKey, known, full)
            } catch (e: Exception) {
                warning = "API key problem (${e.message}); used RSS instead (latest 15 videos only)."
            }
        }
        val url = if (ch.isPlaylist) {
            "https://www.youtube.com/feeds/videos.xml?playlist_id=${ch.id}"
        } else {
            "https://www.youtube.com/feeds/videos.xml?channel_id=${ch.id}"
        }
        return rss(url).entries.map { (id, title, pub) -> Video.create(id, ch.id, title, pub) }
    }

    private fun viaApi(ch: Channel, apiKey: String, known: Set<String>, full: Boolean): List<Video> {
        val pid = if (ch.isPlaylist) ch.id else "UU" + ch.id.substring(2)
        val out = ArrayList<Video>()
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
            }
            token = j.optString("nextPageToken").ifBlank { null }
            pages++
            if (!full && newOnPage == 0) break
        } while (token != null && pages < 60)
        return out
    }
}
