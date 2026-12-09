package com.maaz.dramatv.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.Video
import com.maaz.dramatv.net.BlockingClient
import com.maaz.dramatv.net.NowPlaying
import com.maaz.dramatv.net.QuietChromeClient
import com.maaz.dramatv.net.Remote
import com.maaz.dramatv.net.RemoteCmd
import com.maaz.dramatv.net.VpnManager
import kotlinx.coroutines.delay

private const val PLAYER_HTML = """<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;left:0;top:0;width:100%;height:100%}</style>
</head><body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player;
function onYouTubeIframeAPIReady(){
  player=new YT.Player('p',{width:'100%',height:'100%',videoId:'__VID__',
    playerVars:{autoplay:1,controls:0,rel:0,modestbranding:1,playsinline:1,iv_load_policy:3,fs:0,disablekb:1,start:__START__,origin:'https://www.youtube.com'},
    events:{
      onReady:function(e){e.target.playVideo();},
      onStateChange:function(e){Android.state(e.data);},
      onError:function(e){Android.error(e.data);}
    }});
}
setInterval(function(){try{if(player&&player.getCurrentTime){Android.time(player.getCurrentTime(),player.getDuration(),player.getPlayerState());}}catch(x){}},1000);
function seekBy(d){try{player.seekTo(player.getCurrentTime()+d,true);}catch(x){}}
function toggle(){try{if(player.getPlayerState()==1){player.pauseVideo();}else{player.playVideo();}}catch(x){}}
function resume(){try{if(player.getPlayerState()==2){player.playVideo();}}catch(x){}}
</script></body></html>"""

/** Receives callbacks from the YouTube IFrame API running inside the WebView. */
class PlayerBridge(
    private val h: Handler,
    private val onTime: (Double, Double, Int) -> Unit,
    private val onState: (Int) -> Unit,
    private val onErr: (Int) -> Unit,
) {
    @JavascriptInterface fun time(c: Double, d: Double, s: Int) { h.post { onTime(c, d, s) } }
    @JavascriptInterface fun state(s: Int) { h.post { onState(s) } }
    @JavascriptInterface fun error(c: Int) { h.post { onErr(c) } }
}

private fun fmt(sec: Double): String {
    val t = if (sec.isNaN() || sec < 0) 0 else sec.toInt()
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
fun PlayerScreen(queueIds: List<String>, startIndex: Int, onExit: () -> Unit) {
    val queue = remember {
        val m = Repo.videos.value.associateBy { it.id }
        queueIds.mapNotNull { m[it] }
    }
    if (queue.isEmpty()) {
        LaunchedEffect(Unit) { onExit() }
        return
    }
    val ctx = LocalContext.current
    val first = queue[startIndex.coerceIn(0, queue.lastIndex)]
    // VPN is used only for channels the user switched "VPN" on for (e.g. @ARYDigital)
    val needVpn = remember { Repo.channels.value.firstOrNull { it.id == first.channelId }?.useVpn == true }
    var phase by remember { mutableStateOf(if (needVpn) "start" else "ready") }
    var attempt by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var skipVpn by remember { mutableStateOf(false) }
    val retryFr = remember { FocusRequester() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) attempt++ else { phase = "failed"; msg = "VPN permission was not granted." }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (VpnManager.autoConnected) {
                VpnManager.autoConnected = false
                VpnManager.disconnect()
            }
        }
    }
    LaunchedEffect(attempt) {
        if (!needVpn || skipVpn) return@LaunchedEffect
        phase = "start"
        val conf = Repo.vpnConfig.value
        if (conf.isBlank()) {
            phase = "failed"; msg = "This channel is set to use the VPN, but no VPN config is imported yet (Settings > VPN)."
            return@LaunchedEffect
        }
        if (VpnManager.state.value == "Connected") { phase = "ready"; return@LaunchedEffect }
        val i = VpnService.prepare(ctx)
        if (i != null) { phase = "permission"; launcher.launch(i); return@LaunchedEffect }
        phase = "connecting"
        VpnManager.autoConnected = true
        VpnManager.connect(ctx, conf, Repo.vpnPerApp.value)
        if (VpnManager.awaitConnected(25000)) phase = "ready"
        else {
            phase = "failed"
            msg = VpnManager.state.value.takeIf { it.startsWith("Failed") } ?: "VPN did not connect in time."
        }
    }
    LaunchedEffect(phase) {
        if (phase == "failed") { try { retryFr.requestFocus() } catch (e: Exception) { } }
    }
    if (phase == "ready" || skipVpn) {
        PlayerContent(queue, startIndex, onExit)
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (phase == "failed") {
                    Txt("VPN couldn't connect", 28, bold = true)
                    Txt(msg, 16, C.sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("Retry", { attempt++ }, primary = true, focusRequester = retryFr)
                        TvButton("Play without VPN", { skipVpn = true })
                        TvButton("Back", onExit)
                    }
                } else {
                    Txt(if (phase == "permission") "Allow the VPN permission..." else "Connecting VPN for this channel...", 26, bold = true)
                    Txt("It switches off automatically when you leave the player.", 15, C.sub)
                }
            }
        }
    }
}

@Composable
private fun PlayerContent(queue: List<Video>, startIndex: Int, onExit: () -> Unit) {
    val ctx = LocalContext.current
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, queue.size - 1)) }
    var playing by remember { mutableStateOf(true) }
    var cur by remember { mutableDoubleStateOf(0.0) }
    var dur by remember { mutableDoubleStateOf(0.0) }
    var overlay by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf("") }
    val saveTick = remember { intArrayOf(0) }
    val video = queue[index]
    val handler = remember { Handler(Looper.getMainLooper()) }
    val rootFr = remember { FocusRequester() }
    val playFr = remember { FocusRequester() }

    val bridge = remember {
        PlayerBridge(
            handler,
            onTime = { c, d, s ->
                if (!c.isNaN() && !d.isNaN()) {
                    cur = c
                    dur = d
                    if (s == 1 && c > 5 && d > 60 && !queue[index].isTeaser) {
                        saveTick[0]++
                        if (saveTick[0] % 10 == 0) Repo.saveProgress(queue[index].id, c.toLong(), d.toLong())
                    }
                }
            },
            onState = { s ->
                if (s == 1) { playing = true; error = null }
                if (s == 2) playing = false
                if (s == 0) {
                    if (!queue[index].isTeaser) Repo.saveProgress(queue[index].id, dur.toLong(), dur.toLong())
                    if (index + 1 < queue.size) index += 1 else { playing = false; overlay = true }
                }
            },
            onErr = { c ->
                error = "This video can't be played inside the app (code $c). The uploader may have blocked embedding, " +
                    "or it is region-locked - try the VPN, or open it in the YouTube app."
                overlay = true
            },
        )
    }

    val webView = remember {
        WebView(ctx).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isFocusable = false
            isFocusableInTouchMode = false
            keepScreenOn = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = BlockingClient()
            webChromeClient = QuietChromeClient()
            addJavascriptInterface(bridge, "Android")
        }
    }

    fun js(code: String) = webView.evaluateJavascript(code, null)
    fun seek(d: Int) { js("seekBy($d)"); flash = if (d > 0) "+${d}s" else "${d}s" }
    fun togglePlay() { js("toggle()") }
    fun next() { if (index + 1 < queue.size) index += 1 else flash = "Last episode" }
    fun prev() { if (index > 0) index -= 1 else flash = "First episode" }
    fun skipAd() {
        val x = webView.width * 0.93f
        val y = webView.height * 0.82f
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
        handler.postDelayed({ js("resume()") }, 500)
        flash = "Skip tapped"
    }
    fun openYoutube() {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:${video.id}")))
        } catch (e: Exception) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${video.id}")))
            } catch (e2: Exception) {
                flash = "No YouTube app found"
            }
        }
    }

    LaunchedEffect(Unit) {
        Remote.commands.collect { c ->
            if (c is RemoteCmd.PlayerCmd) {
                when (c.cmd) {
                    "toggle" -> togglePlay()
                    "seekBack" -> seek(-10)
                    "seekFwd" -> seek(10)
                    "next" -> next()
                    "prev" -> prev()
                    "skipad" -> skipAd()
                    "exit" -> onExit()
                }
            }
        }
    }
    LaunchedEffect(index, cur, playing) {
        Remote.now.value = NowPlaying(
            (if (video.isTeaser) "Teaser: " else "") + video.series + (if (video.episode != null) " - Ep ${video.episode}" else ""),
            cur, dur, playing,
        )
    }
    LaunchedEffect(index) {
        error = null
        cur = 0.0
        dur = 0.0
        val p = Repo.progress.value[video.id]
        val start = if (p != null && !p.watched && p.pos > 15) (p.pos - 3).toInt() else 0
        webView.loadDataWithBaseURL(
            "https://www.youtube.com",
            PLAYER_HTML.replace("__VID__", video.id).replace("__START__", start.toString()),
            "text/html", "utf-8", null,
        )
    }
    LaunchedEffect(overlay, touch, playing) {
        if (overlay && playing && error == null) {
            delay(5000)
            overlay = false
        }
    }
    LaunchedEffect(overlay) {
        delay(60)
        try { if (overlay) playFr.requestFocus() else rootFr.requestFocus() } catch (e: Exception) { }
    }
    LaunchedEffect(flash) {
        if (flash.isNotEmpty()) { delay(1000); flash = "" }
    }
    DisposableEffect(Unit) {
        onDispose {
            Remote.now.value = NowPlaying()
            try {
                if (!queue[index].isTeaser) Repo.saveProgress(queue[index].id, cur.toLong(), dur.toLong())
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            } catch (e: Exception) { }
        }
    }

    BackHandler { onExit() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFr)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                touch += 1
                when (e.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { togglePlay(); true }
                    Key.MediaFastForward -> { seek(30); true }
                    Key.MediaRewind -> { seek(-30); true }
                    Key.MediaNext -> { next(); true }
                    Key.MediaPrevious -> { prev(); true }
                    else -> if (overlay) false else when (e.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { togglePlay(); overlay = true; true }
                        Key.DirectionLeft -> { seek(-10); true }
                        Key.DirectionRight -> { seek(10); true }
                        Key.DirectionUp, Key.DirectionDown -> { overlay = true; true }
                        else -> false
                    }
                }
            }
    ) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())

        if (flash.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.Center)
                    .background(Color(0xAA000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 28.dp, vertical = 14.dp)
            ) { Txt(flash, 28, bold = true) }
        }

        val err = error
        if (err != null) {
            Column(
                Modifier.align(Alignment.Center).fillMaxWidth(0.7f)
                    .background(Color(0xEE111118), RoundedCornerShape(14.dp)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Txt("Can't play this one", 26, bold = true)
                Txt(err, 17, C.sub)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Open in YouTube app", { openYoutube() }, primary = true)
                    if (index + 1 < queue.size) TvButton("Next episode", { next() })
                    TvButton("Back", onExit)
                }
            }
        }

        if (overlay) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE000000))))
                    .padding(horizontal = 56.dp, vertical = 26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Txt(if (video.isEpisode || video.isTeaser) video.series else video.title, 28, bold = true, maxLines = 1)
                Txt(
                    (if (video.isTeaser) "TEASER for Episode ${video.episode} - up next  -  " else if (video.episode != null) "Episode ${video.episode}  -  " else "") + "${index + 1} of ${queue.size} in queue",
                    15, C.sub,
                )
                ProgressBar(if (dur > 0) (cur / dur).toFloat() else 0f)
                Row(Modifier.fillMaxWidth()) {
                    Txt(fmt(cur), 14, C.sub)
                    Spacer(Modifier.weight(1f))
                    Txt(fmt(dur), 14, C.sub)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (video.isTeaser) TvButton("Skip teaser", { next() })
                    TvButton("Prev", { prev() })
                    TvButton("-10s", { seek(-10) })
                    TvButton(if (playing) "Pause" else "Play", { togglePlay() }, primary = true, focusRequester = playFr)
                    TvButton("+10s", { seek(10) })
                    TvButton("Next", { next() })
                    Spacer(Modifier.width(18.dp))
                    TvButton("Skip Ad", { skipAd() })
                    TvButton("YouTube app", { openYoutube() })
                    TvButton("Close", onExit)
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
