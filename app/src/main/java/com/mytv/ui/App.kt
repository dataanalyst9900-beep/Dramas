package com.mytv.ui

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.mytv.net.Remote
import com.mytv.net.RemoteCmd
import com.mytv.net.VpnManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.mytv.data.CATEGORIES
import com.mytv.data.Repo
import com.mytv.data.Series
import com.mytv.data.Video
import com.mytv.data.teaserAfter

sealed interface Screen {
    data object Home : Screen
    data object Dramas : Screen
    data object Library : Screen
    data object Channels : Screen
    data object Manage : Screen
    data class ChannelPage(val id: String) : Screen
    data object Discover : Screen
    data object Search : Screen
    data object Settings : Screen
    data object Vpn : Screen
    data object Phone : Screen
    data class Category(val name: String) : Screen
    data class Detail(val key: String) : Screen
    data class Player(val queue: List<String>, val index: Int) : Screen
}

/** Everything is drawn a little smaller (more on screen): the size is a Settings choice. */
@Composable
fun App() {
    val scale by Repo.uiScale.collectAsState()
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * scale, d.fontScale),
    ) { AppBody() }
}

@Composable
private fun AppBody() {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val current = stack.last()
    val videos by Repo.videos.collectAsState()
    val channels by Repo.channels.collectAsState()
    val ready by Repo.ready.collectAsState()
    // only "Dramas" channels are grouped into series by episode number (built in the background); other categories are plain video lists
    val series by Repo.series.collectAsState()
    val otherCats = remember(channels) { channels.map { it.category }.filter { it != "Dramas" }.distinct().sortedBy { CATEGORIES.indexOf(it) } }
    val chName = remember(channels) { channels.associate { it.id to it.title } }

    val ctx = LocalContext.current
    val seriesNow by rememberUpdatedState(series)
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) VpnManager.connect(ctx, Repo.vpnConfig.value, Repo.vpnPerApp.value)
    }
    SideEffect { Remote.depth = stack.size }

    fun push(s: Screen) { stack.add(s) }
    fun tab(s: Screen) { stack.clear(); stack.add(s) }
    fun playSeries(s: Series, i: Int) {
        // queue = Ep N, [teaser of Ep N+1], Ep N+1, [teaser of Ep N+2], ...
        val ids = ArrayList<String>()
        var start = 0
        s.episodes.forEachIndexed { n, e ->
            if (n == i) start = ids.size
            ids.add(e.id)
            if (Repo.playTeasers.value) s.teaserAfter(e)?.let { ids.add(it.id) }
        }
        push(Screen.Player(ids, start))
    }
    fun playVideo(v: Video) {
        val s = series.firstOrNull { it.key == v.groupKey }
        val i = s?.episodes?.indexOfFirst { it.id == v.id } ?: -1
        if (s != null && i >= 0 && !v.isTeaser) playSeries(s, i) else push(Screen.Player(listOf(v.id), 0))
    }

    LaunchedEffect(Unit) {
        Remote.commands.collect { cmd ->
            when (cmd) {
                is RemoteCmd.PlaySeries -> {
                    val s = seriesNow.firstOrNull { it.key == cmd.key }
                    if (s != null) {
                        if (stack.last() is Screen.Player) stack.removeAt(stack.lastIndex)
                        playSeries(s, cmd.index.coerceIn(0, s.episodes.size - 1))
                    }
                }
                is RemoteCmd.VpnConnect -> {
                    val i = VpnService.prepare(ctx)
                    if (i != null) vpnLauncher.launch(i)
                    else VpnManager.connect(ctx, Repo.vpnConfig.value, Repo.vpnPerApp.value)
                }
                is RemoteCmd.PlayerCmd -> {}
            }
        }
    }

    fun playQueue(list: List<Video>, i: Int) { push(Screen.Player(list.map { it.id }, i)) }

    var confirmExit by remember { mutableStateOf(false) }
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }
    // on the first screen, Back asks before closing so it can't close the app by accident
    BackHandler(enabled = stack.size == 1 && !confirmExit) { confirmExit = true }
    BackHandler(enabled = confirmExit) { confirmExit = false }

    if (!ready) {
        Splash()
        return
    }
    // a crash report from the last run is only cleared; nobody needs to see it on screen
    androidx.compose.runtime.LaunchedEffect(Unit) { try { val f = java.io.File(ctx.filesDir, "crash.txt"); if (f.exists()) f.renameTo(java.io.File(ctx.filesDir, "last_crash.txt")) } catch (e: Exception) { } }

    if (current is Screen.Player) {
        PlayerScreen(current.queue, current.index) { stack.removeAt(stack.lastIndex) }
        return
    }

    val navSelected: Screen = when (current) {
        is Screen.Vpn, is Screen.Phone -> Screen.Settings
        is Screen.Manage -> Screen.Settings
        is Screen.ChannelPage -> stack.lastOrNull { it is Screen.Home || it is Screen.Category } ?: Screen.Home
        is Screen.Detail -> stack.lastOrNull { it is Screen.Home || it is Screen.Library || it is Screen.Search || it is Screen.Category } ?: Screen.Home
        else -> current
    }

    val fullBleed = current is Screen.Category || current is Screen.Home
    val entryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val railFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    // the menu is a separate column, so "right" has to be told where to go
    val toContent: () -> Boolean = {
        runCatching { entryFocus.requestFocus() }.isSuccess || fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
    }
    androidx.compose.runtime.LaunchedEffect(current) {
        if (current is Screen.Home || current is Screen.Category) { kotlinx.coroutines.delay(250); runCatching { entryFocus.requestFocus() } }
    }
    val toRail: () -> Unit = { runCatching { railFocus.requestFocus() } }
    // the menu order is the person's own: hold OK on an item, then move it up or down
    val railPrefs = remember { ctx.getSharedPreferences("dramatv", android.content.Context.MODE_PRIVATE) }
    var railOrder by remember { mutableStateOf((railPrefs.getString("railOrder", "") ?: "").split(",").filter { it.isNotBlank() }) }
    val railItems = remember(railOrder) { RAIL.sortedBy { r -> railOrder.indexOf(r.label).let { if (it < 0) 99 else it } } }
    var reordering by remember { mutableStateOf<String?>(null) }
    val moveRail: (String, Int) -> Unit = { label, d ->
        val l = railItems.map { it.label }.toMutableList()
        val i = l.indexOf(label); val j = i + d
        if (i >= 0 && j in l.indices) { l.removeAt(i); l.add(j, label); railOrder = l; railPrefs.edit().putString("railOrder", l.joinToString(",")).apply() }
    }
    Box(Modifier.fillMaxSize().focusProperties { canFocus = !confirmExit }.onKeyEvent { e ->
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionLeft) {
            if (!fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)) toRail()
            true
        } else false
    }) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
        if (!fullBleed) SideRail(navSelected, railItems, false, railFocus, toContent, { tab(it) }, reordering, { reordering = it }, moveRail, { reordering = null })
        Column(Modifier.weight(1f).fillMaxHeight()) {
        UpdateBanner()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (current) {
                is Screen.Category -> Board(
                    current.name, series, videos,
                    onSeries = { push(Screen.Detail(it.key)) },
                    onPlayFrom = { s, i -> playSeries(s, i) },
                    onPlayVideos = { l, i -> playQueue(l, i) },
                    onSeeAll = { push(Screen.ChannelPage(it.id)) },
                    onDiscover = { tab(Screen.Discover) },
                    inset = 40.dp, entryFocus = entryFocus, onLeftEdge = toRail,
                )
                is Screen.Home -> Board(
                    "Dramas", series, videos,
                    onSeries = { push(Screen.Detail(it.key)) },
                    onPlayFrom = { s, i -> playSeries(s, i) },
                    onPlayVideos = { l, i -> playQueue(l, i) },
                    onSeeAll = { push(Screen.ChannelPage(it.id)) },
                    onDiscover = { tab(Screen.Discover) },
                    inset = 40.dp, entryFocus = entryFocus, onLeftEdge = toRail,
                )
                is Screen.ChannelPage -> {
                    val ch = channels.firstOrNull { it.id == current.id }
                    if (ch != null) ChannelPage(ch, series, videos, { push(Screen.Detail(it.key)) }, { l, i -> playQueue(l, i) })
                }
                is Screen.Library -> LibraryScreen(series) { push(Screen.Detail(it.key)) }
                is Screen.Dramas -> Unit
                is Screen.Channels -> Unit
                is Screen.Manage -> ChannelsScreen(series, videos) { push(Screen.Phone) }
                is Screen.Discover -> DiscoverScreen()
                is Screen.Search -> SearchScreen(series, videos, { push(Screen.Detail(it.key)) }, { playVideo(it) })
                is Screen.Settings -> SettingsScreen({ push(Screen.Manage) }, { push(Screen.Phone) })
                is Screen.Vpn -> VpnScreen { push(Screen.Phone) }
                is Screen.Phone -> PhoneScreen()
                is Screen.Detail -> {
                    val s = series.firstOrNull { it.key == current.key }
                    if (s != null) DetailScreen(
                        s, chName[s.channelId] ?: "",
                        more = series.filter { it.channelId == s.channelId && it.key != s.key }.take(14),
                        onOpen = { stack[stack.lastIndex] = Screen.Detail(it.key) },
                    ) { ser, i -> playSeries(ser, i) }
                    else Centered { Txt("This drama is no longer in your library", 20, C.sub) }
                }
                is Screen.Player -> {}
            }
        }
        }
    }
    // on the browsing pages the picture runs behind the menu, so the rail floats over it
    if (fullBleed) SideRail(navSelected, railItems, true, railFocus, toContent, { tab(it) }, reordering, { reordering = it }, moveRail, { reordering = null })
    val dl by com.mytv.Updater.progress.collectAsState()
    dl?.let { UpdateOverlay(it) }
    if (confirmExit) {
        ExitDialog(onStay = { confirmExit = false }, onExit = { (ctx as? Activity)?.finish() })
    }
    }
}

/** Shown for the moment it takes to read the saved library, instead of a black screen. */
@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("MY", 52, C.accent, true)
                Txt(" TV", 52, C.text, true)
            }
            val p by Repo.loadProgress.collectAsState()
            val stage by Repo.loadStage.collectAsState()
            ProgressLoader(p, stage, Modifier.width(380.dp))
        }
    }
}

@Composable
private fun ExitDialog(onStay: () -> Unit, onExit: () -> Unit) {
    val stayFr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { stayFr.requestFocus() } catch (e: Exception) { } }
    // Back on this dialog means "keep watching", whichever way the remote delivers it
    BackHandler { onStay() }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xD9000000))
            .onPreviewKeyEvent { e ->
                if (e.key == androidx.compose.ui.input.key.Key.Back || e.key == androidx.compose.ui.input.key.Key.Escape) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onStay()
                    true
                } else false
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(520.dp).clip(shape)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF2E2140), androidx.compose.ui.graphics.Color(0xFF1C1324))))
                .border(androidx.compose.foundation.BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0x33FFFFFF)), shape)
                .padding(horizontal = 36.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row {
                Txt("MY", 34, C.accent, true)
                Txt(" TV", 34, androidx.compose.ui.graphics.Color.White, true)
            }
            Spacer(Modifier.height(6.dp))
            Txt("Leaving already?", 24, bold = true)
            Txt("Your place in every drama is saved.", 15, C.sub)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Focusable(onStay, Modifier.weight(1f).height(54.dp), androidx.compose.foundation.shape.RoundedCornerShape(14.dp), stayFr) { f ->
                    Box(
                        Modifier.fillMaxSize().background(if (f) androidx.compose.ui.graphics.Color(0xFFFF2A32) else C.accent),
                        contentAlignment = Alignment.Center,
                    ) { Txt("Keep watching", 18, androidx.compose.ui.graphics.Color.White, true) }
                }
                Focusable(onExit, Modifier.weight(1f).height(54.dp), androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) { f ->
                    Box(
                        Modifier.fillMaxSize().background(if (f) androidx.compose.ui.graphics.Color(0x55FFFFFF) else androidx.compose.ui.graphics.Color(0x26FFFFFF)),
                        contentAlignment = Alignment.Center,
                    ) { Txt("Close app", 18, androidx.compose.ui.graphics.Color.White, true) }
                }
            }
        }
    }
}

@Composable
private fun TopNav(selected: Screen, cats: List<String>, onSelect: (Screen) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = C.margin, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt("MY", 30, C.accent, true)
        Txt(" TV", 30, C.text, true)
        Spacer(Modifier.width(36.dp))
        // text tabs with a turquoise underline for the active one; they scroll sideways when there are many categories
        val tabs = listOf<Pair<String, Screen>>(
            "Home" to Screen.Home, "Channels" to Screen.Channels, "Dramas" to Screen.Dramas,
            "My Library" to Screen.Library, "Discover" to Screen.Discover,
        )
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        ) {
            items(tabs.size) { i -> NavTab(tabs[i].first, selected == tabs[i].second) { onSelect(tabs[i].second) } }
        }
        Spacer(Modifier.width(8.dp))
        NavIcon("search", selected == Screen.Search) { onSelect(Screen.Search) }
        Spacer(Modifier.width(6.dp))
        NavIcon("settings", selected == Screen.Settings) { onSelect(Screen.Settings) }
    }
}

@Composable
private fun NavTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) { f ->
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(label, 19, if (selected || f) C.text else C.sub, selected, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.width(26.dp).height(3.dp).background(if (selected) C.accent else androidx.compose.ui.graphics.Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
        }
    }
}

/** Search / settings icons, drawn here so they don't depend on any icon font. */
@Composable
private fun NavIcon(kind: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(onClick, Modifier.width(48.dp).height(44.dp), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) { f ->
        val tint = if (selected || f) C.accent else C.sub
        Box(Modifier.fillMaxSize()) {
            androidx.compose.foundation.Canvas(Modifier.align(Alignment.Center).width(24.dp).height(24.dp)) {
                val w = size.width
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.1f)
                if (kind == "search") {
                    drawCircle(tint, radius = w * 0.32f, center = androidx.compose.ui.geometry.Offset(w * 0.42f, w * 0.42f), style = stroke)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.66f, w * 0.66f), androidx.compose.ui.geometry.Offset(w * 0.93f, w * 0.93f),
                        strokeWidth = w * 0.12f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                } else {
                    val c = androidx.compose.ui.geometry.Offset(w / 2, w / 2)
                    drawCircle(tint, radius = w * 0.2f, center = c, style = stroke)
                    for (k in 0 until 8) {
                        val a = Math.toRadians(k * 45.0)
                        val dx = kotlin.math.cos(a).toFloat()
                        val dy = kotlin.math.sin(a).toFloat()
                        drawLine(tint, androidx.compose.ui.geometry.Offset(c.x + dx * w * 0.3f, c.y + dy * w * 0.3f),
                            androidx.compose.ui.geometry.Offset(c.x + dx * w * 0.44f, c.y + dy * w * 0.44f),
                            strokeWidth = w * 0.14f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            }
            if (selected) Box(Modifier.align(Alignment.BottomCenter).width(22.dp).height(3.dp).background(C.accent))
        }
    }
}

private val RAIL = listOf(
    RailItem("search", "Search", Screen.Search),
    RailItem("tv", "Dramas", Screen.Home),
    RailItem("news", "News", Screen.Category("News")),
    RailItem("cartoon", "Cartoons", Screen.Category("Cartoons")),
    RailItem("vlog", "Vlogs", Screen.Category("Vloggers")),
    RailItem("info", "Learn", Screen.Category("Informative")),
    RailItem("movie", "Punjabi", Screen.Category("Punjabi")),
    RailItem("list", "My List", Screen.Library),
    RailItem("add", "Add", Screen.Discover),
    RailItem("settings", "Settings", Screen.Settings),
)
