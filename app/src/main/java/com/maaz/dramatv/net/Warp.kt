package com.maaz.dramatv.net

import com.wireguard.crypto.KeyPair
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Registers a free Cloudflare WARP device (no account) and returns a ready WireGuard config.
 * Note: WARP normally exits in your own country, so it won't unlock geo-blocked videos.
 */
object Warp {
    /** Blocking; run off the main thread. Throws with a readable message on failure. */
    fun createConfig(): String {
        val kp = KeyPair()
        val priv = kp.privateKey.toBase64()
        val pub = kp.publicKey.toBase64()
        val tos = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val body = JSONObject().put("key", pub).put("install_id", "").put("fcm_token", "").put("tos", tos)
            .put("model", "Android").put("serial_number", "").put("locale", "en_US").toString()
        val c = URL("https://api.cloudflareclient.com/v0a2158/reg").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "okhttp/3.12.1")
        c.setRequestProperty("CF-Client-Version", "a-6.3-1922")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val text = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code >= 400) throw IllegalStateException("Cloudflare said HTTP $code")
        val cfg = JSONObject(text).getJSONObject("config")
        val peer = cfg.getJSONArray("peers").getJSONObject(0)
        val addr = cfg.getJSONObject("interface").getJSONObject("addresses")
        val v4 = addr.getString("v4")
        val v6 = addr.optString("v6")
        val endpoint = peer.optJSONObject("endpoint")?.optString("host")?.ifBlank { null } ?: "engage.cloudflareclient.com:2408"
        return buildString {
            append("[Interface]\n")
            append("PrivateKey = $priv\n")
            append("Address = $v4/32" + (if (v6.isNotBlank()) ", $v6/128" else "") + "\n")
            append("DNS = 1.1.1.1\n")
            append("MTU = 1280\n\n")
            append("[Peer]\n")
            append("PublicKey = ${peer.getString("public_key")}\n")
            append("AllowedIPs = 0.0.0.0/0, ::/0\n")
            append("Endpoint = $endpoint\n")
        }
    }
}
