package com.maaz.dramatv.net

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * Tiny LAN-only web page so you can type channel links, the API key and the VPN config
 * from your phone instead of the TV remote. Runs only while the "Add from phone" screen is open
 * and every URL contains a random PIN.
 */
class SetupServer(
    private val port: Int,
    private val pin: String,
    private val onChannel: (String) -> String,
    private val onKey: (String) -> String,
    private val onVpn: (String) -> String,
    private val onDomains: (String) -> String,
) {
    private var server: ServerSocket? = null

    fun start() {
        thread(name = "setup-server", isDaemon = true) {
            try {
                val ss = ServerSocket(port)
                server = ss
                while (!ss.isClosed) {
                    val s = try { ss.accept() } catch (e: Exception) { break }
                    thread(isDaemon = true) { try { handle(s) } catch (e: Exception) { } }
                }
            } catch (e: Exception) { }
        }
    }

    fun stop() {
        try { server?.close() } catch (e: Exception) { }
    }

    private fun handle(s: Socket) {
        s.soTimeout = 15000
        s.use {
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val line = r.readLine() ?: return
            val parts = line.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            var len = 0
            while (true) {
                val h = r.readLine() ?: break
                if (h.isEmpty()) break
                if (h.startsWith("content-length", true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            var body = ""
            if (method == "POST" && len in 1..65536) {
                val buf = CharArray(len)
                var n = 0
                while (n < len) {
                    val k = r.read(buf, n, len - n)
                    if (k < 0) break
                    n += k
                }
                body = String(buf, 0, n)
            }
            val seg = path.trim('/').split('/')
            if (seg.isEmpty() || seg[0] != pin) {
                reply(s, 404, "<h3>Not found</h3>")
                return
            }
            var msg = ""
            if (method == "POST" && seg.size > 1) {
                val v = body.split('&').firstOrNull { it.startsWith("v=") }
                    ?.substring(2)?.let { URLDecoder.decode(it, "UTF-8") }?.trim() ?: ""
                msg = if (v.isEmpty()) "Nothing entered" else when (seg[1]) {
                    "channel" -> onChannel(v)
                    "key" -> onKey(v)
                    "vpn" -> onVpn(v)
                    "domains" -> onDomains(v)
                    else -> "Unknown action"
                }
            }
            reply(s, 200, page(msg))
        }
    }

    private fun reply(s: Socket, code: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val o = s.getOutputStream()
        o.write(head.toByteArray(Charsets.ISO_8859_1))
        o.write(bytes)
        o.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun page(msg: String): String = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>DramaTV setup</title>
<style>body{font-family:system-ui,sans-serif;background:#0b0b10;color:#eee;max-width:640px;margin:auto;padding:16px}
h1{color:#e11d48}h3{margin:0 0 6px}textarea,input{width:100%;box-sizing:border-box;background:#17171f;color:#fff;border:1px solid #333;border-radius:8px;padding:10px;margin:6px 0;font-size:16px}
button{background:#e11d48;color:#fff;border:0;border-radius:8px;padding:12px 18px;font-size:16px}
.card{background:#12121a;padding:14px;border-radius:12px;margin:14px 0}.msg{background:#16301f;padding:10px;border-radius:8px}small{color:#9a9ab0}</style></head><body>
<h1>DramaTV setup</h1>
${if (msg.isNotBlank()) "<p class=msg>" + esc(msg) + "</p>" else ""}
<div class=card><h3>Add a YouTube channel or playlist</h3>
<form method=post action="/$pin/channel"><input name=v placeholder="https://www.youtube.com/@channelname"><button>Add channel</button></form></div>
<div class=card><h3>YouTube API key</h3><small>Optional and free. Lets the app load a channel's full back catalogue instead of the latest 15 videos.</small>
<form method=post action="/$pin/key"><input name=v placeholder="AIza..."><button>Save key</button></form></div>
<div class=card><h3>WireGuard VPN config</h3><small>Paste the full contents of a .conf file from your VPN provider.</small>
<form method=post action="/$pin/vpn"><textarea name=v rows=9 placeholder="[Interface]&#10;PrivateKey = ...&#10;Address = ...&#10;[Peer]&#10;PublicKey = ...&#10;Endpoint = ..."></textarea><button>Save VPN config</button></form></div>
<div class=card><h3>Extra domains to block</h3><small>One per line, e.g. ads.example.com</small>
<form method=post action="/$pin/domains"><textarea name=v rows=4></textarea><button>Save list</button></form></div>
</body></html>"""

    companion object {
        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (e: Exception) {
            null
        }
    }
}
