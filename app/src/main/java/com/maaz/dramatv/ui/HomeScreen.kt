package com.maaz.dramatv.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maaz.dramatv.data.Progress
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.Series
import com.maaz.dramatv.data.Video
import com.maaz.dramatv.data.resumeTarget
import com.maaz.dramatv.data.dramaSeries

private class ResumeItem(val series: Series, val ep: Video, val prog: Progress?, val index: Int, val at: Long)

@Composable
private fun HomeRail(title: String, onSeeAll: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        SectionHeader(title, onSeeAll)
        LazyRow(
            contentPadding = PaddingValues(horizontal = C.margin, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** Big featured banner: artwork fading into the background, title, what it is, and Play / More info. */
@Composable
private fun Hero(
    img: String?, tag: String, title: String, meta: String,
    playLabel: String, onPlay: () -> Unit, onInfo: () -> Unit,
) {
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { try { fr.requestFocus() } catch (e: Exception) { } }
    val h = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.40f).dp
    Box(Modifier.fillMaxWidth().height(h)) {
        Img(img, Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.62f).fillMaxHeight())
        // fade the artwork into the page on the left and at the bottom so the text is readable
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.38f to C.bg, 0.7f to Color(0x881C1324), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to C.bg)))
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = C.margin).fillMaxWidth(0.5f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.background(C.accent, RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Txt(tag, 13, C.onAccent, true)
            }
            Txt(title, 32, bold = true, maxLines = 2)
            Txt(meta, 17, C.sub, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(playLabel, onPlay, primary = true, focusRequester = fr)
                TvButton("More Info", onInfo, tint = Color.White.copy(alpha = 0.16f))
            }
        }
    }
}

@Composable
fun HomeScreen(
    series: List<Series>,
    onSeries: (Series) -> Unit,
    onPlayFrom: (Series, Int) -> Unit,
    onChannels: () -> Unit,
    onPlayVideos: (List<Video>, Int) -> Unit,
    onSeeAll: (Screen) -> Unit = {},
) {
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    val seen by Repo.seen.collectAsState()
    val channels by Repo.channels.collectAsState()
    val videos by Repo.videos.collectAsState()
    val cw = cardWidth()
    val chName = remember(channels) { channels.associate { it.id to it.title } }

    // other categories (vloggers, music, news...) as plain video rows
    val catRows = remember(channels, videos) {
        channels.map { it.category }.filter { it != "Dramas" }.distinct().mapNotNull { cat ->
            val ids = channels.filter { it.category == cat }.map { it.id }.toSet()
            val l = videos.asSequence().filter { it.channelId in ids }.sortedByDescending { it.published }.take(15).toList()
            if (l.isEmpty()) null else cat to l
        }
    }

    if (series.isEmpty() && catRows.isEmpty()) {
        Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Txt("Welcome to MyTV", 36, bold = true)
                Txt(
                    if (channels.isEmpty()) "Add a YouTube channel (dramas, news, shows...) from Discover or Channels and it will be organised here."
                    else "No full episodes found yet. Open Channels and press Refresh.",
                    19, C.sub,
                )
                TvButton("Open Channels", onChannels, primary = true)
            }
        }
        return
    }

    // "continue watching": the drama's next thing to watch, with how far you got
    val resume = remember(series, progress) {
        series.mapNotNull { s ->
            val touched = s.episodes.mapNotNull { progress[it.id] }
            if (touched.isEmpty()) return@mapNotNull null
            val (ep, _) = s.resumeTarget(progress)
            val p = progress[ep.id]
            if (p != null && p.watched) return@mapNotNull null          // finished the last episode: nothing to continue
            ResumeItem(s, ep, p, s.episodes.indexOf(ep), touched.maxOf { it.updated })
        }.sortedByDescending { it.at }
    }
    val myList = remember(series, favs) { series.filter { it.key in favs } }
    // only dramas you follow: in My List, or watched properly (10+ minutes of any episode)
    val followed = remember(series, progress, favs) {
        series.filter { s -> s.key in favs || s.episodes.any { (progress[it.id]?.pos ?: 0L) >= 600L } }
    }
    // how many episodes came out after the last one you watched (or after you added the drama to My List)
    fun newCount(s: Series): Int {
        val lastWatched = s.episodes.filter { progress[it.id] != null }.maxOfOrNull { it.episode ?: 0 }
        val base = lastWatched ?: seen[s.key] ?: return 0
        return s.episodes.count { (it.episode ?: 0) > base }
    }
    fun badge(s: Series): String? {
        val n = newCount(s)
        return when {
            n <= 0 -> null
            n == 1 -> "NEW EP ${s.newest.episode}"
            else -> "$n NEW EPS"
        }
    }
    // newest uploads of the dramas you follow first (with nothing followed yet: the newest uploads overall)
    val latest = remember(followed, series, progress, seen) {
        if (followed.isNotEmpty()) followed.sortedWith(compareByDescending<Series> { newCount(it) > 0 }.thenByDescending { it.latestPublished })
        else series
    }
    val more = remember(series, latest) { val l = latest.map { it.key }.toSet(); series.filter { it.key !in l }.take(20) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        // featured: what you were watching, else the newest drama (real artwork and data only)
        val r0 = resume.firstOrNull()
        val s0 = latest.firstOrNull()
        if (r0 != null) {
            val left = r0.prog?.let { ((it.dur - it.pos) / 60).coerceAtLeast(1) }
            Hero(
                r0.ep.bigThumb, "CONTINUE WATCHING", r0.series.title,
                "Episode ${r0.ep.episode}" + (left?.let { "  -  $it min left" } ?: "") + (chName[r0.series.channelId]?.let { "  -  $it" } ?: ""),
                if (r0.prog != null) "Resume" else "Play",
                { onPlayFrom(r0.series, r0.index) }, { onSeries(r0.series) },
            )
        } else if (s0 != null) {
            Hero(
                s0.bigThumb, if (badge(s0) != null) "NEW EPISODE" else "LATEST", s0.title,
                "Episode ${s0.newest.episode}" + (chName[s0.channelId]?.let { "  -  $it" } ?: "") + "  -  ${s0.episodes.size} episodes",
                "Play latest", { onPlayFrom(s0, s0.episodes.size - 1) }, { onSeries(s0) },
            )
        } else {
            Spacer(Modifier.height(8.dp))
        }
        if (resume.isNotEmpty()) HomeRail("Continue Watching") {
            items(resume, key = { "r" + it.series.key }) { r ->
                val p = r.prog
                MediaCard(
                    r.ep.thumb, r.series.title,
                    if (p != null) "Ep ${r.ep.episode}  -  ${((p.dur - p.pos) / 60).coerceAtLeast(1)} min left" else "Up next: Ep ${r.ep.episode}",
                    { onPlayFrom(r.series, r.index) }, Modifier.width(cw), frac = p?.fraction ?: 0f, infoColor = C.accent,
                )
            }
        }
        if (series.isNotEmpty()) HomeRail(if (followed.isNotEmpty()) "Latest Episodes" else "Latest Uploads", { onSeeAll(Screen.Dramas) }) {
            items(latest.take(20), key = { "l" + it.key }) { s ->
                MediaCard(
                    s.thumb, s.title, "Ep ${s.newest.episode}" + (chName[s.channelId]?.let { "  -  $it" } ?: ""),
                    { onSeries(s) }, Modifier.width(cw), badge = badge(s),
                )
            }
        }
        if (myList.isNotEmpty()) HomeRail("My List", { onSeeAll(Screen.Library) }) {
            items(myList, key = { "m" + it.key }) { s ->
                MediaCard(s.thumb, s.title, "Ep ${s.newest.episode}", { onSeries(s) }, Modifier.width(cw), badge = badge(s))
            }
        }
        if (more.isNotEmpty()) HomeRail("More Dramas", { onSeeAll(Screen.Dramas) }) {
            items(more, key = { "d" + it.key }) { s ->
                MediaCard(s.thumb, s.title, "${s.episodes.size} episodes", { onSeries(s) }, Modifier.width(cw))
            }
        }
        catRows.forEach { (cat, l) ->
            HomeRail(cat, { onSeeAll(Screen.Category(cat)) }) {
                items(l.size, key = { "c$cat" + l[it].id }) { i ->
                    val v = l[i]
                    MediaCard(
                        v.thumb, v.title, chName[v.channelId] ?: "",
                        { onPlayVideos(l, i) }, Modifier.width(cw),
                        frac = progress[v.id]?.fraction ?: 0f,
                    )
                }
            }
        }
    }
}
