package com.maaz.dramatv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.maaz.dramatv.data.Series
import com.maaz.dramatv.data.Video

object C {
    val bg = Color(0xFF0B0B10)
    val surface = Color(0xFF17171F)
    val surface2 = Color(0xFF2A2A3A)
    val accent = Color(0xFFE11D48)
    val text = Color(0xFFF2F2F7)
    val sub = Color(0xFF9A9AB0)
    val green = Color(0xFF22C55E)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            background = C.bg,
            surface = C.surface,
            onSurface = C.text,
            onBackground = C.text,
        ),
        content = content,
    )
}

@Composable
fun Txt(
    text: String,
    size: Int = 16,
    color: Color = C.text,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier,
        color = color,
        fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Anything D-pad focusable: scales up and gets a white ring while focused. */
@Composable
fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    focusRequester: FocusRequester? = null,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "scale")
    val fr = focusRequester ?: remember { FocusRequester() }
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRequester(fr)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(BorderStroke(3.dp, Color.White), shape) else Modifier)
            .clip(shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        content(focused)
    }
}

@Composable
fun TvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    tint: Color? = null,
) {
    Focusable(onClick, modifier, RoundedCornerShape(8.dp), focusRequester) { f ->
        Box(
            Modifier
                .background(tint ?: if (primary) C.accent else if (f) C.surface2 else C.surface)
                .padding(horizontal = 22.dp, vertical = 12.dp)
        ) {
            Txt(label, 17, if (tint != null) Color.Black else C.text, true)
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(onClick, shape = RoundedCornerShape(50)) { f ->
        Box(
            Modifier
                .background(if (selected) C.green else if (f) C.surface2 else C.surface)
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Txt(label, 16, if (selected) Color.Black else C.text, selected, maxLines = 1)
        }
    }
}

@Composable
fun Img(url: String?, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(C.surface),
    )
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).background(Color(0x55FFFFFF), RoundedCornerShape(3.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(C.green))
    }
}

@Composable
fun VideoCard(v: Video, subtitle: String, frac: Float, onClick: () -> Unit, modifier: Modifier = Modifier.width(176.dp)) {
    Column(modifier) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Img(v.thumb, Modifier.fillMaxSize())
            if (v.episode != null && (v.isEpisode || v.isTeaser)) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) { Txt(if (v.isTeaser) "TEASER - EP ${v.episode}" else "EP ${v.episode}", 13, bold = true) }
            }
            if (frac > 0f) ProgressBar(frac, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Txt(if (v.isEpisode || v.isTeaser) v.series else v.title, 16, bold = true, maxLines = 1)
        Txt(subtitle, 13, C.sub, maxLines = 1)
    }
}

@Composable
fun SeriesCard(s: Series, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier.width(176.dp), badge: String? = null) {
    Column(modifier) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Img(s.thumb, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) { Txt("${s.episodes.size} episodes", 11, bold = true) }
            if (badge != null) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(C.green, RoundedCornerShape(5.dp)).padding(horizontal = 9.dp, vertical = 4.dp)
                ) { Txt(badge, 12, Color.Black, true) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Txt(s.title, 14, bold = true, maxLines = 1)
        Txt(subtitle, 12, C.sub, maxLines = 1)
    }
}

@Composable
fun Rail(title: String, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 10.dp)) {
        Txt(title, 19, bold = true, modifier = Modifier.padding(start = 48.dp, bottom = 6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(12.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(title, 20, bold = true)
        content()
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}


/**
 * Text box that only opens the on-screen keyboard after you press OK / Enter on it
 * (a plain text field pops the keyboard up as soon as the D-pad lands on it).
 */
@Composable
fun TvField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    autoEdit: Boolean = false,
) {
    var editing by remember { mutableStateOf(autoEdit) }
    val fr = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    if (!editing) {
        Focusable({ editing = true }, modifier, RoundedCornerShape(8.dp)) { f ->
            Box(
                Modifier.fillMaxWidth()
                    .background(if (f) C.surface2 else C.surface)
                    .border(BorderStroke(1.dp, if (f) C.green else Color(0x33FFFFFF)), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Txt(
                    value.ifBlank { placeholder }, 16, if (value.isBlank()) C.sub else C.text,
                    maxLines = if (singleLine) 1 else 4,
                )
            }
        }
    } else {
        androidx.activity.compose.BackHandler { editing = false; kb?.hide() }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            try { fr.requestFocus() } catch (e: Exception) { }
            kb?.show()
        }
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            placeholder = { Txt(placeholder, 15, C.sub) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = if (singleLine) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Default,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { editing = false; kb?.hide() }),
            modifier = modifier.focusRequester(fr),
        )
    }
}
