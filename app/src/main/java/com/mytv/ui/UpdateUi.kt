package com.mytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mytv.Updater
import kotlinx.coroutines.launch

/** Shown under the top bar whenever a newer build is on GitHub. */
@Composable
fun UpdateBanner() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by Updater.available.collectAsState()
    val st by Updater.state.collectAsState()
    LaunchedEffect(Unit) { Updater.check(ctx) }
    val i = info ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 56.dp).background(C.surface, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Txt("New version available" + (if (i.name.isNotEmpty()) " (${i.name})" else "") + ".", 17, C.text, true, maxLines = 1, modifier = Modifier.weight(1f))
        TvButton("Update now", { scope.launch { Updater.install(ctx) } }, tint = C.green)
    }
}

@Composable
fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by Updater.available.collectAsState()
    val st by Updater.state.collectAsState()
    Section("App updates") {
        Txt("MyTV checks GitHub for a newer version each time it opens and offers to install it.", 15, C.sub)
        if (st.isNotBlank()) Txt(st, 15, C.text)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Check for updates", { scope.launch { Updater.check(ctx) } })
            if (info != null) TvButton("Install " + (info!!.name.ifEmpty { "update" }), { scope.launch { Updater.install(ctx) } }, tint = C.green)
        }
    }
}
