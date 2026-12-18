package com.mytv.ui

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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.size
import com.mytv.data.Repo
import com.mytv.data.Series
import com.mytv.data.Video

object C {
    val bg = Color(0xFF1C1324)
    val surface = Color(0xFF2A1F38)
    val surface2 = Color(0xFF3A2B4D)
    val accent = Color(0xFFF9010A)      // ARY-style red: See All, progress, main actions
    val text = Color(0xFFFFFFFF)
    val sub = Color(0xFFB4A9C2)
    val green = accent                  // older name for the same accent
    val onAccent = Color(0xFFFFFFFF)
    val margin = 40.dp
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = C.onAccent,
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

/** Anything D-pad focusable: scales up slightly and gets a turquoise ring while focused. */
@Composable
fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    focusRequester: FocusRequester? = null,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, androidx.compose.animation.core.tween(120), label = "scale")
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
                .background(tint ?: if (primary) C.accent else C.surface2)
                .padding(horizontal = 22.dp, vertical = 12.dp)
        ) {
            Txt(label, 17, if (tint != null || primary) C.onAccent else C.text, true, maxLines = 1)
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(onClick, shape = RoundedCornerShape(8.dp)) { f ->
        Box(
            Modifier
                .background(if (selected) C.accent else C.surface2)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Txt(label, 16, if (selected) C.onAccent else C.text, selected, maxLines = 1)
        }
    }
}

@Composable
fun Img(url: String?, modifier: Modifier = Modifier, fallback: String? = null) {
    var shown by androidx.compose.runtime.remember(url) { androidx.compose.runtime.mutableStateOf(url) }
    AsyncImage(
        model = shown,
        onError = { if (fallback != null && shown != fallback) shown = fallback },
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(C.surface),
    )
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(5.dp).background(Color(0x66FFFFFF))) {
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
        Txt(subtitle, 14, C.sub, maxLines = 1)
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
            ) { Txt("${s.episodes.size} episodes", 13, bold = true) }
            if (badge != null) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(C.accent, RoundedCornerShape(4.dp)).padding(horizontal = 9.dp, vertical = 4.dp)
                ) { Txt(badge, 13, C.onAccent, true) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Txt(s.title, 16, bold = true, maxLines = 1)
        Txt(subtitle, 14, C.sub, maxLines = 1)
    }
}

@Composable
fun Rail(title: String, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 10.dp)) {
        SectionHeader(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = C.margin, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** Card width so that about five cards and a peek of the sixth fit on any screen (720p, 1080p, 4K). */
@Composable
fun cardWidth(): androidx.compose.ui.unit.Dp {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / Repo.uiScale.value
    return ((w - 86 - 2 * C.margin.value) / 5.2f).dp
}

/** Number of grid columns: 5 on a typical 1080p TV, 4 on small screens, 6 on large ones. */
@Composable
fun gridColumns(): Int {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / Repo.uiScale.value - 86
    return (w / 200).toInt().coerceIn(4, 7)
}

/** The one card used in every row and grid: 16:9 artwork, optional badge / progress, title and a line of info. */
@Composable
fun MediaCard(
    img: String?,
    title: String,
    info: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    corner: String? = null,
    frac: Float = 0f,
    infoColor: Color = C.sub,
) {
    Column(modifier) {
        Focusable(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(12.dp)) {
            Img(img, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(70.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
            if (corner != null) Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 7.dp, vertical = 2.dp)
            ) { Txt(corner, 13, bold = true) }
            if (badge != null) Box(
                Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(C.accent, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
            ) { Txt(badge, 13, C.onAccent, true) }
            if (frac > 0f) ProgressBar(frac, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Txt(title, 16, bold = true, maxLines = 1)
        Txt(info, 14, infoColor, maxLines = 1)
    }
}

/** ARY-style section header: bold white title on the left, red "See All" on the right. */
@Composable
fun SectionHeader(title: String, onSeeAll: (() -> Unit)? = null, start: androidx.compose.ui.unit.Dp = C.margin) {
    Row(Modifier.fillMaxWidth().padding(start = start, end = C.margin, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, 22, bold = true, modifier = Modifier.weight(1f))
        if (onSeeAll != null) Focusable(onSeeAll, shape = RoundedCornerShape(6.dp)) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { Txt("See All", 15, C.accent, true) }
        }
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(10.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(title, 22, bold = true)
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


/** Netflix-style loader: a red ring with a fading tail that spins; the stage text sits underneath. */
@Composable
fun NetflixSpinner(size: androidx.compose.ui.unit.Dp = 64.dp, color: Color = C.accent, modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val deg by t.animateFloat(
        0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(950, easing = androidx.compose.animation.core.LinearEasing)),
        label = "deg",
    )
    androidx.compose.foundation.Canvas(modifier.size(size)) {
        val w = this.size.minDimension * 0.1f
        val brush = Brush.sweepGradient(listOf(Color.Transparent, color.copy(alpha = 0.15f), color), center)
        rotate(deg, center) {
            drawArc(
                brush, 0f, 340f, false,
                topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = w, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
    }
}

/** Kept under the old name: every loading screen in the app now shows the Netflix-style ring plus a one-line status. */
@Composable
fun ProgressLoader(
    fraction: Float, label: String, modifier: Modifier = Modifier.width(360.dp),
    color: Color = C.accent,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        NetflixSpinner(color = color)
        Txt(label, 15, C.sub, maxLines = 1)
    }
}
