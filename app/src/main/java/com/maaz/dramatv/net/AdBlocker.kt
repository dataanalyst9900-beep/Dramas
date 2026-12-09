package com.maaz.dramatv.net

import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.maaz.dramatv.data.Repo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayInputStream

/**
 * Request-level ad / tracker blocker for every page this app loads in its WebView.
 *
 * It blocks third-party ad networks and trackers (host list below + your own custom list).
 * It deliberately does NOT target YouTube's own in-stream ads: those are part of the YouTube
 * embedded player, and stripping them would break YouTube's terms. See README.
 */
object AdBlocker {
    val blocked = MutableStateFlow(0)

    private val builtIn = setOf(
        "adnxs.com", "adsrvr.org", "advertising.com", "taboola.com", "outbrain.com", "criteo.com",
        "criteo.net", "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com",
        "scorecardresearch.com", "quantserve.com", "moatads.com", "adform.net", "smartadserver.com",
        "amazon-adsystem.com", "media.net", "popads.net", "popcash.net", "propellerads.com",
        "exoclick.com", "juicyads.com", "adsterra.com", "revcontent.com", "mgid.com", "yieldmo.com",
        "33across.com", "sharethrough.com", "teads.tv", "zedo.com", "serving-sys.com", "bidswitch.net",
        "contextweb.com", "lijit.com", "sovrn.com", "hotjar.com", "mixpanel.com", "segment.io",
        "adcolony.com", "applovin.com", "chartboost.com", "inmobi.com", "unityads.unity3d.com",
        "ads.yahoo.com", "analytics.yahoo.com", "bat.bing.com", "ads.linkedin.com", "ads.twitter.com",
    )

    private var cachedFor = ""
    private var cachedSet: Set<String> = emptySet()

    private fun custom(): Set<String> {
        val raw = Repo.customDomains.value
        if (raw != cachedFor) {
            cachedFor = raw
            cachedSet = raw.split('\n', ',', ' ', ';')
                .map { it.trim().lowercase().removePrefix("http://").removePrefix("https://").substringBefore('/') }
                .filter { it.contains('.') }
                .toSet()
        }
        return cachedSet
    }

    fun isBlocked(host: String?): Boolean {
        if (host == null || !Repo.adBlock.value) return false
        val h = host.lowercase()
        val extra = custom()
        var d = h
        while (true) {
            if (d in builtIn || d in extra) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
            if (!d.contains('.')) return false
        }
    }

    fun intercept(host: String?): WebResourceResponse? {
        if (!isBlocked(host)) return null
        blocked.update { it + 1 }
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }
}

class BlockingClient : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
        AdBlocker.intercept(request?.url?.host)

    // Never let the player page navigate away (logo clicks, "watch on YouTube", pop-ups ...).
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
}

class QuietChromeClient : WebChromeClient()
