package com.maaz.dramatv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.maaz.dramatv.data.CATEGORIES
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.data.Series
import com.maaz.dramatv.data.Video

/**
 * The Channels tab as a simple board: category buttons on top, one row per channel with its round logo on the
 * left and its newest programmes next to it. Arrow keys move between rows and along a row; OK opens.
 */
@Composable
fun ChannelsBoard(
    series: List<Series>,
    videos: List<Video>,
    onManage: () -> Unit,
    onDiscover: () -> Unit,
    onSeries: (Series) -> Unit,
    onPlayVideos: (List<Video>, Int) -> Unit,
) {
    val channels by Repo.channels.collectAsState()
    val progress by Repo.progress.collectAsState()
    val cats = remember(channels) {
        CATEGORIES.filter { c -> c == "Cartoons" || channels.any { it.category == c } }
    }
    var cat by rememberSaveable { mutableStateOf("") }
    val shownCat = if (cat in cats) cat else cats.firstOrNull() ?: "Dramas"
    val rows = remember(channels, shownCat) { channels.filter { it.category == shownCat } }
    val byChannelSeries = remember(series) { series.groupBy { it.channelId } }
    val byChannelVideos = remember(videos) {
        videos.filter { !it.isTeaser }.groupBy { it.channelId }.mapValues { (_, l) -> l.sortedByDescending { it.published }.take(14) }
    }
    val cw = cardWidth() * 0.86f

    Column(Modifier.fillMaxWidth().padding(horizontal = C.margin)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(cats) { c -> Chip(c, c == shownCat) { cat = c } }
            }
            TvButton("Manage channels", onManage)
        }
        if (rows.isEmpty()) {
            Centered {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Txt("No $shownCat channels yet", 26, bold = true)
                    Txt("Open Discover to add some with one press.", 17, C.sub)
                    TvButton("Open Discover", onDiscover, primary = true)
                }
            }
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 30.dp)) {
            items(rows, key = { it.id }) { ch ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(104.dp).padding(end = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Img(ch.thumb, Modifier.size(68.dp).clip(CircleShape))
                        Spacer(Modifier.size(4.dp))
                        Txt(ch.title, 13, bold = true, maxLines = 2)
                    }
                    val ss = if (shownCat == "Dramas") byChannelSeries[ch.id].orEmpty().sortedByDescending { it.latestPublished }.take(14) else emptyList()
                    val vs = if (shownCat == "Dramas" && ss.isNotEmpty()) emptyList() else byChannelVideos[ch.id].orEmpty()
                    if (ss.isEmpty() && vs.isEmpty()) {
                        Txt("Nothing loaded yet - it will appear after the next refresh.", 15, C.sub)
                    } else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)) {
                        items(ss, key = { "s" + it.key }) { s ->
                            MediaCard(s.thumb, s.title, "Ep ${s.newest.episode}", { onSeries(s) }, Modifier.width(cw))
                        }
                        itemsIndexed(vs, key = { _, v -> "v" + v.id }) { i, v ->
                            MediaCard(v.thumb, v.title, "", { onPlayVideos(vs, i) }, Modifier.width(cw), frac = progress[v.id]?.fraction ?: 0f)
                        }
                    }
                }
            }
        }
    }
}
