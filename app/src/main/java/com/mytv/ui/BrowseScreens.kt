package com.mytv.ui

import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mytv.data.CATEGORIES
import com.mytv.data.Repo
import com.mytv.data.Series
import com.mytv.data.Video
import com.mytv.data.newEpisodes
import com.mytv.data.resumeTarget

// ------------------------------------------------------------------ Dramas (all series)

@Composable
fun DramasScreen(series: List<Series>, onSeries: (Series) -> Unit, onChannels: () -> Unit) {
    val channels by Repo.channels.collectAsState()
    val dramaChannels = remember(channels) { channels.filter { it.category == "Dramas" } }
    var channelFilter by remember { mutableStateOf<String?>(null) }
    val chName = remember(channels) { channels.associate { it.id to it.title } }
    val list = remember(series, channelFilter) { series.filter { channelFilter == null || it.channelId == channelFilter } }

    if (dramaChannels.isEmpty() || series.isEmpty()) {
        Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Txt("Welcome to MyTV", 34, bold = true)
                Txt(
                    if (dramaChannels.isEmpty()) "Add a YouTube drama channel and its dramas will be organised here."
                    else "No full episodes found yet. Open Channels and press Refresh.",
                    18, C.sub,
                )
                TvButton("Open Channels", onChannels, primary = true)
            }
        }
        return
    }
    val progress by Repo.progress.collectAsState()
    val seen by Repo.seen.collectAsState()
    val cols = gridColumns()
    Column(Modifier.fillMaxSize().padding(horizontal = C.margin)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Txt("Dramas", 32, bold = true)
            Txt("${list.size} shows", 17, C.sub, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        // compact filters: All Dramas + each drama channel, with their real counts
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            item { Chip("All Dramas (${series.size})", channelFilter == null) { channelFilter = null } }
            items(dramaChannels, key = { it.id }) { ch ->
                Chip("${ch.title} (${series.count { it.channelId == ch.id }})", channelFilter == ch.id) { channelFilter = ch.id }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 40.dp),
        ) {
            items(list, key = { it.key }) { s ->
                val n = s.newEpisodes(progress, seen)
                MediaCard(
                    s.thumb, s.title,
                    "Latest: Ep ${s.newest.episode}" + (chName[s.channelId]?.let { "  -  $it" } ?: ""),
                    { onSeries(s) }, Modifier.fillMaxWidth(),
                    badge = if (n > 0) (if (n == 1) "NEW EP" else "$n NEW") else null,
                    corner = "${s.episodes.size} eps",
                )
            }
        }
    }
}

// ------------------------------------------------------------------ Series detail

@Composable
fun DetailScreen(
    s: Series, channelName: String, more: List<Series>, onOpen: (Series) -> Unit,
    onPlay: (Series, Int) -> Unit,
) {
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    var newestFirst by remember { mutableStateOf(true) }
    val (resumeEp, hasHistory) = remember(s, progress) { s.resumeTarget(progress) }
    val eps = remember(s, newestFirst) { if (newestFirst) s.episodes.reversed() else s.episodes }
    val inList = s.key in favs
    androidx.compose.runtime.LaunchedEffect(s.key, s.newest.episode) { Repo.markSeen(s.key, s.newest.episode ?: 0) }
    val watchedCount = s.episodes.count { progress[it.id]?.watched == true }
    val playFr = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(s.key) { try { playFr.requestFocus() } catch (e: Exception) { } }
    val cw = cardWidth()
    val sc by Repo.uiScale.collectAsState()
    // the screen height in the app's own (scaled) units, so the picture really is a big 16:9 header
    val heroH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp / sc * 0.78f).dp
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var heroFocused by remember { mutableStateOf(false) }
    // while the Watch/My List buttons have focus the page stays put: focusing them must never scroll the picture away
    androidx.compose.runtime.LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { heroFocused && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) }
            .collect { off -> if (off) listState.scrollToItem(0) }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(heroH).onPreviewKeyEvent { e ->
                // leaving the hero downwards: release the pin first, so the page scrolls smoothly with no snap-back
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (e.key == androidx.compose.ui.input.key.Key.DirectionDown || e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.DirectionCenter)) heroFocused = false
                false
            }.onFocusChanged { heroFocused = it.hasFocus }) {
                Img(s.newest.hdThumb, Modifier.fillMaxSize(), s.newest.bigThumb)
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to C.bg, 0.4f to Color(0xCC1C1324), 0.75f to Color.Transparent)))
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.6f to Color.Transparent, 1f to C.bg)))
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = C.margin, bottom = 24.dp).fillMaxWidth(0.6f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Txt(s.title, 32, bold = true, maxLines = 2)
                    Txt(channelName, 17, C.accent, true, maxLines = 1)
                    Txt("${s.episodes.size} episodes  -  $watchedCount watched  -  latest: Episode ${s.newest.episode}", 15, C.sub, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvButton("Watch now (Ep ${s.newest.episode})", { onPlay(s, s.episodes.size - 1) }, primary = true, focusRequester = playFr)
                        if (hasHistory && resumeEp.id != s.newest.id) {
                            TvButton("Resume Ep ${resumeEp.episode}", { onPlay(s, s.episodes.indexOf(resumeEp)) })
                        }
                        TvButton("From Ep ${s.first.episode}", { onPlay(s, 0) })
                        TvButton(if (inList) "In My List" else "+ My List", { Repo.toggleFavorite(s.key, s.newest.episode ?: 0) })
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = C.margin, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Txt("Episodes", 24, bold = true)
                Chip(if (newestFirst) "Newest first" else "Oldest first", false) { newestFirst = !newestFirst }
            }
        }
        items(eps, key = { it.id }) { v ->
            val p = progress[v.id]
            Box(Modifier.padding(horizontal = C.margin, vertical = 5.dp)) {
                Focusable({ onPlay(s, s.episodes.indexOf(v)) }, Modifier.fillMaxWidth(), RoundedCornerShape(8.dp)) { f ->
                    Row(
                        Modifier.fillMaxWidth().background(if (f) C.surface2 else C.surface).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(Modifier.width(170.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))) {
                            Img(v.thumb, Modifier.fillMaxSize())
                            if (p != null && !p.watched) ProgressBar(p.fraction, Modifier.align(Alignment.BottomStart))
                        }
                        Column(Modifier.weight(1f)) {
                            Txt("Episode ${v.episode}", 20, bold = true)
                            Txt(v.title, 14, C.sub, maxLines = 2)
                            if (p?.watched == true) Txt("WATCHED", 13, C.accent, true)
                            else if (p != null) Txt("Resume at ${(p.pos / 60)} min", 13, C.accent, true)
                        }
                    }
                }
            }
        }
        if (more.isNotEmpty()) item {
            Column(Modifier.padding(top = 16.dp)) {
                Txt("More from $channelName", 22, bold = true, modifier = Modifier.padding(start = C.margin, bottom = 2.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = C.margin, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(more, key = { "mo" + it.key }) { m ->
                        MediaCard(m.thumb, m.title, "Ep ${m.newest.episode}", { onOpen(m) }, Modifier.width(cw))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Channels

/** Refresh button that visibly works: spinner + "Refreshing" while running, "Queued" while it waits for its turn. */
@Composable
fun RefreshButton(state: String?, onClick: () -> Unit, idle: String = "Refresh", running: String = "Refreshing") {
    val working = state == "running" || state == "queued"
    Focusable(onClick, shape = RoundedCornerShape(8.dp)) { f ->
        Row(
            Modifier.background(if (working) C.surface2 else if (f) C.surface2 else C.surface)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (working) androidx.compose.material3.CircularProgressIndicator(
                color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 2.5.dp, modifier = Modifier.size(18.dp),
            )
            Txt(if (state == "running") running else if (state == "queued") "Queued" else idle, 17, if (working) C.green else C.text, true)
        }
    }
}

@Composable
fun ChannelsScreen(series: List<Series>, videos: List<Video>, onPhone: () -> Unit) {
    val channels by Repo.channels.collectAsState()
    val status by Repo.status.collectAsState()
    val busy by Repo.busy.collectAsState()
    val info by Repo.refreshInfo.collectAsState()
    val autoSort by Repo.autoSort.collectAsState()
    var input by remember { mutableStateOf("") }
    var addCat by remember { mutableStateOf("Dramas") }
    var confirmId by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf<String?>(null) }
    val shown = remember(channels, filter) { channels.filter { filter == null || it.category == filter } }
    val cats = remember(channels) { channels.map { it.category }.distinct().sortedBy { CATEGORIES.indexOf(it) } }
    val anyRunning = info.values.any { it.state == "running" || it.state == "queued" }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("Channels", 28, bold = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvField(
                value = input,
                onValueChange = { input = it },
                placeholder = "Paste a channel link or @handle, e.g. @ARYDigital",
                modifier = Modifier.weight(1f),
                )
            TvButton("Add", { if (input.isNotBlank()) { Repo.addChannelAsync(input, addCat); input = "" } }, primary = true)
            TvButton("Add from phone", onPhone)
            RefreshButton(if (anyRunning) "running" else null, { Repo.refreshAll() }, idle = "Refresh all", running = "Refreshing all")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Add as:", 15, C.sub)
            CATEGORIES.forEach { c -> Chip(c, addCat == c) { addCat = c } }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Show:", 15, C.sub)
            Chip("All", filter == null) { filter = null }
            cats.forEach { c -> Chip(c, filter == c) { filter = c } }
            Spacer(Modifier.weight(1f))
            TvButton(
                if (autoSort) "Order: most watched first" else "Order: my arrangement",
                { Repo.setAutoSort(!autoSort) },
                tint = if (autoSort) C.green else null,
            )
        }
        if (status.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) androidx.compose.material3.CircularProgressIndicator(
                    color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 2.5.dp, modifier = Modifier.size(16.dp),
                )
                Txt(status, 15, if (busy) C.green else C.sub, maxLines = 3)
            }
        }
        if (channels.isEmpty()) {
            Txt("No channels yet. Add one above, pick from Discover, or use \"Add from phone\" to type on your phone.", 18, C.sub)
        }
        val videoCounts = remember(videos) { videos.groupingBy { it.channelId }.eachCount() }
        val seriesCounts = remember(series) { series.groupingBy { it.channelId }.eachCount() }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(shown, key = { it.id }) { ch ->
                val count = videoCounts[ch.id] ?: 0
                val dramas = seriesCounts[ch.id] ?: 0
                val pic = ch.thumb
                val ri = info[ch.id]
                val working = ri != null && (ri.state == "running" || ri.state == "queued")
                val pos = shown.indexOfFirst { it.id == ch.id }
                val plays = Repo.usesOf(ch.id)
                Column(
                    Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(12.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Img(pic, Modifier.size(56.dp).clip(CircleShape))
                        Column(Modifier.weight(1f)) {
                            Txt(ch.title, 20, bold = true, maxLines = 1)
                            Txt("${ch.category}  -  $count videos" + (if (ch.category == "Dramas") "  -  $dramas dramas" else "") +
                                (if (ch.isPlaylist) "  -  playlist" else "") +
                                (if (plays > 0) "  -  played $plays x" else ""), 14, C.sub)
                            if (ri != null) {
                                Txt(
                                    (if (ri.state == "done") "Done: " else if (ri.state == "error") "" else "") + ri.text.removePrefix("Updated: "),
                                    14, if (ri.state == "error") Color(0xFFFF6B6B) else C.green, bold = ri.state != "queued", maxLines = 2,
                                )
                            }
                        }
                    }
                    if (working) androidx.compose.material3.LinearProgressIndicator(
                        Modifier.fillMaxWidth().height(4.dp), color = C.green, trackColor = Color(0x33FFFFFF),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (pos > 0) TvButton("Move up", { Repo.swapChannels(ch.id, shown[pos - 1].id) })
                        if (pos < shown.lastIndex) TvButton("Move down", { Repo.swapChannels(ch.id, shown[pos + 1].id) })
                        TvButton(ch.category, {
                            Repo.setCategory(ch.id, CATEGORIES[(CATEGORIES.indexOf(ch.category) + 1) % CATEGORIES.size])
                        })
                        RefreshButton(ri?.state, { Repo.refreshOne(ch) })
                        TvButton(if (confirmId == ch.id) "Sure? Press again" else "Remove", {
                            if (confirmId == ch.id) { Repo.removeChannel(ch); confirmId = null } else confirmId = ch.id
                        })
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Other categories (news, shows...)

@Composable
fun CategoryScreen(name: String, onPlay: (List<Video>, Int) -> Unit) {
    val channels by Repo.channels.collectAsState()
    val videos by Repo.videos.collectAsState()
    val progress by Repo.progress.collectAsState()
    val mine = remember(channels, name) { channels.filter { it.category == name } }
    var filter by remember { mutableStateOf<String?>(null) }
    val list = remember(videos, mine, filter) {
        val ids = mine.map { it.id }.toSet()
        videos.filter { it.channelId in ids && (filter == null || it.channelId == filter) }.sortedByDescending { it.published }
    }
    val chName = remember(mine) { mine.associate { it.id to it.title } }
    val cols = gridColumns()
    Column(Modifier.fillMaxSize().padding(horizontal = C.margin), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Txt(name, 32, bold = true)
            Txt("${list.size} videos", 17, C.sub, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (mine.size > 1) androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            item { Chip("All", filter == null) { filter = null } }
            items(mine, key = { it.id }) { ch -> Chip(ch.title, filter == ch.id) { filter = ch.id } }
        }
        if (list.isEmpty()) Txt("No videos yet. Press Refresh on the channel (Channels tab).", 18, C.sub)
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
        ) {
            items(list, key = { it.id }) { v ->
                MediaCard(
                    v.thumb, v.title, chName[v.channelId] ?: "", { onPlay(list, list.indexOf(v)) }, Modifier.fillMaxWidth(),
                    frac = progress[v.id]?.fraction ?: 0f,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ Search

@Composable
fun SearchScreen(series: List<Series>, videos: List<Video>, onSeries: (Series) -> Unit, onVideo: (Video) -> Unit) {
    var q by remember { mutableStateOf("") }
    val query = q.trim()
    val hitSeries = remember(query, series) {
        if (query.length < 2) emptyList() else series.filter { it.title.contains(query, true) }.take(40)
    }
    val hitVideos = remember(query, videos) {
        if (query.length < 2) emptyList() else {
            val inSeries = HashSet<String>()
            videos.asSequence().filter { it.title.contains(query, true) }.take(40).toList().also { l -> l.forEach { inSeries.add(it.id) } }
        }
    }
    // anything not in the library comes straight from YouTube after a short pause in typing
    var web by remember { mutableStateOf<List<Video>>(emptyList()) }
    var webBusy by remember { mutableStateOf(false) }
    var webErr by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(query) {
        web = emptyList(); webErr = ""
        if (query.length < 3) { webBusy = false; return@LaunchedEffect }
        webBusy = true
        kotlinx.coroutines.delay(550)
        try {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.mytv.data.YouTube.searchVideos(query) }
            val have = videos.asSequence().map { it.id }.toHashSet()
            web = r.filter { it.id !in have }
            web.forEach { Repo.adhoc[it.id] = it }
            if (r.isEmpty()) webErr = "Nothing found on YouTube for \"$query\"."
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            webErr = "YouTube search failed: ${e.message ?: "no connection"}"
        } finally { webBusy = false }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvField(
            value = q,
            onValueChange = { q = it },
            placeholder = "Search a drama, show, news or any video...",
            modifier = Modifier.fillMaxWidth(),
            autoEdit = true,
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            if (hitSeries.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Txt("In your library - dramas", 18, bold = true) }
                items(hitSeries, key = { "s" + it.key }) { s ->
                    MediaCard(s.thumb, s.title, "${s.episodes.size} episodes", { onSeries(s) }, Modifier.fillMaxWidth())
                }
            }
            if (hitVideos.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Txt("In your library - videos", 18, bold = true) }
                items(hitVideos, key = { "v" + it.id }) { v ->
                    MediaCard(v.thumb, if (v.isEpisode || v.isTeaser) v.series else v.title, if (v.episode != null) "Episode ${v.episode}" else "", { onVideo(v) }, Modifier.fillMaxWidth())
                }
            }
            if (query.length >= 3) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt("From YouTube", 18, bold = true)
                        if (webBusy) androidx.compose.material3.CircularProgressIndicator(
                            color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 2.5.dp, modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (webErr.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Txt(webErr, 15, C.sub) }
                items(web, key = { "w" + it.id }) { v ->
                    MediaCard(v.thumb, v.title, v.series, { onVideo(v) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}


// ------------------------------------------------------------------ My Library (My List / Watch History, like ARY Plus)

@Composable
fun LibraryScreen(series: List<Series>, onSeries: (Series) -> Unit) {
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    val seen by Repo.seen.collectAsState()
    val channels by Repo.channels.collectAsState()
    val chName = remember(channels) { channels.associate { it.id to it.title } }
    var tab by remember { mutableStateOf(0) }
    val myList = remember(series, favs) { series.filter { it.key in favs } }
    val history = remember(series, progress) {
        series.mapNotNull { s ->
            val t = s.episodes.mapNotNull { progress[it.id]?.updated }.maxOrNull() ?: return@mapNotNull null
            s to t
        }.sortedByDescending { it.second }.map { it.first }
    }
    val list = if (tab == 0) myList else history
    Column(Modifier.fillMaxSize().padding(horizontal = C.margin)) {
        Txt("My Library", 28, bold = true, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 12.dp)) {
            Chip("My List (${myList.size})", tab == 0) { tab = 0 }
            Chip("Watch History (${history.size})", tab == 1) { tab = 1 }
        }
        if (list.isEmpty()) {
            Centered { Txt(if (tab == 0) "Nothing in My List yet - add dramas from their details page." else "Nothing watched yet.", 18, C.sub) }
        } else LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
        ) {
            items(list, key = { it.key }) { s ->
                val n = s.newEpisodes(progress, seen)
                MediaCard(
                    s.thumb, s.title, "Latest: Ep ${s.newest.episode}" + (chName[s.channelId]?.let { "  -  $it" } ?: ""),
                    { onSeries(s) }, Modifier.fillMaxWidth(),
                    badge = if (n > 0) (if (n == 1) "NEW EP" else "$n NEW") else null,
                )
            }
        }
    }
}
