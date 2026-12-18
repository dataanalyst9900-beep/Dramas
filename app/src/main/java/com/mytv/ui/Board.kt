package com.mytv.ui

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.mytv.data.Channel
import com.mytv.data.Repo
import com.mytv.data.Series
import com.mytv.data.Video
import com.mytv.data.finished
import com.mytv.data.newEpisodes
import com.mytv.data.newMark
import com.mytv.data.resumeTarget
import kotlinx.coroutines.delay

private class Slide(val title: String, val sub: String, val tag: String, val image: String, val fallback: String, val onPlay: () -> Unit, val onInfo: (() -> Unit)?, val logo: String? = null, val channel: String = "")
private class ResumeCard(val image: String, val title: String, val info: String, val frac: Float, val at: Long, val onClick: () -> Unit)

val SORT_MODES = listOf("popular" to "Most popular", "watched" to "Most watched", "az" to "A - Z", "newest" to "Newest upload")

fun categoryLabel(cat: String) = when (cat) {
    "Vloggers" -> "Vlogs"
    "Punjabi" -> "Punjabi Movies"
    "Dramas" -> "Dramas"
    else -> cat
}

private fun ago(ms: Long): String {
    val d = (System.currentTimeMillis() - ms) / 86_400_000L
    return when {
        d <= 0 -> "today"
        d == 1L -> "yesterday"
        d < 30 -> "$d days ago"
        d < 365 -> "${d / 30} months ago"
        else -> "${d / 365} years ago"
    }
}

/**
 * One category as a streaming-app page: a slideshow of the newest uploads on top, Continue Watching, then one row per
 * channel. Every category (Dramas, Cartoons, Vlogs ...) uses this same layout.
 */
@Composable
fun Board(
    cat: String,
    series: List<Series>,
    videos: List<Video>,
    onSeries: (Series) -> Unit,
    onPlayFrom: (Series, Int) -> Unit,
    onPlayVideos: (List<Video>, Int) -> Unit,
    onSeeAll: (Channel) -> Unit,
    onDiscover: () -> Unit,
    inset: androidx.compose.ui.unit.Dp = 0.dp,
    entryFocus: androidx.compose.ui.focus.FocusRequester? = null,
    onLeftEdge: () -> Unit = {},
) {
    val allChannels by Repo.channels.collectAsState()
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    val seen by Repo.seen.collectAsState()
    val subs by Repo.subs.collectAsState()
    val sorts by Repo.sortModes.collectAsState()
    val mode = sorts[cat] ?: "popular"
    val isDrama = cat == "Dramas"
    val isNews = cat == "News"
    val channels = remember(allChannels, cat) { allChannels.filter { it.category == cat } }
    val chIds = remember(channels) { channels.map { it.id }.toSet() }
    val chName = remember(channels) { channels.associate { it.id to it.title } }
    val chSeries = remember(series, chIds, progress) { series.filter { it.channelId in chIds && !it.finished(progress) }.groupBy { it.channelId } }
    val chVideos = remember(videos, chIds) {
        videos.filter { it.channelId in chIds && !it.isTeaser }.groupBy { it.channelId }
            .mapValues { (_, l) -> l.sortedByDescending { it.published }.take(16) }
    }

    val m = C.margin + inset
    if (channels.isEmpty()) {
        Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt("No ${categoryLabel(cat)} channels yet", 28, bold = true)
                Txt("Channels download automatically when you are online. You can also add your own.", 17, C.sub)
                TvButton("Add channels", onDiscover, primary = true)
            }
        }
        return
    }

    // ---- slideshow: the newest uploads; dramas you follow or watch most come first
    val slides = remember(cat, series, chSeries, chVideos, progress, favs) {
        if (isDrama) {
            val cands = chSeries.values.flatten()
            fun uses(s: Series) = s.episodes.count { progress[it.id] != null }
            fun followed(s: Series) = s.key in favs || s.episodes.any { (progress[it.id]?.pos ?: 0L) >= 600L }
            cands.sortedWith(compareByDescending<Series> { followed(it) }.thenByDescending { uses(it) }.thenByDescending { it.latestPublished })
                .take(8).map { s ->
                    val n = s.newMark(progress, seen)
                    Slide(
                        s.title,
                        "Episode ${s.newest.episode}  -  ${chName[s.channelId] ?: ""}  -  ${ago(s.latestPublished)}",
                        if (n > 0) "NEW EPISODE" else if (s.key in favs) "IN MY LIST" else "LATEST",
                        s.newest.hdThumb, s.newest.bigThumb, { onPlayFrom(s, s.episodes.lastIndex) }, { onSeries(s) },
                    )
                }
        } else {
            val order = channels.sortedByDescending { Repo.usesOf(it.id) }
            val firsts = order.mapNotNull { chVideos[it.id]?.firstOrNull() }
            val rest = order.flatMap { chVideos[it.id].orEmpty().drop(1).take(1) }
            (if (isNews) firsts else firsts + rest).take(8).map { v ->
                Slide(v.title, if (isNews) "${chName[v.channelId] ?: ""}  -  streaming now" else "${chName[v.channelId] ?: ""}  -  ${ago(v.published)}", if (isNews) "LIVE NOW" else "NEW", v.hdThumb, v.bigThumb, { onPlayVideos(listOf(v), 0) }, null,
                    channels.firstOrNull { it.id == v.channelId }?.thumb, chName[v.channelId] ?: "")
            }
        }
    }

    // ---- continue watching
    val resume = remember(cat, series, videos, progress, chIds) {
        if (isNews) emptyList() else if (isDrama) {
            series.filter { it.channelId in chIds }.mapNotNull { s ->
                val touched = s.episodes.mapNotNull { progress[it.id] }
                if (touched.isEmpty()) return@mapNotNull null
                val (ep, _) = s.resumeTarget(progress)
                val p = progress[ep.id]
                if (p != null && p.watched) return@mapNotNull null
                val left = p?.let { ((it.dur - it.pos) / 60).coerceAtLeast(1) }
                ResumeCard(
                    ep.thumb, s.title, if (left != null) "Ep ${ep.episode}  -  $left min left" else "Up next: Ep ${ep.episode}",
                    p?.fraction ?: 0f, touched.maxOf { it.updated }, { onPlayFrom(s, s.episodes.indexOf(ep)) },
                )
            }
        } else {
            videos.filter { it.channelId in chIds }.mapNotNull { v ->
                val p = progress[v.id] ?: return@mapNotNull null
                if (p.watched || p.fraction < 0.02f) return@mapNotNull null
                ResumeCard(v.thumb, v.title, "${((p.dur - p.pos) / 60).coerceAtLeast(1)} min left", p.fraction, p.updated, { onPlayVideos(listOf(v), 0) })
            }
        }.sortedByDescending { it.at }.take(14)
    }

    val sorted = remember(channels, mode, subs, chVideos, chSeries, progress) {
        when (mode) {
            "watched" -> channels.sortedByDescending { Repo.usesOf(it.id) }
            "az" -> channels.sortedBy { it.title.lowercase() }
            "newest" -> channels.sortedByDescending { c ->
                maxOf(chSeries[c.id].orEmpty().maxOfOrNull { it.latestPublished } ?: 0L, chVideos[c.id].orEmpty().maxOfOrNull { it.published } ?: 0L)
            }
            else -> channels.sortedByDescending { subs[it.id] ?: 0L }
        }
    }

    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    var heroFocused by remember { mutableStateOf(false) }
    BoxWithConstraints(
        Modifier.fillMaxSize().onKeyEvent { e ->
            // Left from the first tile of a row goes to the menu
            if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) {
                if (!fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)) onLeftEdge()
                true
            } else false
        }
    ) {
        val cw = (maxWidth - m - C.margin) / 4.3f
        val heroH = maxHeight * 0.82f
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // while focus is on the slideshow buttons the list is pinned to the top: focusing them must never scroll the page
        LaunchedEffect(cat) {
            androidx.compose.runtime.snapshotFlow { heroFocused && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) }
                .collect { off -> if (off) listState.scrollToItem(0) }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "hero") {
                Box(Modifier.onPreviewKeyEvent { e ->
                // leaving the hero downwards: release the pin first, so the page scrolls smoothly with no snap-back
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (e.key == androidx.compose.ui.input.key.Key.DirectionDown || e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.DirectionCenter)) heroFocused = false
                false
            }.onFocusChanged { heroFocused = it.hasFocus }) { if (slides.isNotEmpty()) Slideshow(slides, heroH, m, entryFocus) else Spacer(Modifier.height(8.dp)) }
            }
            if (resume.isNotEmpty()) item(key = "resume") {
                Column(Modifier.padding(top = 6.dp)) {
                    SectionHeader("Continue Watching", start = m)
                    LazyRow(contentPadding = PaddingValues(horizontal = m, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(resume.size) { i ->
                            val r = resume[i]
                            MediaCard(r.image, r.title, r.info, r.onClick, Modifier.width(cw), frac = r.frac, infoColor = C.accent)
                        }
                    }
                }
            }
            item(key = "sort") {
                Row(
                    Modifier.fillMaxWidth().padding(start = m, end = m, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Txt("Sort channels:", 15, C.sub)
                    SORT_MODES.forEach { (k, label) -> Chip(label, mode == k) { Repo.setSort(cat, k) } }
                }
            }
            if (isNews) item(key = "newsrow") {
                val live = sorted.mapNotNull { c -> chVideos[c.id]?.firstOrNull() }
                Column(Modifier.padding(top = 8.dp)) {
                    SectionHeader("Live now", start = m)
                    LazyRow(contentPadding = PaddingValues(horizontal = m, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(live, key = { _, v -> "n" + v.id }) { i, v ->
                            MediaCard(v.thumb, v.title, (chName[v.channelId] ?: "") + "  -  LIVE", { onPlayVideos(live, i) }, Modifier.width(cw), badge = "LIVE")
                        }
                    }
                }
            }
            if (!isNews) items(sorted, key = { it.id }) { ch ->
                Column(Modifier.padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = m, end = m), verticalAlignment = Alignment.CenterVertically) {
                        Img(ch.thumb, Modifier.size(30.dp).clip(CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Txt(ch.title, 21, bold = true, maxLines = 1, modifier = Modifier.weight(1f))
                        Focusable({ onSeeAll(ch) }, shape = RoundedCornerShape(6.dp)) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { Txt("See All", 15, C.accent, true) }
                        }
                    }
                    val ss = chSeries[ch.id].orEmpty().take(14)
                    val vs = if (isDrama) emptyList() else if (isNews) chVideos[ch.id].orEmpty().take(1) else chVideos[ch.id].orEmpty()
                    if (ss.isEmpty() && vs.isEmpty()) {
                        Txt("Loading - it appears here after the next refresh.", 15, C.sub, modifier = Modifier.padding(start = m, top = 6.dp, bottom = 10.dp))
                    } else LazyRow(contentPadding = PaddingValues(horizontal = m, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(ss, key = { "s" + it.key }) { s ->
                            val n = s.newMark(progress, seen)
                            MediaCard(
                                s.thumb, s.title, "Ep ${s.newest.episode}  -  ${ago(s.latestPublished)}", { onSeries(s) }, Modifier.width(cw), infoColor = if (n > 0) C.accent else C.sub,
                                badge = if (n > 0) (if (n == 1) "NEW EP ${s.newest.episode}" else "$n NEW EPS") else null,
                            )
                        }
                        itemsIndexed(vs, key = { _, v -> "v" + v.id }) { i, v ->
                            MediaCard(v.thumb, v.title, if (isNews) "LIVE" else ago(v.published), { onPlayVideos(vs, i) }, Modifier.width(cw), frac = if (isNews) 0f else progress[v.id]?.fraction ?: 0f, badge = if (isNews) "LIVE" else null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Slideshow(slides: List<Slide>, height: androidx.compose.ui.unit.Dp, m: androidx.compose.ui.unit.Dp, entry: androidx.compose.ui.focus.FocusRequester?) {
    var idx by remember { mutableStateOf(0) }
    var tick by remember { mutableStateOf(0) }
    val n = slides.size
    LaunchedEffect(tick, n) {
        while (true) { delay(5000); idx = (idx + 1) % n }
    }
    val s = slides[idx.coerceIn(0, n - 1)]
    Box(Modifier.fillMaxWidth().height(height)) {
        Crossfade(s, label = "slide") { sl -> Img(sl.image, Modifier.fillMaxSize(), sl.fallback) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.bg, 0.35f to Color(0xCC1C1324), 0.7f to Color.Transparent)))
        Box(Modifier.fillMaxWidth().height(80.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, C.bg))))
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = m).fillMaxWidth(0.4f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (s.logo != null) {
                // channel first: the logo and name tell you at a glance whose picture this is
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Img(s.logo, Modifier.size(72.dp).clip(CircleShape).background(Color.White))
                    Column {
                        Txt(s.channel, 30, bold = true, maxLines = 1)
                        Row(
                            Modifier.padding(top = 4.dp).background(C.accent, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        ) { Txt(s.tag, 12, C.onAccent, true) }
                    }
                }
                Txt(s.title, 16, C.sub, maxLines = 1)
            } else {
                Txt(s.tag, 13, C.accent, true)
                Txt(s.title, 32, bold = true, maxLines = 2)
                Txt(s.sub, 15, C.sub, maxLines = 2)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Focusable(
                    s.onPlay,
                    Modifier.weight(1f).height(46.dp).onPreviewKeyEvent { e ->
                        // Left / Right flip through the slides (Right goes to More Info first when there is one)
                        if (e.type != KeyEventType.KeyDown) false
                        else if (e.key == Key.DirectionRight && s.onInfo == null) { idx = (idx + 1) % n; tick++; true }
                        else if (e.key == Key.DirectionLeft && idx > 0) { idx -= 1; tick++; true }
                        else false
                    },
                    RoundedCornerShape(10.dp),
                    entry,
                ) { f ->
                    Box(Modifier.fillMaxSize().background(if (f) Color.White else Color(0xFFF2F2F2)), contentAlignment = Alignment.Center) {
                        Txt("Play Now", 18, Color(0xFF111111), true)
                    }
                }
                if (s.onInfo != null) Focusable(
                    s.onInfo,
                    Modifier.width(120.dp).height(46.dp).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { idx = (idx + 1) % n; tick++; true } else false
                    },
                    RoundedCornerShape(10.dp),
                ) { f ->
                    Box(Modifier.fillMaxSize().background(if (f) Color(0x66FFFFFF) else Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
                        Txt("More Info", 16, bold = true)
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until n) Box(
                Modifier.height(7.dp).width(if (i == idx) 22.dp else 7.dp).clip(CircleShape).background(if (i == idx) Color.White else Color(0x77FFFFFF))
            )
        }
    }
}

/** All of one channel's programmes, as a grid ("See All"). */
@Composable
fun ChannelPage(ch: Channel, series: List<Series>, videos: List<Video>, onSeries: (Series) -> Unit, onPlayVideos: (List<Video>, Int) -> Unit) {
    val progress by Repo.progress.collectAsState()
    val seen by Repo.seen.collectAsState()
    val isDrama = ch.category == "Dramas"
    val ss = remember(series, ch, progress) { series.filter { it.channelId == ch.id && !it.finished(progress) } }
    val vs = remember(videos, ch) { videos.filter { it.channelId == ch.id && !it.isTeaser }.sortedByDescending { it.published } }
    Column(Modifier.fillMaxSize().padding(horizontal = C.margin)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            Img(ch.thumb, Modifier.size(44.dp).clip(CircleShape))
            Spacer(Modifier.width(12.dp))
            Txt(ch.title, 28, bold = true)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns()),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
        ) {
            if (isDrama) gridItems(ss, key = { it.key }) { s ->
                val n = s.newMark(progress, seen)
                MediaCard(s.thumb, s.title, "Ep ${s.newest.episode}  -  ${ago(s.latestPublished)}", { onSeries(s) }, Modifier.fillMaxWidth(),
                    badge = if (n > 0) (if (n == 1) "NEW EP ${s.newest.episode}" else "$n NEW EPS") else null,
                    infoColor = if (n > 0) C.accent else C.sub)
            } else gridItems(vs, key = { it.id }) { v ->
                val i = vs.indexOf(v)
                MediaCard(v.thumb, v.title, ago(v.published), { onPlayVideos(vs, i) }, Modifier.fillMaxWidth(), frac = progress[v.id]?.fraction ?: 0f)
            }
        }
    }
}
