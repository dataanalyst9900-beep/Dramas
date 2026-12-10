package com.maaz.dramatv.net

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * Optional SOCKS5 / HTTP proxy for everything MyTV loads (video, thumbnails, lookups).
 * Works over plain TCP, so it keeps working on internet providers that block WireGuard (UDP).
 * Accepts "socks5://host:port", "http://host:port" or just "host:port" (taken as SOCKS5).
 */
object ProxyManager {
    @Volatile var current: Proxy? = null
        private set

    fun parse(s: String): Proxy? {
        val t = s.trim()
        if (t.isEmpty()) return null
        val http = t.startsWith("http://", true) || t.startsWith("https://", true)
        val rest = t.substringAfter("://", t)
        val host = rest.substringBeforeLast(":", "").ifBlank { return null }
        val port = rest.substringAfterLast(":", "").trim().toIntOrNull() ?: return null
        return Proxy(if (http) Proxy.Type.HTTP else Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host, port))
    }

    fun apply(s: String) {
        val p = parse(s)
        current = p
        val old = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> {
                val h = uri?.host ?: return listOf(Proxy.NO_PROXY)
                val lan = h == "localhost" || h.startsWith("127.") || h.startsWith("192.168.") || h.startsWith("10.") || h.startsWith("172.")
                val px = current
                return if (px != null && !lan) listOf(px) else (old?.select(uri) ?: listOf(Proxy.NO_PROXY))
            }
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
        })
    }

    /** Which country does the world see when going through the proxy? */
    fun test(): String {
        if (current == null) return "No proxy entered, so this went direct (your normal connection). Type a proxy above first."
        return try {
        val u = java.net.URL("https://ipwho.is/")
        val c = (current?.let { u.openConnection(it) } ?: u.openConnection()) as java.net.HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 12000
        val j = org.json.JSONObject(c.inputStream.bufferedReader().readText())
        "Works. Appearing from ${j.optString("country")} (${j.optString("ip")})"
    } catch (e: Exception) { "Failed: ${e.message}" }
    }
}
