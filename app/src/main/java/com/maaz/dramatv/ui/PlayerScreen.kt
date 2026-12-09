package com.maaz.dramatv.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.net.Uri
import android.view.SurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.maaz.dramatv.net.BlockingClient
import com.maaz.dramatv.net.Extractor
import com.maaz.dramatv.net.STREAM_UA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

/** Fallback for videos whose owner blocked embedding: the normal YouTube watch page, trimmed to just the video. */
private const val WEB_POLL = """(function(){
if(!document.getElementById('mytvcss')){var s=document.createElement('style');s.id='mytvcss';
s.textContent='body{overflow:hidden!important}ytd-masthead,#masthead-container,#secondary,#below,#related,ytd-merch-shelf-renderer{display:none!important}#movie_player,#player-container-outer,#player-container-inner,#player,#full-bleed-container{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-height:100vh!important;z-index:2147483000!important;background:#000}.ytp-chrome-bottom,.ytp-gradient-bottom,.ytp-chrome-top,.ytp-pause-overlay,.ytp-ce-element{display:none!important}video{width:100vw!important;height:100vh!important;left:0!important;top:0!important;object-fit:contain!important}';
document.head.appendChild(s);}
var v=document.querySelector('video');if(!v)return '';
return v.currentTime+','+v.duration+','+(v.paused?2:1)+','+(v.ended?1:0);})()"""
private const val WEB_TOGGLE = "(function(){var v=document.querySelector('video');if(v){if(v.paused){v.play();}else{v.pause();}}})()"
private const val WEB_SKIP_AD = "(function(){document.querySelectorAll('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button__text').forEach(function(b){b.click();});})()"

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
        // a VPN you started yourself (Windscribe, Proton... app) counts: nothing more to do
        if (VpnManager.state.value == "Connected" || VpnManager.systemVpnActive(ctx)) { phase = "ready"; return@LaunchedEffect }
        if (conf.isBlank()) {
            phase = "failed"; msg = "This channel needs a VPN. Turn on your VPN app (or import a WireGuard config in Settings > VPN), then press Retry."
            return@LaunchedEffect
        }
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
    var webMode by remember { mutableStateOf(false) }
    var nativeMode by remember { mutableStateOf(true) }   // built-in ExoPlayer first, web players only as fallback
    var loading by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(16f / 9f) }
    val exo = remember {
        ExoPlayer.Builder(ctx).build().also { it.playWhenReady = true }
    }
    val surface = remember { SurfaceView(ctx).also { exo.setVideoSurfaceView(it) } }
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
                if (!webMode) { webMode = true; error = null } else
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
    fun seek(d: Int) { if (nativeMode) exo.seekTo((exo.currentPosition + d * 1000L).coerceAtLeast(0)) else if (webMode) js("(function(){var v=document.querySelector('video');if(v)v.currentTime+=($d);})()") else js("seekBy($d)"); flash = if (d > 0) "+${d}s" else "${d}s" }
    fun togglePlay() { if (nativeMode) { if (exo.isPlaying) exo.pause() else exo.play() } else if (webMode) js(WEB_TOGGLE) else js("toggle()") }
    fun next() { if (index + 1 < queue.size) index += 1 else flash = "Last episode" }
    fun prev() { if (index > 0) index -= 1 else flash = "First episode" }
    fun skipAd() {
        if (nativeMode) { flash = "No ads in this player"; return }
        if (webMode) { js(WEB_SKIP_AD); flash = "Skip tapped"; return }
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
    LaunchedEffect(index, webMode, nativeMode) {
        error = null
        cur = 0.0
        dur = 0.0
        val p = Repo.progress.value[video.id]
        val start = if (p != null && !p.watched && p.pos > 15) (p.pos - 3).toInt() else 0
        if (nativeMode) {
            loading = true
            exo.stop()
            val r = try {
                withContext(Dispatchers.IO) { Extractor.resolve(video.id) }
            } catch (e: Exception) {
                null
            }
            if (r == null) { nativeMode = false; return@LaunchedEffect }   // fall back to the web players
            val http = DefaultHttpDataSource.Factory().setUserAgent(STREAM_UA).setAllowCrossProtocolRedirects(true)
            val f = ProgressiveMediaSource.Factory(http)
            val vs = f.createMediaSource(MediaItem.fromUri(r.video))
            exo.setMediaSource(if (r.audio != null) MergingMediaSource(vs, f.createMediaSource(MediaItem.fromUri(r.audio))) else vs)
            exo.prepare()
            if (start > 0) exo.seekTo(start * 1000L)
            exo.play()
            loading = false
            return@LaunchedEffect
        }
        webView.stopLoading()
        if (webMode) {
            webView.settings.userAgentString = DESKTOP_UA
            webView.loadUrl("https://www.youtube.com/watch?v=${video.id}" + if (start > 0) "&t=${start}s" else "")
            return@LaunchedEffect
        }
        webView.loadDataWithBaseURL(
            "https://www.youtube.com",
            PLAYER_HTML.replace("__VID__", video.id).replace("__START__", start.toString()),
            "text/html", "utf-8", null,
        )
    }
    // built-in player: listeners and a 0.5 s progress poll
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED && nativeMode) {
                    if (!queue[index].isTeaser) Repo.saveProgress(queue[index].id, dur.toLong(), dur.toLong())
                    if (index + 1 < queue.size) index += 1 else { playing = false; overlay = true }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (nativeMode) playing = isPlaying }
            override fun onVideoSizeChanged(v: VideoSize) {
                if (v.width > 0 && v.height > 0) aspect = v.width * v.pixelWidthHeightRatio / v.height
            }
            override fun onPlayerError(e: PlaybackException) {
                // a stream address that stopped working: try the web players instead
                nativeMode = false
            }
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l); exo.release() }
    }
    LaunchedEffect(nativeMode, index) {
        if (!nativeMode) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(500)
            cur = exo.currentPosition / 1000.0
            val d = exo.duration
            dur = if (d > 0) d / 1000.0 else 0.0
            if (exo.isPlaying && cur > 5 && dur > 60 && !queue[index].isTeaser) {
                tick++
                if (tick % 20 == 0) Repo.saveProgress(queue[index].id, cur.toLong(), dur.toLong())
            }
        }
    }
    // web-player fallback: read the <video> element once a second
    LaunchedEffect(webMode, index, nativeMode) {
        if (!webMode || nativeMode) return@LaunchedEffect
        flash = "Using the YouTube web player"
        var tick = 0
        var done = false
        while (true) {
            delay(1000)
            webView.evaluateJavascript(WEB_POLL) { r ->
                val parts = (r ?: "").trim('"').split(",")
                if (parts.size >= 4) {
                    val c = parts[0].toDoubleOrNull() ?: 0.0
                    val d = parts[1].toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.0
                    cur = c
                    dur = d
                    playing = parts[2] == "1"
                    if (parts[2] == "1" && c > 5 && d > 60 && !queue[index].isTeaser) {
                        tick++
                        if (tick % 10 == 0) Repo.saveProgress(queue[index].id, c.toLong(), d.toLong())
                    }
                    if (parts[3] == "1" && !done) {
                        done = true
                        if (!queue[index].isTeaser) Repo.saveProgress(queue[index].id, d.toLong(), d.toLong())
                        if (index + 1 < queue.size) index += 1 else { playing = false; overlay = true }
                    }
                }
            }
        }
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
        if (nativeMode) {
            AndroidView(factory = { surface }, modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(aspect))
            if (loading) LoadingOverlay(video, "Preparing stream...")
            else if (buffering) {
                CircularProgressIndicator(
                    color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 5.dp,
                    modifier = Modifier.align(Alignment.Center).size(64.dp),
                )
            }
        } else {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (cur <= 0.0 && error == null) LoadingOverlay(video, if (webMode) "Opening YouTube player..." else "Starting player...")
        }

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
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000), Color(0xF2000000))))
                    .padding(start = 64.dp, end = 64.dp, top = 60.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Txt(if (video.isEpisode || video.isTeaser) video.series else video.title, 32, bold = true, maxLines = 1)
                Txt(
                    (if (video.isTeaser) "TEASER for Episode ${video.episode} - up next  -  " else if (video.episode != null) "Episode ${video.episode}  -  " else "") + "${index + 1} of ${queue.size} in queue",
                    16, C.sub,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Txt(fmt(cur), 15, C.text)
                    Box(Modifier.weight(1f)) { ProgressBar(if (dur > 0) (cur / dur).toFloat() else 0f) }
                    Txt(fmt(dur), 15, C.sub)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Start) {
                        if (video.isTeaser) PillBtn("Skip teaser") { next() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundBtn("prev", 54, { prev() })
                        RoundBtn("back", 54, { seek(-10) })
                        RoundBtn(if (playing) "pause" else "play", 74, { togglePlay() }, playFr)
                        RoundBtn("fwd", 54, { seek(10) })
                        RoundBtn("next", 54, { next() })
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        PillBtn("Skip Ad") { skipAd() }
                        PillBtn("YouTube app") { openYoutube() }
                        PillBtn("Close") { onExit() }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillBtn(label: String, onClick: () -> Unit) {
    Focusable(onClick, shape = RoundedCornerShape(50)) { f ->
        Box(
            Modifier.background(if (f) Color.White else Color(0x40FFFFFF)).padding(horizontal = 20.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) { Txt(label, 16, if (f) Color.Black else Color.White, true, maxLines = 1) }
    }
}

/** Round transport button with a drawn icon (no icon fonts needed on the TV). */
@Composable
private fun RoundBtn(kind: String, dia: Int, onClick: () -> Unit, focusRequester: FocusRequester? = null) {
    Focusable(onClick, Modifier.size(dia.dp), CircleShape, focusRequester) { f ->
        val ink = if (f) Color.Black else Color.White
        Box(
            Modifier.fillMaxSize().background(if (f) Color.White else if (kind == "play" || kind == "pause") C.accent else Color(0x40FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            val seekIcon = kind == "back" || kind == "fwd"
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Canvas(Modifier.size((dia * (if (seekIcon) 0.34f else 0.40f)).dp)) {
                    val w = size.width
                    val h = size.height
                    fun tri(x0: Float, x1: Float) = Path().apply {
                        if (x1 > x0) { moveTo(x0, 0f); lineTo(x1, h / 2); lineTo(x0, h) } else { moveTo(x0, 0f); lineTo(x1, h / 2); lineTo(x0, h) }
                        close()
                    }
                    when (kind) {
                        "play" -> drawPath(tri(w * 0.15f, w), ink)
                        "pause" -> {
                            drawRect(ink, Offset(w * 0.12f, 0f), Size(w * 0.28f, h))
                            drawRect(ink, Offset(w * 0.60f, 0f), Size(w * 0.28f, h))
                        }
                        "next" -> {
                            drawPath(tri(0f, w * 0.78f), ink)
                            drawRect(ink, Offset(w * 0.84f, 0f), Size(w * 0.16f, h))
                        }
                        "prev" -> {
                            drawPath(tri(w, w * 0.22f), ink)
                            drawRect(ink, Offset(0f, 0f), Size(w * 0.16f, h))
                        }
                        "fwd" -> {
                            drawPath(tri(0f, w * 0.5f), ink)
                            drawPath(tri(w * 0.5f, w), ink)
                        }
                        "back" -> {
                            drawPath(tri(w * 0.5f, 0f), ink)
                            drawPath(tri(w, w * 0.5f), ink)
                        }
                    }
                }
                if (seekIcon) Txt("10s", 11, ink, true)
            }
        }
    }
}

@Composable
private fun LoadingOverlay(v: Video, text: String) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Img(v.bigThumb, Modifier.fillMaxSize().alpha(0.28f))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 6.dp, modifier = Modifier.size(72.dp))
            Txt(if (v.isEpisode || v.isTeaser) v.series else v.title, 28, bold = true, maxLines = 1)
            if (v.episode != null) Txt(if (v.isTeaser) "Teaser - Episode ${v.episode}" else "Episode ${v.episode}", 18, C.sub)
            Txt(text, 15, C.sub)
        }
    }
}
