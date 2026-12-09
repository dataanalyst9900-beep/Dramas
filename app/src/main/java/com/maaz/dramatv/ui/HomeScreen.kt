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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
                    if (channels.isEmpty()) "Add a YouTube channel (dramas, news, shows...) and it will be organised here automatically."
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
    // dramas you watched properly (10+ minutes of any episode) even though you never added them to My List
    val suggestions = remember(series, progress, favs) {
        series.filter { s -> s.key !in favs && s.episodes.any { (progress[it.id]?.pos ?: 0L) >= 600L } }
            .sortedByDescending { s -> s.episodes.maxOf { progress[it.id]?.updated ?: 0L } }
    }
    fun newBadge(s: Series): String? {
        val newest = s.newest.episode ?: return null
        return if (s.key in favs && newest > (seen[s.key] ?: newest)) "NEW  EP $newest" else null
    }
    fun newSinceWatched(s: Series): String? {
        val newest = s.newest.episode ?: return null
        val last = s.episodes.filter { progress[it.id] != null }.maxOfOrNull { it.episode ?: 0 } ?: return null
        return if (newest > last) "NEW  EP $newest" else null
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        if (resume.isNotEmpty()) item {
            Rail("Continue Watching") {
                items(resume, key = { "r" + it.series.key }) { r ->
                    ResumeCard(r) { onPlayFrom(r.series, r.index) }
                }
            }
        }
        if (myList.isNotEmpty()) item {
            Rail("My List") {
                items(myList, key = { "m" + it.key }) { s ->
                    SeriesCard(s, "Latest: Ep ${s.newest.episode}", { onSeries(s) }, badge = newBadge(s))
                }
            }
        }
        if (suggestions.isNotEmpty()) item {
            Rail("Because you watched") {
                items(suggestions, key = { "s" + it.key }) { s ->
                    SeriesCard(s, "Latest: Ep ${s.newest.episode}", { onSeries(s) }, badge = newSinceWatched(s))
                }
            }
        }
        item {
            Rail("Latest updates") {
                items(series.take(24), key = { "l" + it.key }) { s ->
                    SeriesCard(s, "Latest: Ep ${s.newest.episode}", { onSeries(s) }, badge = newBadge(s))
                }
            }
        }
    }
}

/** Episode thumbnail with a green bar showing how much you watched, plus "x min left" or "Up next". */
@Composable
private fun ResumeCard(r: ResumeItem, onClick: () -> Unit) {
    val p = r.prog
    Column(Modifier.width(300.dp)) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Img(r.ep.thumb, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 14.dp)
            ) { Txt("Episode ${r.ep.episode}", 15, bold = true) }
            // play glyph so it reads as "resume"
            Box(
                Modifier.align(Alignment.Center).background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Txt("RESUME", 13, Color.White, true) }
            if (p != null) ProgressBar(p.fraction, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Txt(r.series.title, 16, bold = true, maxLines = 1)
        Txt(
            if (p != null) "${((p.dur - p.pos) / 60).coerceAtLeast(1)} min left" else "Up next",
            13, C.green, true, maxLines = 1,
        )
    }
}
