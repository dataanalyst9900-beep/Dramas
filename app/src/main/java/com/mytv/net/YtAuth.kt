package com.mytv.net

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Signs the TV in to YouTube with Google's "enter a code on another device" flow (what SmartTube does).
 * A signed-in connection is not asked to prove it isn't a bot.
 */
object YtAuth {
    private const val CID = "861556708454-d6dlm3lh05idd8npek18k6be8ba3oc68.apps.googleusercontent.com"
    private const val CS = "SboVhoG9s0rNafixCSGGKXAT"
    const val TV_UA = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
    private const val TV_VER = "7.20250219.14.00"
    private const val TOKEN = "https://www.youtube.com/o/oauth2/token"

    private lateinit var app: Context
    fun init(c: Context) { app = c.applicationContext }
    private fun p() = app.getSharedPreferences("dramatv", Context.MODE_PRIVATE)

    class Code(val userCode: String, val url: String, val deviceCode: String, val interval: Int, val expiresIn: Int)

    fun signedIn() = ::app.isInitialized && !p().getString("ytRefresh", null).isNullOrBlank()
    fun signOut() { p().edit().remove("ytRefresh").remove("ytAccess").remove("ytExp").apply() }

    private fun post(url: String, body: JSONObject, ua: String = TV_UA, auth: String? = null): Pair<Int, JSONObject> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", ua)
        if (auth != null) c.setRequestProperty("Authorization", "Bearer $auth")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        return code to (try { JSONObject(txt) } catch (e: Exception) { JSONObject() })
    }

    /** Step 1: ask for a code to show on screen. Blocking. */
    fun begin(): Code {
        val (c, j) = post("https://www.youtube.com/o/oauth2/device/code", JSONObject()
            .put("client_id", CID).put("scope", "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content")
            .put("device_id", java.util.UUID.randomUUID().toString().replace("-", "")).put("device_model", "ytlr::"))
        if (c != 200 || !j.has("user_code")) throw IllegalStateException("Couldn't start sign-in ($c)")
        return Code(j.getString("user_code"), j.optString("verification_url", "https://www.google.com/device"),
            j.getString("device_code"), j.optInt("interval", 5).coerceAtLeast(5), j.optInt("expires_in", 1800))
    }

    /** Step 2: true once the person has approved the code. Blocking. */
    fun poll(code: Code): Boolean {
        val (_, j) = post(TOKEN, JSONObject().put("client_id", CID).put("client_secret", CS)
            .put("code", code.deviceCode).put("grant_type", "http://oauth.net/grant_type/device/1.0"))
        if (!j.has("access_token")) return false
        save(j)
        return true
    }

    private fun save(j: JSONObject) {
        val e = p().edit().putString("ytAccess", j.getString("access_token"))
            .putLong("ytExp", System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 120) * 1000)
        if (j.has("refresh_token")) e.putString("ytRefresh", j.getString("refresh_token"))
        e.apply()
    }

    /** A valid access token, refreshed when it has run out; null if not signed in. */
    @Synchronized fun token(): String? {
        if (!signedIn()) return null
        val acc = p().getString("ytAccess", null)
        if (acc != null && System.currentTimeMillis() < p().getLong("ytExp", 0)) return acc
        val (c, j) = post(TOKEN, JSONObject().put("client_id", CID).put("client_secret", CS)
            .put("refresh_token", p().getString("ytRefresh", "")).put("grant_type", "refresh_token"))
        if (c == 200 && j.has("access_token")) { save(j); return j.getString("access_token") }
        if (c == 400 || c == 401) signOut()      // the sign-in was revoked
        return null
    }

    /** Plays through YouTube's TV client while signed in. Returns null when this video has nothing usable there. */
    fun resolveTv(videoId: String): Extractor.Resolved? {
        val tok = token() ?: return null
        val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
            .put("context", JSONObject().put("client", JSONObject().put("clientName", "TVHTML5").put("clientVersion", TV_VER).put("hl", "en").put("gl", "PK")))
        val (_, j) = post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", body, auth = tok)
        val st = j.optJSONObject("playabilityStatus")
        val sd = j.optJSONObject("streamingData")
        if (sd == null) throw IllegalStateException(st?.optString("reason")?.takeIf { it.isNotBlank() } ?: "YouTube returned no streams")
        val hls = sd.optString("hlsManifestUrl")
        if (hls.isNotBlank()) return Extractor.Resolved(hls, null, "LIVE", null, true, TV_UA)
        val fm = sd.optJSONArray("formats")
        var best: JSONObject? = null
        if (fm != null) for (i in 0 until fm.length()) {
            val f = fm.getJSONObject(i)
            if (f.optString("url").isBlank() || !f.optString("mimeType").startsWith("video/mp4")) continue
            if (best == null || f.optInt("height") > best.optInt("height")) best = f
        }
        best ?: return null
        val url = Extractor.unthrottle(videoId, best.getString("url"))
        return Extractor.Resolved(url, null, "${best.optInt("height")}p", null, false, TV_UA)
    }
}
