package com.maaz.dramatv.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.Series
import com.maaz.dramatv.data.Video
import com.maaz.dramatv.data.resumeTarget

@Composable
fun HomeScreen(
    series: List<Series>,
    videos: List<Video>,
    onSeries: (Series) -> Unit,
    onVideo: (Video) -> Unit,
    onPlaySeries: (Series, Int) -> Unit,
    onChannels: () -> Unit,
    onPlayQueue: (List<Video>, Int) -> Unit,
) {
    val channels by Repo.channels.collectAsState()
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    val status by Repo.status.collectAsState()
    val busy by Repo.busy.collectAsState()
    val chName = remember(channels) { channels.associate { it.id to it.title } }

    val dramaIds = remember(channels) { channels.filter { it.category == "Dramas" }.map { it.id }.toSet() }
    val others = remember(channels, videos) {
        channels.filter { it.category != "Dramas" }.mapNotNull { ch ->
            val l = videos.filter { it.channelId == ch.id }.sortedByDescending { it.published }.take(24)
            if (l.isEmpty()) null else ch to l
        }
    }

    if (series.isEmpty() && others.isEmpty()) {
        Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Txt("Welcome to MyTV", 34, bold = true)
                Txt(
                    if (channels.isEmpty()) "Add a YouTube channel (dramas, news, shows...) and it will be organised here automatically."
                    else if (busy) status else "No episodes detected yet. $status",
                    18, C.sub,
                )
                TvButton("Add a channel", onChannels, primary = true)
            }
        }
        return
    }

    val featured = series.firstOrNull()
    val cont = remember(progress, videos) {
        val map = videos.associateBy { it.id }
        progress.entries
            .filter { it.value.fraction in 0.02f..0.9f }
            .sortedByDescending { it.value.updated }
            .mapNotNull { map[it.key] }
            .take(15)
    }
    val latest = remember(videos) { videos.filter { it.isEpisode && it.channelId in dramaIds }.sortedByDescending { it.published }.take(20) }
    val myList = remember(series, favs) { series.filter { it.key in favs } }
    val extras = remember(videos) { videos.filter { !it.isEpisode && it.channelId in dramaIds }.sortedByDescending { it.published }.take(20) }
    val heroFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { heroFocus.requestFocus() } catch (e: Exception) { } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 48.dp)) {
        if (featured != null) item {
            Hero(
                s = featured,
                channelName = chName[featured.channelId] ?: "",
                focus = heroFocus,
                onPlay = { onPlaySeries(featured, featured.episodes.size - 1) },
                onDetails = { onSeries(featured) },
            )
        }
        if (cont.isNotEmpty()) item {
            Rail("Continue Watching") {
                items(cont, key = { it.id }) { v ->
                    VideoCard(v, "${v.series}", progress[v.id]?.fraction ?: 0f, { onVideo(v) })
                }
            }
        }
        if (latest.isNotEmpty()) item {
            Rail("Latest Episodes") {
                items(latest, key = { it.id }) { v ->
                    VideoCard(v, chName[v.channelId] ?: "", 0f, { onVideo(v) })
                }
            }
        }
        if (myList.isNotEmpty()) item {
            Rail("My List") {
                items(myList, key = { it.key }) { s -> SeriesCard(s, "Latest: Ep ${s.newest.episode}", { onSeries(s) }) }
            }
        }
        channels.forEach { ch ->
            val list = series.filter { it.channelId == ch.id }.take(24)
            if (list.isNotEmpty()) item(key = "ch-" + ch.id) {
                Rail(ch.title) {
                    items(list, key = { it.key }) { s -> SeriesCard(s, "Latest: Ep ${s.newest.episode}", { onSeries(s) }) }
                }
            }
        }
        others.forEach { (ch, list) ->
            item(key = "oc-" + ch.id) {
                Rail("${ch.title}  -  ${ch.category}") {
                    items(list, key = { it.id }) { v ->
                        VideoCard(v, "", progress[v.id]?.fraction ?: 0f, { onPlayQueue(list, list.indexOf(v)) })
                    }
                }
            }
        }
        if (extras.isNotEmpty()) item {
            Rail("Telefilms, Promos & More") {
                items(extras, key = { it.id }) { v -> VideoCard(v, chName[v.channelId] ?: "", 0f, { onVideo(v) }) }
            }
        }
    }
}

@Composable
private fun Hero(s: Series, channelName: String, focus: FocusRequester, onPlay: () -> Unit, onDetails: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(330.dp)) {
        Img(s.bigThumb, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(C.bg, C.bg.copy(alpha = 0.85f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.bg))))
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = 48.dp).width(560.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Txt("NEW EPISODE", 14, C.accent, true)
            Txt(s.title, 40, bold = true, maxLines = 2)
            Txt("Episode ${s.newest.episode}  -  $channelName  -  ${s.episodes.size} episodes", 16, C.sub)
            Spacer(Modifier.height(12.dp))
            Row {
                TvButton("Play Ep ${s.newest.episode}", onPlay, primary = true, focusRequester = focus)
                Spacer(Modifier.width(12.dp))
                TvButton("Details", onDetails)
            }
        }
    }
}
