package com.maaz.dramatv.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.dramaSeries
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * LAN HTTP server that lives as long as the app is open.
 *  - JSON API at /api/<PIN>/<action>  (used by the MyTV Remote phone app)
 *  - A simple web page at /<PIN>       (works from any phone browser)
 * The PIN is stored on the TV and can be regenerated in the app. Also announced via mDNS (_mytv._tcp)
 * so the phone app can find the TV automatically.
 */
object RemoteHost {
    const val PORT = 8765
    @Volatile private var started = false
    private var server: ServerSocket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    fun start(ctx: Context) {
        if (started) return
        started = true
        thread(name = "remote-server", isDaemon = true) {
            try {
                val ss = ServerSocket(PORT)
                server = ss
                while (!ss.isClosed) {
                    val s = try { ss.accept() } catch (e: Exception) { break }
                    thread(isDaemon = true) { try { handle(s) } catch (e: Exception) { } }
                }
            } catch (e: Exception) { }
            started = false
        }
        try {
            val mgr = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply {
                serviceName = "MyTV"
                serviceType = "_mytv._tcp."
                port = PORT
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsd = mgr
            reg = l
        } catch (e: Exception) { }
    }

    fun stop() {
        try { server?.close() } catch (e: Exception) { }
        try { reg?.let { nsd?.unregisterService(it) } } catch (e: Exception) { }
        started = false
    }

    fun localIp(): String? = try {
        // the real Wi-Fi / Ethernet address, never the VPN tunnel's (tun/wg interfaces also have 10.x addresses)
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual && Regex("^(wlan|eth|en|ap)\\d*").containsMatchIn(it.name) }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ HTTP plumbing

    private fun handle(s: Socket) {
        s.soTimeout = 20000
        s.use {
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val line = r.readLine() ?: return
            val parts = line.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawPath = parts[1]
            val path = rawPath.substringBefore('?')
            val query: Map<String, String> = rawPath.substringAfter('?', "").split('&')
                .filter { it.contains('=') }
                .associate {
                    val kv = it.split('=', limit = 2)
                    URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv[1], "UTF-8")
                }
            var len = 0
            while (true) {
                val h = r.readLine() ?: break
                if (h.isEmpty()) break
                if (h.startsWith("content-length", true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            var body = ""
            if (method == "POST" && len in 1..262144) {
                val buf = CharArray(len)
                var n = 0
                while (n < len) {
                    val k = r.read(buf, n, len - n)
                    if (k < 0) break
                    n += k
                }
                // chars were read as raw bytes (ISO-8859-1); decode them as UTF-8
                body = String(String(buf, 0, n).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            }
            val seg = path.trim('/').split('/')
            val pin = Repo.pin

            if (seg[0] == "api") {
                if (seg.size < 3 || seg[1] != pin) {
                    reply(s, 401, "application/json", Api.err("Wrong PIN"))
                    return
                }
                val out = try { Api.handle(seg[2], query, body) } catch (e: Exception) { Api.err(e.message ?: "Error") }
                reply(s, 200, "application/json", out)
                return
            }
            if (seg[0] != pin) {
                reply(s, 404, "text/html", "<h3>Not found</h3>")
                return
            }
            var msg = ""
            if (method == "POST" && seg.size > 1) {
                val v = body.split('&').firstOrNull { it.startsWith("v=") }
                    ?.substring(2)?.let { URLDecoder.decode(it, "UTF-8") }?.trim() ?: ""
                val res = if (v.isEmpty()) Api.err("Nothing entered") else when (seg[1]) {
                    "channel" -> Api.handle("addChannel", emptyMap(), JSONObject().put("url", v).toString())
                    "key" -> Api.handle("setKey", emptyMap(), JSONObject().put("key", v).toString())
                    "vpn" -> Api.handle("setVpn", emptyMap(), JSONObject().put("config", v).toString())
                    "domains" -> Api.handle("setDomains", emptyMap(), JSONObject().put("text", v).toString())
                    else -> Api.err("Unknown action")
                }
                msg = try { JSONObject(res).optString("message") } catch (e: Exception) { "" }
            }
            reply(s, 200, "text/html", page(pin, msg))
        }
    }

    private fun reply(s: Socket, code: Int, type: String, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: $type; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val o = s.getOutputStream()
        o.write(head.toByteArray(Charsets.ISO_8859_1))
        o.write(bytes)
        o.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun page(pin: String, msg: String): String = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>MyTV setup</title>
<style>body{font-family:system-ui,sans-serif;background:#0b0b10;color:#eee;max-width:640px;margin:auto;padding:16px}
h1{color:#e11d48}h3{margin:0 0 6px}textarea,input{width:100%;box-sizing:border-box;background:#17171f;color:#fff;border:1px solid #333;border-radius:8px;padding:10px;margin:6px 0;font-size:16px}
button{background:#e11d48;color:#fff;border:0;border-radius:8px;padding:12px 18px;font-size:16px}
.card{background:#12121a;padding:14px;border-radius:12px;margin:14px 0}.msg{background:#16301f;padding:10px;border-radius:8px}small{color:#9a9ab0}</style></head><body>
<h1>MyTV setup</h1>
${if (msg.isNotBlank()) "<p class=msg>" + esc(msg) + "</p>" else ""}
<div class=card><h3>Add a YouTube channel or playlist</h3>
<form method=post action="/$pin/channel"><input name=v placeholder="https://www.youtube.com/@channelname"><button>Add channel</button></form></div>
<div class=card><h3>YouTube API key</h3><small>Optional and free. Loads a channel's full back catalogue instead of the latest 15 videos.</small>
<form method=post action="/$pin/key"><input name=v placeholder="AIza..."><button>Save key</button></form></div>
<div class=card><h3>WireGuard VPN config</h3><small>Paste the full contents of a .conf file from your VPN provider.</small>
<form method=post action="/$pin/vpn"><textarea name=v rows=9></textarea><button>Save VPN config</button></form></div>
<div class=card><h3>Extra domains to block</h3><small>One per line, e.g. ads.example.com</small>
<form method=post action="/$pin/domains"><textarea name=v rows=4></textarea><button>Save list</button></form></div>
<p><small>Tip: the MyTV Remote phone app does all of this and also controls playback.</small></p>
</body></html>"""
}

/** Everything the phone app can ask the TV to do. */
object Api {
    fun ok(msg: String = ""): String = JSONObject().put("ok", true).put("message", msg).toString()
    fun err(msg: String): String = JSONObject().put("ok", false).put("message", msg).toString()

    fun handle(action: String, q: Map<String, String>, body: String): String {
        val j = try {
            if (body.trimStart().startsWith("{")) JSONObject(body) else JSONObject()
        } catch (e: Exception) {
            JSONObject()
        }
        return when (action) {
            "state" -> state()
            "library" -> library()
            "series" -> seriesDetail(q["key"] ?: "")
            "addChannel" -> {
                val url = j.optString("url").trim()
                if (url.isEmpty()) err("Enter a channel link") else {
                    val cat = j.optString("category").ifBlank { "Dramas" }
                    val m = try { runBlocking { Repo.addChannel(url, cat) } } catch (e: Exception) { "Couldn't add: ${e.message}" }
                    Remote.note(m)
                    ok(m)
                }
            }
            "removeChannel" -> {
                val ch = Repo.channels.value.firstOrNull { it.id == j.optString("id") }
                if (ch == null) err("Channel not found") else {
                    Repo.removeChannel(ch)
                    Remote.note("Removed ${ch.title}")
                    ok("Removed ${ch.title}")
                }
            }
            "setCategory" -> {
                Repo.setCategory(j.optString("id"), j.optString("category").ifBlank { "Dramas" })
                ok("Category saved")
            }
            "channelVpn" -> {
                Repo.setChannelVpn(j.optString("id"), j.optBoolean("on"))
                ok("Saved")
            }
            "refresh" -> {
                val id = j.optString("id")
                if (id.isBlank()) Repo.refreshAll() else Repo.channels.value.firstOrNull { it.id == id }?.let { Repo.refreshOne(it) }
                ok("Refreshing...")
            }
            "setKey" -> { Repo.setApiKey(j.optString("key")); Remote.note("API key saved"); ok("API key saved") }
            "adBlock" -> { Repo.setAdBlock(j.optBoolean("on")); ok("Ad blocker " + if (j.optBoolean("on")) "on" else "off") }
            "teasers" -> { Repo.setPlayTeasers(j.optBoolean("on")); ok("Teasers " + if (j.optBoolean("on")) "on" else "off") }
            "setDomains" -> { Repo.setCustomDomains(j.optString("text")); Remote.note("Block list saved"); ok("Block list saved") }
            "clearHistory" -> { Repo.clearHistory(); ok("Watch history cleared") }
            "setVpn" -> {
                val conf = j.optString("config")
                val e = VpnManager.validate(conf)
                if (e != null) err("That isn't a valid WireGuard config: $e") else {
                    Repo.setVpnConfig(conf)
                    Remote.note("VPN config saved")
                    ok("VPN config saved")
                }
            }
            "warp" -> {
                try {
                    val c = Warp.createConfig()
                    val bad = VpnManager.validate(c)
                    if (bad != null) err("Got a config but it isn't valid: $bad") else {
                        Repo.setVpnConfig(c)
                        Remote.note("WARP VPN config saved")
                        ok("Free Cloudflare WARP config saved. Press Connect.")
                    }
                } catch (e: Exception) { err("Couldn't get a WARP config: ${e.message}") }
            }
            "vpnPerApp" -> { Repo.setVpnPerApp(j.optBoolean("on", true)); ok("Saved") }
            "vpnConnect" -> {
                if (Repo.vpnConfig.value.isBlank()) err("No VPN config saved yet") else {
                    Remote.commands.tryEmit(RemoteCmd.VpnConnect)
                    ok("Asked the TV to connect. If the TV shows a VPN permission box, accept it with the TV remote (first time only).")
                }
            }
            "vpnDisconnect" -> { VpnManager.disconnect(); ok("Disconnecting") }
            "play" -> {
                Remote.commands.tryEmit(RemoteCmd.PlaySeries(j.optString("key"), j.optInt("index", 0)))
                ok("Playing on the TV")
            }
            "player" -> { Remote.commands.tryEmit(RemoteCmd.PlayerCmd(j.optString("cmd"))); ok() }
            "key" -> { Remote.keySink?.invoke(j.optString("code")); ok() }
            else -> err("Unknown action: $action")
        }
    }

    private fun state(): String {
        val vids = Repo.videos.value
        val ser = dramaSeries(Repo.channels.value, vids)
        val chs = JSONArray()
        Repo.channels.value.forEach { ch ->
            chs.put(
                JSONObject().put("id", ch.id).put("title", ch.title)
                    .put("videos", vids.count { it.channelId == ch.id })
                    .put("dramas", ser.count { it.channelId == ch.id })
                    .put("playlist", ch.isPlaylist)
                    .put("category", ch.category)
                    .put("useVpn", ch.useVpn)
            )
        }
        val conf = Repo.vpnConfig.value
        val now = Remote.now.value
        return JSONObject().put("ok", true)
            .put("channels", chs)
            .put("adBlock", Repo.adBlock.value)
            .put("blocked", AdBlocker.blocked.value)
            .put("teasers", Repo.playTeasers.value)
            .put("apiKeySet", Repo.apiKey.value.isNotBlank())
            .put("domains", Repo.customDomains.value)
            .put("busy", Repo.busy.value)
            .put("status", Repo.status.value)
            .put(
                "vpn",
                JSONObject().put("state", VpnManager.state.value).put("hasConfig", conf.isNotBlank())
                    .put("endpoint", VpnManager.endpoint(conf) ?: "").put("perApp", Repo.vpnPerApp.value)
            )
            .put(
                "now",
                JSONObject().put("title", now.title)
                    .put("cur", if (now.cur.isFinite()) now.cur else 0.0)
                    .put("dur", if (now.dur.isFinite()) now.dur else 0.0)
                    .put("playing", now.playing)
            )
            .toString()
    }

    private fun library(): String {
        val names = Repo.channels.value.associate { it.id to it.title }
        val arr = JSONArray()
        dramaSeries(Repo.channels.value, Repo.videos.value).forEach { s ->
            arr.put(
                JSONObject().put("key", s.key).put("title", s.title).put("channel", names[s.channelId] ?: "")
                    .put("count", s.episodes.size).put("newest", s.newest.episode ?: 0).put("thumb", s.thumb)
            )
        }
        return JSONObject().put("ok", true).put("series", arr).toString()
    }

    private fun seriesDetail(key: String): String {
        val s = dramaSeries(Repo.channels.value, Repo.videos.value).firstOrNull { it.key == key } ?: return err("Drama not found")
        val prog = Repo.progress.value
        val arr = JSONArray()
        s.episodes.forEachIndexed { i, v ->
            arr.put(
                JSONObject().put("index", i).put("ep", v.episode ?: 0).put("title", v.title)
                    .put("watched", prog[v.id]?.watched == true)
            )
        }
        return JSONObject().put("ok", true).put("title", s.title).put("episodes", arr).toString()
    }
}
