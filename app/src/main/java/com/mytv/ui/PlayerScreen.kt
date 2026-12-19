package com.mytv.ui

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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import android.graphics.BitmapFactory
import com.mytv.net.Storyboard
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
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.viewinterop.AndroidView
import com.mytv.data.Repo
import com.mytv.data.Video
import androidx.compose.ui.graphics.drawscope.scale
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.mytv.net.BlockingClient
import com.mytv.net.Extractor
import com.mytv.net.STREAM_UA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mytv.net.NowPlaying
import com.mytv.net.QuietChromeClient
import com.mytv.net.Remote
import com.mytv.net.RemoteCmd
import com.mytv.net.VpnManager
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
        queueIds.mapNotNull { m[it] ?: Repo.adhoc[it] }
    }
    if (queue.isEmpty()) {
        LaunchedEffect(Unit) { onExit() }
        return
    }
    val ctx = LocalContext.current
    // no screen saver / sleep while the player is open
    DisposableEffect(Unit) {
        val w = (ctx as? Activity)?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val first = queue[startIndex.coerceIn(0, queue.lastIndex)]
    // VPN is used only for channels the user switched "VPN" on for (e.g. @ARYDigital)
    val needVpn = false
    var phase by remember { mutableStateOf(if (needVpn) "start" else "ready") }
    var attempt by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var skipVpn by remember { mutableStateOf(false) }
    var canContinue by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Repo.recordUse(first.channelId) }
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
        canContinue = false
        val conf = Repo.vpnConfig.value
        // "connected" is not proof: wait until data really flows, and check the VPN does not leave from your own country
        suspend fun verify() {
            phase = "checking"
            val loc = VpnManager.waitForTraffic(20000)
            if (loc == null) {
                phase = "failed"; canContinue = true
                msg = "The VPN says connected but no data passes through it (" + VpnManager.traffic() + "). " +
                    (if (VpnManager.receivedBytes() == 0L) "The server never answered, which usually means your internet provider blocks WireGuard or the server is down. " else "") +
                    "Create a fresh WireGuard config in Proton for another server (or try another network such as a phone hotspot) and import it in Settings > VPN."
                return
            }
            val home = VpnManager.homeCountry(ctx)
            if (home != null && home == VpnManager.exitCountry) {
                phase = "failed"; canContinue = true
                msg = "The VPN works, but it exits in ${VpnManager.exitCountry} - the same country as your normal connection - so videos " +
                    "blocked there stay blocked. Import a Proton config for another country (USA, Netherlands, Japan...) in Settings > VPN."
                return
            }
            phase = "ready"
        }
        // a VPN you started yourself (Windscribe, Proton... app) counts as well
        if (VpnManager.state.value == "Connected" || VpnManager.systemVpnActive(ctx)) { verify(); return@LaunchedEffect }
        if (conf.isBlank()) {
            phase = "failed"; msg = "This channel needs a VPN. Turn on your VPN app (or import a WireGuard config in Settings > VPN), then press Retry."
            return@LaunchedEffect
        }
        val i = VpnService.prepare(ctx)
        if (i != null) { phase = "permission"; launcher.launch(i); return@LaunchedEffect }
        phase = "connecting"
        VpnManager.autoConnected = true
        VpnManager.connect(ctx, conf, Repo.vpnPerApp.value)
        if (VpnManager.awaitConnected(25000)) verify()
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
                    Txt(msg, 16, C.sub, modifier = Modifier.fillMaxWidth(0.7f))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("Retry", { attempt++ }, primary = true, focusRequester = retryFr)
                        if (canContinue) TvButton("Try anyway", { skipVpn = true }) else TvButton("Play without VPN", { skipVpn = true })
                        TvButton("Back", onExit)
                    }
                } else {
                    Txt(
                        when (phase) {
                            "permission" -> "Allow the VPN permission..."
                            "checking" -> "Checking the VPN connection..."
                            else -> "Connecting VPN for this channel..."
                        },
                        26, bold = true,
                    )
                    CircularProgressIndicator(color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 5.dp, modifier = Modifier.size(48.dp))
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
    var tryNo by remember { mutableStateOf(0) }
    var autoRetries by remember(index) { mutableStateOf(0) }
    var nativeMode by remember { mutableStateOf(true) }   // built-in ExoPlayer first, web players only as fallback
    var loading by remember { mutableStateOf(true) }
    var loadPct by remember { mutableStateOf(0.08f) }
    var bufFrac by remember { mutableStateOf(0f) }
    var buffering by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(16f / 9f) }
    var scrub by remember { mutableStateOf<Double?>(null) }        // pending jump target while the user scrubs the timeline
    var scrubTick by remember { mutableIntStateOf(0) }
    var seekFocused by remember { mutableStateOf(false) }
    var story by remember { mutableStateOf<Storyboard?>(null) }
    val sheets = remember { mutableStateMapOf<String, ImageBitmap>() }
    var nativeErr by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var lastStepAt by remember { mutableLongStateOf(0L) }
    var streak by remember { mutableIntStateOf(0) }
    val seekFr = remember { FocusRequester() }
    val vpnExit by VpnManager.exit.collectAsState()
    val vpnState by VpnManager.state.collectAsState()
    val exo = remember {
        ExoPlayer.Builder(ctx)
            .setReleaseTimeoutMs(150)
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(25_000, 90_000, 1_500, 3_000).build()
            )
            .build().also { it.playWhenReady = true }
    }
    val surface = remember { SurfaceView(ctx).also { exo.setVideoSurfaceView(it) } }
    val saveTick = remember { intArrayOf(0) }
    val video = queue[index]
    val isLive = Repo.channels.value.firstOrNull { it.id == video.channelId }?.category == "News"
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
                error = "This video can't be played inside the app (web player code $c)." +
                    (if (nativeErr.isNotBlank()) " The built-in player said: $nativeErr." else "") +
                    " The uploader may have blocked it for your country - try another upload, or open it in the YouTube app."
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
    fun seekAbs(t: Double) {
        val tt = t.coerceAtLeast(0.0)
        if (nativeMode) exo.seekTo((tt * 1000).toLong())
        else if (webMode) js("(function(){var v=document.querySelector('video');if(v)v.currentTime=$tt;})()")
        else js("(function(){try{player.seekTo($tt,true);}catch(x){}})()")
        cur = tt
    }
    /** Moves the pending jump target; held keys and quick repeated taps take bigger steps. */
    fun scrubBy(dir: Int, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        streak = if (now - lastStepAt < 450) streak + 1 else 0
        lastStepAt = now
        val n = maxOf(streak, repeat)
        val step = when { n < 3 -> 10; n < 8 -> 30; n < 16 -> 60; else -> 120 }
        val top = if (dur > 0) (dur - 3).coerceAtLeast(0.0) else Double.MAX_VALUE
        scrub = ((scrub ?: cur) + dir * step).coerceIn(0.0, top)
        scrubTick++
        overlay = true
    }
    fun commitScrub() {
        val t = scrub ?: return
        scrub = null
        seekAbs(t)
        flash = ""
    }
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
    LaunchedEffect(index, webMode, nativeMode, tryNo) {
        error = null
        cur = 0.0
        dur = 0.0
        val p = Repo.progress.value[video.id]
        val start = if (p != null && !p.watched && p.pos > 15) (p.pos - 3).toInt() else 0
        story = null
        scrub = null
        if (nativeMode) {
            loading = true
            loadPct = 0.12f
            exo.stop()
            var failure: Throwable? = null
            val r = try {
                withContext(Dispatchers.IO) {
                    // YouTube sometimes asks a connection to wait. Hammering it makes that last longer, so retries are spaced out
                    // and the loading screen keeps the person informed instead of showing an error.
                    var last: Throwable? = null
                    var res: Extractor.Resolved? = null
                    val pauses = longArrayOf(400, 2500, 6000, 12000, 20000, 30000)
                    for (a in 0..pauses.size) {
                        try { res = kotlinx.coroutines.runInterruptible { Extractor.resolve(video.id) }; break } catch (e: Throwable) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            last = e
                            if (e is org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException || e is org.schabi.newpipe.extractor.exceptions.PrivateContentException) break
                            if (a < pauses.size) kotlinx.coroutines.delay(if (Extractor.isBotCheck(e)) pauses[a] else minOf(pauses[a], 1500L))
                        }
                    }
                    res ?: throw (last ?: IllegalStateException("No playable stream found"))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {       // includes linkage errors from the extractor library, which must never crash the app
                failure = e
                null
            }
            if (r == null) {
                // fall back to the web players, and say why
                nativeErr = failure?.let { Extractor.explain(it) } ?: "no stream found"
                loading = false
                error = "This video couldn't be opened: $nativeErr."
                overlay = true
                return@LaunchedEffect
            }
            loadPct = 0.55f
            story = r.story
            val http = DefaultHttpDataSource.Factory().setUserAgent(r.ua).setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8000).setReadTimeoutMs(12000)
                .setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000)
            if (r.hls) {
                exo.setMediaSource(androidx.media3.exoplayer.hls.HlsMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(r.video)))
                exo.prepare()
                exo.play()
                loadPct = 1f
                loading = false
                return@LaunchedEffect
            }
            val f = ProgressiveMediaSource.Factory(com.mytv.net.ChunkedDataSource.Factory { u -> com.mytv.net.Extractor.httpFor(u) })
                .setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(8))
            val vs = f.createMediaSource(MediaItem.fromUri(r.video))
            exo.setMediaSource(if (r.audio != null) MergingMediaSource(vs, f.createMediaSource(MediaItem.fromUri(r.audio))) else vs)
            exo.prepare()
            if (start > 0) exo.seekTo(start * 1000L)
            exo.play()
            // fill the bar while the first seconds of video arrive, then reveal the picture
            var waited = 0
            while (waited < 100 && exo.playbackState != Player.STATE_READY) {
                delay(100); waited++
                loadPct = 0.55f + 0.45f * ((exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0) / 3000f).coerceIn(0f, 1f)
            }
            loadPct = 1f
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
                nativeErr = "stream error " + e.errorCodeName + (e.cause?.message?.let { " ($it)" } ?: "")
                (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.let {
                    nativeErr = "YouTube refused the stream (HTTP ${it.responseCode}, client ${it.dataSpec.uri.getQueryParameter("c")})"
                }
                com.mytv.net.Extractor.lastPlayNote = nativeErr
                com.mytv.net.Extractor.forget(video.id)
                com.mytv.net.Extractor.log("playback: " + nativeErr.take(80))
                if (nativeErr.contains("403") || nativeErr.contains("refused")) com.mytv.net.PoToken.invalidate()
                // an expired or refused stream address (403) usually works on a fresh lookup: redo it quietly, twice at most
                if (autoRetries < 3) { autoRetries++; tryNo++; return }
                loading = false
                error = "Playback stopped: $nativeErr."
                overlay = true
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
    // seek-bar preview: download the sprite sheet that holds the frame being looked at
    val sheetUrl = story?.let { st -> st.urls.getOrNull(st.cell(((scrub ?: cur) * 1000).toLong())[0]) }
    LaunchedEffect(sheetUrl) {
        val u = sheetUrl ?: return@LaunchedEffect
        if (sheets.containsKey(u)) return@LaunchedEffect
        val bmp = withContext(Dispatchers.IO) {
            try { java.net.URL(u).openStream().use { BitmapFactory.decodeStream(it) }?.asImageBitmap() } catch (e: Exception) { null }
        }
        if (bmp != null) sheets[u] = bmp
    }
    // a scrub jumps by itself after a short pause with no key presses
    LaunchedEffect(scrubTick) {
        if (scrub != null) { delay(1400); commitScrub() }
    }
    LaunchedEffect(notice) {
        if (notice.isNotEmpty()) { delay(9000); notice = "" }
    }
    LaunchedEffect(overlay, touch, playing) {
        if (overlay && playing && error == null && scrub == null) {
            delay(5000)
            overlay = false
        }
    }
    LaunchedEffect(overlay) {
        delay(60)
        try { if (overlay) seekFr.requestFocus() else rootFr.requestFocus() } catch (e: Exception) { }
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

    BackHandler { if (scrub != null) { scrub = null; flash = "" } else { try { exo.stop() } catch (e: Exception) { }; onExit() } }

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
                    else -> {
                        val lr = e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                        when {
                            // Left / Right on the timeline (or with the controls hidden) scrubs, with a preview picture
                            lr && (!overlay || seekFocused) -> { scrubBy(if (e.key == Key.DirectionRight) 1 else -1, e.nativeKeyEvent.repeatCount); true }
                            ok && !overlay -> { togglePlay(); overlay = true; true }
                            ok && seekFocused -> { if (scrub != null) commitScrub() else togglePlay(); true }
                            !overlay && (e.key == Key.DirectionUp || e.key == Key.DirectionDown) -> { overlay = true; true }
                            else -> false
                        }
                    }
                }
            }
    ) {
        if (nativeMode) {
            AndroidView(factory = { surface }, modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(aspect))
            if (loading) LoadingOverlay(video, if (loadPct < 0.5f) "Finding the stream" else "Opening the stream", loadPct)
            else if (buffering) {
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    while (true) { bufFrac = ((exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0) / 5000f).coerceIn(0f, 1f); delay(250) }
                }
                ProgressLoader(bufFrac, "Buffering", Modifier.align(Alignment.Center).width(300.dp), NF_RED)
            }
        } else {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (cur <= 0.0 && error == null) LoadingOverlay(video, if (webMode) "Opening YouTube player..." else "Starting player...")
        }

        if (notice.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 28.dp, start = 64.dp, end = 64.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(10.dp)).padding(horizontal = 20.dp, vertical = 10.dp)
            ) { Txt(notice, 15, Color.White) }
        }
        if (overlay && vpnState == "Connected" && vpnExit.isNotBlank()) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(24.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Txt("VPN  " + vpnExit.substringBefore(' '), 15, C.green, true) }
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
                    TvButton("Try again", { tryNo++ }, primary = true)
                    TvButton("Open in YouTube app", { openYoutube() })
                    if (index + 1 < queue.size) TvButton("Next episode", { next() })
                    TvButton("Back", onExit)
                }
            }
        }

        if (overlay) {
            // Netflix layout: red timeline with the time left on its right, then Play / Back 10 / Forward 10 on the left,
            // the title in the middle and Next episode on the right. Nothing else.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
            )
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000), Color(0xF2000000))))
                    .padding(start = 56.dp, end = 56.dp, top = 80.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Box(Modifier.weight(1f)) {
                        SeekBar(cur, dur, scrub, seekFocused, story, sheets, video.thumb, seekFr) { seekFocused = it }
                    }
                    Txt(if (dur > 0) remaining(dur - (scrub ?: cur)) else "", 18, Color.White, false)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        NfBtn(if (playing) "pause" else "play", { togglePlay() }, playFr)
                        NfBtn("back", { seek(-10) })
                        NfBtn("fwd", { seek(10) })
                    }
                    Column(Modifier.weight(1.3f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Txt(if (video.isEpisode || video.isTeaser) video.series else video.title, 20, bold = true, maxLines = 1)
                        val sub = if (video.isTeaser) "Teaser for episode ${video.episode}" else if (video.episode != null) "Episode ${video.episode}" else ""
                        if (sub.isNotEmpty()) Txt(sub, 14, Color(0xFFB3B3B3), maxLines = 1)
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (video.isTeaser) PillBtn("Skip teaser") { next() }
                        if (!nativeMode && !webMode) PillBtn("Skip ad") { skipAd() }
                        if (index + 1 < queue.size) NfBtn("next", { next() })
                    }
                }
            }
        }
    }
}

private fun remaining(sec: Double): String {
    val m = (sec.coerceAtLeast(0.0) / 60).toLong().coerceAtLeast(if (sec > 0) 1 else 0)
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

/** Timeline with a Netflix-style preview picture above the playhead while scrubbing. */
@Composable
private fun SeekBar(
    cur: Double,
    dur: Double,
    scrub: Double?,
    focused: Boolean,
    story: Storyboard?,
    sheets: Map<String, ImageBitmap>,
    fallbackThumb: String,
    focusRequester: FocusRequester,
    onFocus: (Boolean) -> Unit,
) {
    val shown = scrub ?: cur
    val frac = if (dur > 0) (shown / dur).toFloat().coerceIn(0f, 1f) else 0f
    val trackH = if (focused) 10.dp else 5.dp
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(32.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocus(it.isFocused) }
            .focusable()
    ) {
        val barW = maxWidth
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(trackH).background(Color(0x66FFFFFF), RoundedCornerShape(6.dp)))
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(frac).height(trackH).background(NF_RED, RoundedCornerShape(6.dp)))
        if (focused || scrub != null) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = barW * frac - 11.dp).size(22.dp).background(NF_RED, CircleShape))
        }
        if (scrub != null) {
            val bw = 216.dp
            val bh = 122.dp
            val x = (barW * frac - bw / 2).coerceIn(0.dp, (barW - bw).coerceAtLeast(0.dp))
            Box(
                Modifier.align(Alignment.TopStart).offset(x = x, y = -(bh + 18.dp)).requiredSize(bw, bh)
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xFF111118))
                    .border(2.dp, Color.White, RoundedCornerShape(10.dp)),
            ) {
                val st = story
                if (st != null) {
                    val c = st.cell((shown * 1000).toLong())
                    val bmp = sheets[st.urls[c[0]]]
                    if (bmp != null) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawImage(
                                bmp,
                                srcOffset = IntOffset(c[1] * st.frameW, c[2] * st.frameH),
                                srcSize = IntSize(st.frameW, st.frameH),
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                            )
                        }
                    }
                } else {
                    Img(fallbackThumb, Modifier.fillMaxSize().alpha(0.5f))
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp)
                ) { Txt(fmt(shown), 15, Color.White, true) }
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

private val NF_RED = Color(0xFFF9010A)

/** Netflix-style transport icon: no fill until focused, then a soft white disc. */
@Composable
private fun NfBtn(kind: String, onClick: () -> Unit, focusRequester: FocusRequester? = null) {
    Focusable(onClick, Modifier.size(64.dp), CircleShape, focusRequester) { f ->
        Box(
            Modifier.fillMaxSize().background(if (f) Color(0x33FFFFFF) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { NfIcon(kind, 34.dp, Color.White) }
    }
}

@Composable
private fun NfIcon(kind: String, dia: androidx.compose.ui.unit.Dp, ink: Color) {
    Box(Modifier.size(dia), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            when (kind) {
                "play" -> drawPath(Path().apply { moveTo(w * 0.2f, h * 0.08f); lineTo(w * 0.9f, h * 0.5f); lineTo(w * 0.2f, h * 0.92f); close() }, ink)
                "pause" -> {
                    drawRect(ink, Offset(w * 0.16f, h * 0.08f), Size(w * 0.24f, h * 0.84f))
                    drawRect(ink, Offset(w * 0.60f, h * 0.08f), Size(w * 0.24f, h * 0.84f))
                }
                "next" -> {
                    drawPath(Path().apply { moveTo(w * 0.08f, h * 0.1f); lineTo(w * 0.72f, h * 0.5f); lineTo(w * 0.08f, h * 0.9f); close() }, ink)
                    drawRect(ink, Offset(w * 0.78f, h * 0.1f), Size(w * 0.14f, h * 0.8f))
                }
                "fwd" -> drawSeekArc(ink)
                "back" -> scale(-1f, 1f, Offset(w / 2, h / 2)) { drawSeekArc(ink) }
            }
        }
        if (kind == "back" || kind == "fwd") Txt("10", 11, ink, true)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeekArc(ink: Color) {
    val w = size.width
    val r = w * 0.40f
    val c = Offset(w / 2, size.height / 2)
    drawArc(
        ink, startAngle = -10f, sweepAngle = 300f, useCenter = false,
        topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.085f),
    )
    val a = Math.toRadians(-70.0)
    val px = c.x + r * kotlin.math.cos(a).toFloat()
    val py = c.y + r * kotlin.math.sin(a).toFloat()
    val tx = (-kotlin.math.sin(a)).toFloat()
    val ty = kotlin.math.cos(a).toFloat()
    val nx = -ty
    val ny = tx
    val hl = w * 0.2f
    drawPath(
        Path().apply {
            moveTo(px + tx * hl, py + ty * hl)
            lineTo(px - tx * hl * 0.2f + nx * hl * 0.8f, py - ty * hl * 0.2f + ny * hl * 0.8f)
            lineTo(px - tx * hl * 0.2f - nx * hl * 0.8f, py - ty * hl * 0.2f - ny * hl * 0.8f)
            close()
        },
        ink,
    )
}

@Composable
private fun LoadingOverlay(v: Video, text: String, pct: Float = 0.1f) {
    // a calm wait: the bar always creeps forward and the words say what is happening, so it never looks stuck
    var secs by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); secs++ } }
    val creep = 0.92f * (1f - kotlin.math.exp(-secs / 9f))
    val shown = maxOf(pct, creep)
    val msg = when {
        secs < 5 -> text
        secs < 10 -> "Getting a safe connection to YouTube"
        secs < 18 -> "Almost there. The first video after opening the app takes a little longer"
        else -> "Still working on it in the background. Press Back any time to leave"
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Img(v.bigThumb, Modifier.fillMaxSize().alpha(0.28f))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Txt(if (v.isEpisode || v.isTeaser) v.series else v.title, 28, bold = true, maxLines = 1)
            if (v.episode != null) Txt(if (v.isTeaser) "Teaser - Episode ${v.episode}" else "Episode ${v.episode}", 18, C.sub)
            ProgressLoader(shown, msg, Modifier.width(520.dp), NF_RED)
        }
    }
}
