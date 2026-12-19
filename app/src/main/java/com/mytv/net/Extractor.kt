package com.mytv.net

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.net.HttpURLConnection
import java.net.URL

const val STREAM_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

private class HttpDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val c = URL(request.url()).openConnection() as HttpURLConnection
        c.requestMethod = request.httpMethod()
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", STREAM_UA)
        for ((k, vs) in request.headers()) {
            c.setRequestProperty(k, vs.firstOrNull() ?: "")
            vs.drop(1).forEach { c.addRequestProperty(k, it) }
        }
        val data = request.dataToSend()
        if (data != null) {
            c.doOutput = true
            c.outputStream.use { it.write(data) }
        }
        val code = c.responseCode
        if (code == 429) throw ReCaptchaException("YouTube asked for a captcha", request.url())
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        val headers = HashMap<String, List<String>>()
        for ((k, v) in c.headerFields) if (k != null) headers[k] = v
        return Response(code, c.responseMessage ?: "", headers, body, c.url.toString())
    }
}

/** Finds directly playable stream addresses for a YouTube video id (what NewPipe does). */
/** YouTube's preview sprite sheets ("storyboards"): small frames of the video used for the seek-bar preview. */
class Storyboard(
    val urls: List<String>,
    val frameW: Int,
    val frameH: Int,
    val count: Int,
    val msPerFrame: Int,
    val perRow: Int,
    val perCol: Int,
) {
    /** Which sprite page and which cell (column, row) show the frame at [posMs]. */
    fun cell(posMs: Long): IntArray {
        val perPage = perRow * perCol
        val n = (posMs / msPerFrame).toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
        val page = (n / perPage).coerceAtMost(urls.size - 1)
        val inPage = n % perPage
        return intArrayOf(page, inPage % perRow, inPage / perRow)
    }
}

object Extractor {
    @Volatile var lastPlayNote = ""
    @Volatile var lastResolveNote = ""

    /** Stream addresses are tied to the YouTube client that asked for them (the "c" part); each expects that client's headers. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun httpFor(uri: android.net.Uri): androidx.media3.datasource.DefaultHttpDataSource.Factory {
        val c = (uri.getQueryParameter("c") ?: "").uppercase()
        val ua = when {
            c == "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            c == "ANDROID" -> "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
            c == "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            c.startsWith("TV") -> "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            else -> STREAM_UA
        }
        val h = HashMap<String, String>()
        if (c.startsWith("WEB") || c.startsWith("MWEB") || c.isEmpty()) { h["Origin"] = "https://www.youtube.com"; h["Referer"] = "https://www.youtube.com/" }
        return androidx.media3.datasource.DefaultHttpDataSource.Factory().setUserAgent(ua).setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(h).setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000)
    }

    class Resolved(val video: String, val audio: String?, val label: String, val story: Storyboard?, val hls: Boolean = false, val ua: String = STREAM_UA)

    /** Plain-language reason a video could not be opened. */
    fun explain(e: Throwable): String = when (e) {
        is GeographicRestrictionException -> "the uploader has blocked this video in your country, so it can't be played from here"
        is SignInConfirmNotBotException -> "YouTube wants this connection to prove it isn't a bot. Sign in under Settings > General > YouTube sign-in to fix this"
        is AgeRestrictedContentException -> "the video is age-restricted"
        is PrivateContentException -> "the video is private"
        is ContentNotAvailableException -> "the video isn't available (${e.message ?: "unknown reason"})"
        is ReCaptchaException -> "YouTube asked for a captcha on this connection"
        else -> (e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName).take(160)
    }

    @Volatile private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                NewPipe.init(HttpDownloader(), Localization("en", "US"), ContentCountry("PK"))
                org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor.setPoTokenProvider(PoToken)
                ready = true
            }
        }
    }

    /** Undoes YouTube's speed-limiting scramble in a stream address, so it plays at full speed. */
    fun unthrottle(videoId: String, url: String): String {
        init()
        return try {
            org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, url)
        } catch (e: Throwable) { url }
    }

    private class Cached(val r: Resolved, val at: Long)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()
    private val events = java.util.ArrayDeque<String>()

    /** A short rolling log, shown in Settings so a failure can be understood afterwards. */
    @Synchronized fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        events.addFirst("$t  $msg"); while (events.size > 12) events.removeLast()
    }
    @Synchronized fun logText(): String = events.joinToString("\n")

    fun isBotCheck(e: Throwable): Boolean {
        var x: Throwable? = e
        while (x != null) {
            if (x is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException) return true
            val m = x.message ?: ""
            if (m.contains("not a bot", true) || m.contains("confirm you", true) || m.contains("HTTP 403") || m.contains("403")) return true
            x = x.cause
        }
        return false
    }

    /** Throw away a remembered lookup (its address was refused). */
    fun forget(videoId: String) { cache.remove(videoId) }

    /** Blocking; call from a background thread. Throws if nothing playable is found. */
    fun resolve(videoId: String): Resolved {
        cache[videoId]?.let { if (System.currentTimeMillis() - it.at < 25 * 60_000L) { log("$videoId: reused a recent lookup"); return it.r } }
        try {
            val r = resolveStd(videoId)
            lastResolveNote = "last lookup ok (${r.label})"
            log("$videoId: ok ${r.label}")
            cache[videoId] = Cached(r, System.currentTimeMillis())
            return r
        } catch (e: Throwable) {
            lastResolveNote = "last lookup failed: " + explain(e)
            if (e !is InterruptedException && e !is kotlinx.coroutines.CancellationException) log("$videoId: failed, " + explain(e).take(70))
            if (isBotCheck(e)) PoToken.invalidate()
            throw e
        }
    }

    private fun resolveStd(videoId: String): Resolved {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        // best separate video (up to 1080p) + best audio gives the best picture
        val story = try {
            val l = info.previewFrames.filter { it.urls.isNotEmpty() && it.durationPerFrame > 0 && it.framesPerPageX > 0 && it.framesPerPageY > 0 }
            (l.filter { it.frameWidth in 120..360 }.maxByOrNull { it.frameWidth } ?: l.minByOrNull { it.frameWidth })?.let {
                Storyboard(it.urls, it.frameWidth, it.frameHeight, it.totalCount, it.durationPerFrame, it.framesPerPageX, it.framesPerPageY)
            }
        } catch (e: Exception) { null }
        // a live broadcast has no separate files: YouTube serves it as an HLS playlist
        val isLiveStream = info.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM
        val live = if (isLiveStream) try { info.hlsUrl } catch (e: Exception) { null } else null
        if (!live.isNullOrBlank()) return Resolved(live, null, "LIVE", null, true)
        val vo = info.videoOnlyStreams.filter { it.isUrl && it.format == MediaFormat.MPEG_4 && it.height <= 1080 }.maxByOrNull { it.height }
        val au = info.audioStreams.filter { it.isUrl && it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
        if (vo != null && au != null) return Resolved(vo.content, au.content, "${vo.height}p", story)
        val prog = info.videoStreams.filter { it.isUrl }.maxByOrNull { it.height }
        if (prog != null) return Resolved(prog.content, null, "${prog.height}p", story)
        throw IllegalStateException("No playable stream found")
    }
}
