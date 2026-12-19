package com.mytv.net

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Proof-of-origin tokens: YouTube's BotGuard check, run inside a hidden WebView (the way NewPipe does it).
 * With a token, YouTube treats the extractor like a real browser: no "prove you're not a bot" and no cut-off streams.
 */
object PoToken : PoTokenProvider {
    private const val KEY = "O43z0dpjhgX20SCx4KAo"
    private const val API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile var note = "not used yet"
    @Volatile private var lastReset = 0L
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val ids = AtomicInteger()
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<String>>()

    private class Session(val web: WebView, val integrity: String, val visitor: String, val streamPot: String, val born: Long)
    @Volatile private var session: Session? = null

    fun init(c: Context) { app = c.applicationContext }

    /** Gets the first token ready in the background so the first video starts quickly. */
    fun warm() { Thread { try { get() } catch (e: Throwable) {} }.start() }

    private val JS = """
function b64u8(s){s=s.replace(/-/g,'+').replace(/_/g,'/').replace(/\./g,'=');var b=atob(s),u=new Uint8Array(b.length);for(var i=0;i<b.length;i++)u[i]=b.charCodeAt(i);return u}
function u8b64(u){var s='';for(var i=0;i<u.length;i++)s+=String.fromCharCode(u[i]);return btoa(s).replace(/\+/g,'-').replace(/\//g,'_')}
async function runBG(js,prog,g){
  (new Function(js))();
  var vm=window[g], snap=null;
  vm.a(prog,function(a,b,c,d){snap=a},true,undefined,function(){},[[],[]]);
  for(var n=0;!snap&&n<10000;n++){await new Promise(function(r){setTimeout(r,1)})}
  if(!snap)throw new Error('BotGuard did not start');
  window.__pso=[];
  return await new Promise(function(res){snap(res,[undefined,undefined,window.__pso,undefined])});
}
async function mint(it,id){
  var getMinter=window.__pso[0];
  var minter=await getMinter(b64u8(it));
  var r=await minter(new TextEncoder().encode(id));
  if(!(r instanceof Uint8Array))throw new Error('bad token');
  return u8b64(r);
}
"""

    private class Bridge {
        @JavascriptInterface fun ok(id: Int, v: String) { waiting.remove(id)?.complete(v) }
        @JavascriptInterface fun fail(id: Int, m: String) { waiting.remove(id)?.completeExceptionally(IllegalStateException(m)) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView {
        val ready = CompletableFuture<WebView>()
        main.post {
            val w = WebView(app)
            w.settings.javaScriptEnabled = true
            w.settings.userAgentString = UA
            w.addJavascriptInterface(Bridge(), "Android")
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { if (!ready.isDone) ready.complete(view) }
            }
            w.loadDataWithBaseURL("https://www.youtube.com", "<!DOCTYPE html><html><head><script>$JS</script></head><body></body></html>", "text/html", "utf-8", null)
        }
        return ready.get(20, TimeUnit.SECONDS)
    }

    private fun esc(s: String) = JSONObject.quote(s)

    /** Runs an async JS expression and returns its string result. */
    private fun js(w: WebView, expr: String, secs: Long = 30): String {
        val id = ids.incrementAndGet()
        val f = CompletableFuture<String>()
        waiting[id] = f
        main.post {
            w.evaluateJavascript("(async function(){try{var r=await ($expr);Android.ok($id,String(r))}catch(e){Android.fail($id,String(e&&e.message||e))}})()", null)
        }
        try { return f.get(secs, TimeUnit.SECONDS) } finally { waiting.remove(id) }
    }

    private fun jnn(path: String, body: String): String {
        val c = URL("https://www.youtube.com/api/jnn/v1/$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 15000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json+protobuf")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("x-goog-api-key", API_KEY)
        c.setRequestProperty("x-user-agent", "grpc-web-javascript/0.1")
        c.setRequestProperty("User-Agent", UA)
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val txt = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code != 200) throw IllegalStateException("BotGuard $path HTTP $code")
        return txt
    }

    private fun prefs() = app.getSharedPreferences("dramatv", Context.MODE_PRIVATE)

    /** This TV's YouTube visitor id. Kept across restarts like a browser keeps its cookie: a good identity stays good, and a new random one every launch looks like abuse. */
    private fun visitorData(): String {
        prefs().getString("ytVisitor", null)?.takeIf { it.length > 10 }?.let { return it }
        val v = freshVisitor()
        prefs().edit().putString("ytVisitor", v).apply()
        return v
    }

    private fun freshVisitor(): String {
        val c = URL("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 15000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", UA)
        c.outputStream.use { it.write("{\"context\":{\"client\":{\"clientName\":\"WEB\",\"clientVersion\":\"2.20250601.00.00\",\"hl\":\"en\",\"gl\":\"PK\"}}}".toByteArray()) }
        val txt = (if (c.responseCode >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        return JSONObject(txt).optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("no visitor id")
    }

    private fun descramble(s: String): String {
        val b = Base64.decode(s.replace('-', '+').replace('_', '/').replace('.', '='), Base64.DEFAULT)
        for (i in b.indices) b[i] = ((b[i].toInt() + 97) and 0xFF).toByte()
        return String(b, Charsets.UTF_8)
    }

    private fun firstString(a: Any?): String? {
        val arr = a as? JSONArray ?: return null
        for (i in 0 until arr.length()) { val v = arr.opt(i); if (v is String && v.isNotEmpty()) return v }
        return null
    }

    private fun build(): Session {
        val raw = JSONArray(jnn("Create", "[\"$KEY\"]"))
        val ch: JSONArray = if (raw.length() > 1 && raw.opt(1) is String) JSONArray(descramble(raw.getString(1)))
        else raw.optJSONArray(0) ?: throw IllegalStateException("no BotGuard challenge")
        val script = firstString(ch.opt(1)) ?: throw IllegalStateException("no BotGuard script")
        val program = ch.getString(4)
        val global = ch.getString(5)
        val web = newWebView()
        try {
            val response = js(web, "runBG(${esc(script)},${esc(program)},${esc(global)})", 40)
            val it = JSONArray(jnn("GenerateIT", "[\"$KEY\",${esc(response)}]")).getString(0)
            val visitor = visitorData()
            val pot = js(web, "mint(${esc(it)},${esc(visitor)})")
            return Session(web, it, visitor, pot, System.currentTimeMillis())
        } catch (e: Throwable) {
            main.post { web.destroy() }
            throw e
        }
    }

    @Synchronized private fun get(): Session? {
        if (!::app.isInitialized) return null
        val s = session
        if (s != null && System.currentTimeMillis() - s.born < 45 * 60_000L) return s
        s?.let { main.post { it.web.destroy() } }
        return try {
            build().also { session = it; note = "PO token ready" }
        } catch (e: Throwable) {
            session = null
            note = "PO token failed: ${(e.message ?: e.javaClass.simpleName).take(80)}"
            null
        }
    }

    /** Throws the current token session away: the next lookup gets a brand-new visitor id and token (a session YouTube tagged as a bot never recovers). */
    @Synchronized fun invalidate() {
        val now = System.currentTimeMillis()
        if (now - lastReset < 90_000) return        // never churn identities: that is what gets a connection flagged
        lastReset = now
        try { prefs().edit().remove("ytVisitor").apply() } catch (e: Throwable) {}
        session?.let { sx -> main.post { try { sx.web.destroy() } catch (e: Throwable) {} } }
        session = null
        note = "token reset, a fresh one is made on the next video"
    }

    private fun result(videoId: String): PoTokenResult? {
        val s = get() ?: return null
        return try {
            PoTokenResult(s.visitor, js(s.web, "mint(${esc(s.integrity)},${esc(videoId)})"), s.streamPot)
        } catch (e: Throwable) {
            session = null
            note = "PO token failed: ${(e.message ?: e.javaClass.simpleName).take(80)}"
            null
        }
    }

    override fun getWebClientPoToken(videoId: String): PoTokenResult? = result(videoId)
}
