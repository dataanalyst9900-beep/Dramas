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
import com.maaz.dramatv.data.CATEGORIES
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.Series
import com.maaz.dramatv.data.Video
import com.maaz.dramatv.data.resumeTarget

// ------------------------------------------------------------------ Dramas (all series)

@Composable
fun DramasScreen(series: List<Series>, onSeries: (Series) -> Unit) {
    val channels by Repo.channels.collectAsState()
    var channelFilter by remember { mutableStateOf<String?>(null) }
    var sortAz by remember { mutableStateOf(false) }
    val chName = remember(channels) { channels.associate { it.id to it.title } }
    val list = remember(series, channelFilter, sortAz) {
        series.filter { channelFilter == null || it.channelId == channelFilter }
            .let { l -> if (sortAz) l.sortedBy { it.title.lowercase() } else l }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("All Dramas", 28, bold = true)
            Spacer(Modifier.width(16.dp))
            Chip("All channels", channelFilter == null) { channelFilter = null }
            channels.forEach { ch -> Chip(ch.title, channelFilter == ch.id) { channelFilter = ch.id } }
            Spacer(Modifier.width(16.dp))
            Chip(if (sortAz) "A - Z" else "Newest first", true) { sortAz = !sortAz }
        }
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(250.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 40.dp, top = 6.dp),
        ) {
            items(list, key = { it.key }) { s ->
                SeriesCard(s, "${chName[s.channelId] ?: ""} - Ep ${s.newest.episode}", { onSeries(s) }, Modifier.fillMaxWidth())
            }
        }
    }
}

// ------------------------------------------------------------------ Series detail

@Composable
fun DetailScreen(s: Series, channelName: String, onPlay: (Series, Int) -> Unit) {
    val progress by Repo.progress.collectAsState()
    val favs by Repo.favorites.collectAsState()
    var newestFirst by remember { mutableStateOf(false) }
    val (resumeEp, hasHistory) = remember(s, progress) { s.resumeTarget(progress) }
    val eps = remember(s, newestFirst) { if (newestFirst) s.episodes.reversed() else s.episodes }
    val inList = s.key in favs
    val watchedCount = s.episodes.count { progress[it.id]?.watched == true }

    Row(Modifier.fillMaxSize().padding(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Img(s.bigThumb, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
            Txt(s.title, 30, bold = true, maxLines = 3)
            Txt("$channelName", 16, C.sub)
            Txt("${s.episodes.size} episodes  -  $watchedCount watched", 15, C.sub)
            Spacer(Modifier.height(6.dp))
            TvButton(
                if (hasHistory) "Resume Ep ${resumeEp.episode}" else "Play Ep ${resumeEp.episode}",
                { onPlay(s, s.episodes.indexOf(resumeEp)) },
                primary = true,
            )
            TvButton("Start from Ep ${s.first.episode}", { onPlay(s, 0) })
            TvButton(if (inList) "In My List  (remove)" else "+ Add to My List", { Repo.toggleFavorite(s.key) })
            TvButton(if (newestFirst) "Order: newest first" else "Order: oldest first", { newestFirst = !newestFirst })
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(210.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 40.dp, top = 6.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(eps, key = { it.id }) { v ->
                val p = progress[v.id]
                Column {
                    Focusable({ onPlay(s, s.episodes.indexOf(v)) }, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        Img(v.thumb, Modifier.fillMaxSize())
                        Box(
                            Modifier.align(Alignment.TopStart).padding(8.dp)
                                .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) { Txt("EP ${v.episode}", 14, bold = true) }
                        if (p?.watched == true) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    .background(C.accent, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) { Txt("WATCHED", 11, bold = true) }
                        } else if (p != null) {
                            ProgressBar(p.fraction, Modifier.align(Alignment.BottomStart))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Txt(v.title, 13, C.sub, maxLines = 2)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Channels

@Composable
fun ChannelsScreen(series: List<Series>, videos: List<Video>, onPhone: () -> Unit) {
    val channels by Repo.channels.collectAsState()
    val status by Repo.status.collectAsState()
    val busy by Repo.busy.collectAsState()
    var input by remember { mutableStateOf("") }
    var addCat by remember { mutableStateOf("Dramas") }
    var confirmId by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt("Channels", 28, bold = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Txt("Paste a channel link or @handle, e.g. @ARYDigital", 16, C.sub) },
                modifier = Modifier.weight(1f),
            )
            TvButton("Add", { if (input.isNotBlank()) { Repo.addChannelAsync(input, addCat); input = "" } }, primary = true)
            TvButton("Add from phone", onPhone)
            TvButton("Refresh all", { Repo.refreshAll() })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Add as:", 15, C.sub)
            CATEGORIES.forEach { c -> Chip(c, addCat == c) { addCat = c } }
        }
        if (status.isNotBlank()) Txt(if (busy) "$status ..." else status, 15, C.sub)
        if (channels.isEmpty()) {
            Txt("No channels yet. Add one above (or use \"Add from phone\" to type on your phone).", 18, C.sub)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(channels, key = { it.id }) { ch ->
                val count = videos.count { it.channelId == ch.id }
                val dramas = series.count { it.channelId == ch.id }
                val pic = ch.thumb ?: videos.firstOrNull { it.channelId == ch.id }?.thumb
                Row(
                    Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(12.dp)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Img(pic, Modifier.size(64.dp).clip(CircleShape))
                    Column(Modifier.weight(1f)) {
                        Txt(ch.title, 20, bold = true, maxLines = 1)
                        Txt("${ch.category}  -  $count videos" + (if (ch.category == "Dramas") "  -  $dramas dramas" else "") +
                            (if (ch.isPlaylist) "  -  playlist" else "") + (if (ch.useVpn) "  -  VPN on" else ""), 14, C.sub)
                    }
                    TvButton(ch.category, {
                        Repo.setCategory(ch.id, CATEGORIES[(CATEGORIES.indexOf(ch.category) + 1) % CATEGORIES.size])
                    })
                    TvButton(if (ch.useVpn) "VPN: ON" else "VPN: OFF", { Repo.setChannelVpn(ch.id, !ch.useVpn) })
                    TvButton("Refresh", { Repo.refreshOne(ch) })
                    TvButton(if (confirmId == ch.id) "Sure? Press again" else "Remove", {
                        if (confirmId == ch.id) { Repo.removeChannel(ch); confirmId = null } else confirmId = ch.id
                    })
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
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(name, 28, bold = true)
            Spacer(Modifier.width(16.dp))
            if (mine.size > 1) {
                Chip("All", filter == null) { filter = null }
                mine.forEach { ch -> Chip(ch.title, filter == ch.id) { filter = ch.id } }
            }
        }
        if (list.isEmpty()) Txt("No videos yet. Press Refresh on the channel (Channels tab).", 18, C.sub)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(250.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            items(list, key = { it.id }) { v ->
                VideoCard(v, chName[v.channelId] ?: "", progress[v.id]?.fraction ?: 0f, { onPlay(list, list.indexOf(v)) }, Modifier.fillMaxWidth())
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
        if (query.length < 2) emptyList() else series.filter { it.title.contains(query, true) }
    }
    val hitVideos = remember(query, videos) {
        if (query.length < 2) emptyList() else videos.filter { it.title.contains(query, true) }.take(60)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt("Search", 28, bold = true)
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            singleLine = true,
            placeholder = { Txt("Drama name, actor or episode...", 16, C.sub) },
            modifier = Modifier.fillMaxWidth(),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(250.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            if (hitSeries.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Txt("Dramas", 20, bold = true) }
                items(hitSeries, key = { "s" + it.key }) { s ->
                    SeriesCard(s, "${s.episodes.size} episodes", { onSeries(s) }, Modifier.fillMaxWidth())
                }
            }
            if (hitVideos.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Txt("Videos", 20, bold = true) }
                items(hitVideos, key = { "v" + it.id }) { v ->
                    VideoCard(v, v.title, 0f, { onVideo(v) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
