package com.maaz.dramatv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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

private class ResumeItem(val series: Series, val ep: Video, val prog: Progress?, val index: Int, val at: Long)

private val CARD_W = 144.dp

/** Compact rail so Latest updates, Continue Watching and My List all fit on one TV screen without scrolling. */
@Composable
private fun MiniRail(title: String, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        Txt(title, 16, bold = true, modifier = Modifier.padding(start = 48.dp, bottom = 2.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun MiniCard(s: Series, badge: String?, onClick: () -> Unit) {
    Column(Modifier.width(CARD_W)) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(8.dp)) {
            Img(s.thumb, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) { Txt("Ep ${s.newest.episode}", 11, bold = true) }
            if (badge != null) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(C.green, RoundedCornerShape(4.dp)).padding(horizontal = 7.dp, vertical = 2.dp)
                ) { Txt(badge, 10, Color.Black, true) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Txt(s.title, 13, bold = true, maxLines = 1)
    }
}

@Composable
fun HomeScreen(
    series: List<Series>,
    onSeries: (Series) -> Unit,
    onPlayFrom: (Series, Int) -> Unit,
    onChannels: () -> Unit,
) {
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    val seen by Repo.seen.collectAsState()
    val channels by Repo.channels.collectAsState()

    if (series.isEmpty()) {
        Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Txt("Welcome to MyTV", 34, bold = true)
                Txt(
                    if (channels.isEmpty()) "Add a YouTube channel (dramas, news, shows...) from Discover or Channels and it will be organised here."
                    else "No full episodes found yet. Open Channels and press Refresh.",
                    18, C.sub,
                )
                TvButton("Open Channels", onChannels, primary = true)
            }
        }
        return
    }

    // Netflix-style "continue watching": the drama's next thing to watch, with how far you got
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        // newest uploads of the dramas you follow first (with nothing followed yet: the newest uploads overall)
        val latest = remember(followed, series, progress, seen) {
            if (followed.isNotEmpty()) followed.sortedWith(compareByDescending<Series> { newCount(it) > 0 }.thenByDescending { it.latestPublished })
            else series
        }
        MiniRail(if (followed.isNotEmpty()) "Latest updates" else "Latest uploads") {
            items(latest.take(20), key = { "l" + it.key }) { s -> MiniCard(s, badge(s)) { onSeries(s) } }
        }
        if (resume.isNotEmpty()) MiniRail("Continue Watching") {
            items(resume, key = { "r" + it.series.key }) { r -> ResumeCard(r) { onPlayFrom(r.series, r.index) } }
        }
        if (myList.isNotEmpty()) MiniRail("My List") {
            items(myList, key = { "m" + it.key }) { s -> MiniCard(s, badge(s)) { onSeries(s) } }
        }
    }
}

/** Episode thumbnail with a green bar showing how much you watched, plus "x min left" or "Up next". */
@Composable
private fun ResumeCard(r: ResumeItem, onClick: () -> Unit) {
    val p = r.prog
    Column(Modifier.width(CARD_W)) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(8.dp)) {
            Img(r.ep.thumb, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)
            ) { Txt("Ep ${r.ep.episode}", 11, bold = true) }
            Box(
                Modifier.align(Alignment.Center).background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp)
            ) { Txt("RESUME", 10, Color.White, true) }
            if (p != null) ProgressBar(p.fraction, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(4.dp))
        Txt(r.series.title, 13, bold = true, maxLines = 1)
        Txt(
            if (p != null) "${((p.dur - p.pos) / 60).coerceAtLeast(1)} min left" else "Up next",
            11, C.green, true, maxLines = 1,
        )
    }
}
