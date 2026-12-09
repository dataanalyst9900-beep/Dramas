package com.maaz.dramatv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maaz.dramatv.data.DIRECTORY
import com.maaz.dramatv.data.Rec
import com.maaz.dramatv.data.Repo

private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

/** A hand-picked top 10 of well-known official channels per category, added with one press. */
@Composable
fun DiscoverScreen() {
    val channels by Repo.channels.collectAsState()
    val status by Repo.status.collectAsState()
    val busy by Repo.busy.collectAsState()
    val info by Repo.refreshInfo.collectAsState()
    var cat by remember { mutableStateOf(DIRECTORY.keys.first()) }
    val recs = DIRECTORY[cat].orEmpty()

    fun mine(r: Rec) = channels.firstOrNull { c ->
        val a = norm(c.title); val b = norm(r.name)
        a == b || (a.startsWith(b) && a.length <= b.length + 6) || (b.startsWith(a) && b.length <= a.length + 6)
    }
    val missing = recs.filter { mine(it) == null }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("Discover", 28, bold = true)
        Txt(
            "Top 10 well-known official channels per category. Each one is checked when you add it: the name must match and YouTube must " +
                "show the verified badge, so look-alike re-upload channels are refused. Added channels show up in their own tab.",
            14, C.sub,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DIRECTORY.keys.forEach { c -> Chip(c, cat == c) { cat = c } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (missing.isNotEmpty()) TvButton("Add all ${missing.size} to $cat", { Repo.addRecommended(missing, cat) }, primary = true)
            else Txt("All ${recs.size} are already in your library", 16, C.green, true)
            if (busy) CircularProgressIndicator(color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 2.5.dp, modifier = Modifier.size(18.dp))
            if (status.isNotBlank()) Txt(status, 14, if (busy) C.green else C.sub, maxLines = 3, modifier = Modifier.weight(1f))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(recs, key = { cat + it.name }) { r ->
                val have = mine(r)
                val ri = have?.let { info[it.id] }
                Focusable({ if (have == null) Repo.addRecommended(listOf(r), cat) }, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp)) { f ->
                    Row(
                        Modifier.fillMaxWidth().background(if (f) C.surface2 else C.surface).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(r.name, 19, bold = true, maxLines = 1)
                            Txt(
                                ri?.text ?: r.about, 13,
                                if (ri == null) C.sub else if (ri.state == "error") Color(0xFFFF6B6B) else C.green, maxLines = 1,
                            )
                        }
                        when {
                            ri != null && (ri.state == "running" || ri.state == "queued") ->
                                CircularProgressIndicator(color = C.green, trackColor = Color(0x33FFFFFF), strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                            have != null -> Txt("ADDED", 14, C.green, true)
                            else -> Txt("+ Add", 16, C.text, true)
                        }
                    }
                }
            }
        }
    }
}
