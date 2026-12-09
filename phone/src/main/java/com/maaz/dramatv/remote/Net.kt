package com.maaz.dramatv.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL

data class Conn(val host: String, val pin: String)

private const val PORT = 8765

/** Calls the TV's API. GET when [body] is null, POST otherwise. */
suspend fun api(conn: Conn, action: String, body: JSONObject? = null, query: String = ""): JSONObject =
    withContext(Dispatchers.IO) {
        val url = URL("http://${conn.host}:$PORT/api/${conn.pin}/$action" + if (query.isNotEmpty()) "?$query" else "")
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 150000
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        if (code == 401) throw IOException("Wrong PIN")
        val text = (if (code >= 400) c.errorStream else c.inputStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        JSONObject(text)
    }

/** Finds TVs running DramaTV on the same Wi-Fi (mDNS / NSD). */
class TvFinder(ctx: Context, private val onFound: (String, String) -> Unit) {
    private val nsd = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onServiceFound(s: NsdServiceInfo) {
            try {
                nsd.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val h = i.host
                        if (h is Inet4Address) onFound(i.serviceName, h.hostAddress ?: return)
                    }
                })
            } catch (e: Exception) { }
        }
        override fun onServiceLost(s: NsdServiceInfo) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
    }

    fun start() {
        try { nsd.discoverServices("_dramatv._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) } catch (e: Exception) { }
    }

    fun stop() {
        try { nsd.stopServiceDiscovery(listener) } catch (e: Exception) { }
    }
}
