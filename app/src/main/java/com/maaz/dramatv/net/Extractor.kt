package com.maaz.dramatv.net

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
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
object Extractor {
    class Resolved(val video: String, val audio: String?, val label: String)

    @Volatile private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                NewPipe.init(HttpDownloader(), Localization("en", "US"), ContentCountry("US"))
                ready = true
            }
        }
    }

    /** Blocking; call from a background thread. Throws if nothing playable is found. */
    fun resolve(videoId: String): Resolved {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        // best separate video (up to 1080p) + best audio gives the best picture
        val vo = info.videoOnlyStreams.filter { it.isUrl && it.format == MediaFormat.MPEG_4 && it.height <= 1080 }.maxByOrNull { it.height }
        val au = info.audioStreams.filter { it.isUrl && it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
        if (vo != null && au != null) return Resolved(vo.content, au.content, "${vo.height}p")
        val prog = info.videoStreams.filter { it.isUrl }.maxByOrNull { it.height }
        if (prog != null) return Resolved(prog.content, null, "${prog.height}p")
        throw IllegalStateException("No playable stream found")
    }
}
