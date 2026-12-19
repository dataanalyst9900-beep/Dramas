package com.mytv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

class RailItem(val kind: String, val label: String, val screen: Screen)

/** Left-hand menu like Prime Video's: one icon per section, labelled so nobody has to guess. */
@Composable
fun SideRail(
    selected: Screen, items: List<RailItem>, overlay: Boolean, railFocus: androidx.compose.ui.focus.FocusRequester, onRight: () -> Boolean, onSelect: (Screen) -> Unit,
    reorder: String? = null, onLongPress: (String) -> Unit = {}, onMove: (String, Int) -> Unit = { _, _ -> }, onDone: () -> Unit = {},
) {
    val bg = if (overlay) Brush.horizontalGradient(listOf(Color(0xF0150E1C), Color(0xB0150E1C)))
    else Brush.horizontalGradient(listOf(Color(0xFF150E1C), Color(0xFF150E1C)))
    Column(
        Modifier.width(68.dp).fillMaxHeight().background(bg).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row2()
        items.forEach { it0 -> androidx.compose.runtime.key(it0.label) {
            val on = selected == it0.screen
            val moving = reorder == it0.label
            Focusable(
                { onSelect(it0.screen) },
                Modifier.width(60.dp).onPreviewKeyEvent { e ->
                    val k = e.key
                    val ok = k == Key.DirectionCenter || k == Key.Enter
                    val rep = e.nativeKeyEvent.repeatCount
                    if (reorder != null) {
                        // arranging the menu: up/down moves this item, OK or Back finishes
                        if (moving && e.type == KeyEventType.KeyDown && rep == 0) when {
                            k == Key.DirectionUp -> onMove(it0.label, -1)
                            k == Key.DirectionDown -> onMove(it0.label, 1)
                            ok || k == Key.Back || k == Key.Escape -> onDone()
                        }
                        if (!moving && e.type == KeyEventType.KeyDown && rep == 0 && (ok || k == Key.Back || k == Key.Escape)) onDone()
                        true
                    } else if (ok && e.type == KeyEventType.KeyDown && rep >= 1) { onLongPress(it0.label); true }
                    else if (e.type == KeyEventType.KeyDown && k == Key.DirectionRight) onRight() else false
                },
                RoundedCornerShape(12.dp),
                if (on) railFocus else null,
            ) { f ->
                // selected tab = solid red tile, so you always know where you are; focus adds the white ring
                val tint = if (on) Color.White else if (f) Color.White else Color(0xFF8E84A0)
                Column(
                    Modifier.fillMaxWidth().background(if (moving) Color(0xFF3B6EF0) else if (on) C.accent else if (f) Color(0x33FFFFFF) else Color.Transparent).padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (moving) Txt("\u25B2", 9, Color.White, true)
                    Canvas(Modifier.size(24.dp)) { drawRailIcon(it0.kind, tint) }
                    Txt(it0.label, 10, tint, on || moving, maxLines = 1)
                    if (moving) Txt("\u25BC", 9, Color.White, true)
                }
            }
        } }
    }
}

@Composable
private fun Row2() {
    androidx.compose.foundation.layout.Row(Modifier.padding(bottom = 6.dp)) {
        Txt("MY", 17, C.accent, true)
        Txt(" TV", 17, C.text, true)
    }
}

private fun DrawScope.drawRailIcon(kind: String, c: Color) {
    val w = size.width
    val st = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
    fun o(x: Float, y: Float) = Offset(w * x, w * y)
    when (kind) {
        "search" -> {
            drawCircle(c, w * 0.30f, o(0.42f, 0.42f), style = st)
            drawLine(c, o(0.64f, 0.64f), o(0.92f, 0.92f), w * 0.11f, StrokeCap.Round)
        }
        "home" -> {
            val p = Path().apply { moveTo(w * 0.5f, w * 0.1f); lineTo(w * 0.92f, w * 0.48f); lineTo(w * 0.8f, w * 0.48f); lineTo(w * 0.8f, w * 0.88f); lineTo(w * 0.2f, w * 0.88f); lineTo(w * 0.2f, w * 0.48f); lineTo(w * 0.08f, w * 0.48f); close() }
            drawPath(p, c)
        }
        "cartoon" -> {
            drawCircle(c, w * 0.42f, o(0.5f, 0.5f), style = st)
            drawCircle(c, w * 0.05f, o(0.36f, 0.4f)); drawCircle(c, w * 0.05f, o(0.64f, 0.4f))
            drawArc(c, 20f, 140f, false, o(0.28f, 0.28f), Size(w * 0.44f, w * 0.44f), style = st)
        }
        "vlog" -> {
            drawRoundRect(c, o(0.08f, 0.26f), Size(w * 0.62f, w * 0.48f), CornerRadius(w * 0.08f), style = st)
            val p = Path().apply { moveTo(w * 0.74f, w * 0.44f); lineTo(w * 0.94f, w * 0.3f); lineTo(w * 0.94f, w * 0.7f); lineTo(w * 0.74f, w * 0.56f); close() }
            drawPath(p, c)
        }
        "info" -> {
            drawCircle(c, w * 0.28f, o(0.5f, 0.36f), style = st)
            drawLine(c, o(0.38f, 0.74f), o(0.62f, 0.74f), w * 0.09f, StrokeCap.Round)
            drawLine(c, o(0.42f, 0.9f), o(0.58f, 0.9f), w * 0.09f, StrokeCap.Round)
        }
        "movie" -> {
            drawRoundRect(c, o(0.1f, 0.34f), Size(w * 0.8f, w * 0.54f), CornerRadius(w * 0.06f), style = st)
            drawLine(c, o(0.1f, 0.34f), o(0.28f, 0.12f), w * 0.09f, StrokeCap.Round)
            drawLine(c, o(0.42f, 0.34f), o(0.6f, 0.12f), w * 0.09f, StrokeCap.Round)
            drawLine(c, o(0.74f, 0.34f), o(0.9f, 0.12f), w * 0.09f, StrokeCap.Round)
        }
        "news" -> {
            drawCircle(c, w * 0.42f, o(0.5f, 0.5f), style = st)
            drawOval(c, o(0.3f, 0.08f), Size(w * 0.4f, w * 0.84f), style = st)
            drawLine(c, o(0.08f, 0.5f), o(0.92f, 0.5f), w * 0.07f)
        }
        "tv" -> {
            drawRoundRect(c, o(0.06f, 0.2f), Size(w * 0.88f, w * 0.6f), CornerRadius(w * 0.08f), style = st)
            val p = Path().apply { moveTo(w * 0.42f, w * 0.36f); lineTo(w * 0.66f, w * 0.5f); lineTo(w * 0.42f, w * 0.64f); close() }
            drawPath(p, c)
        }
        "list" -> {
            val p = Path().apply { moveTo(w * 0.24f, w * 0.1f); lineTo(w * 0.76f, w * 0.1f); lineTo(w * 0.76f, w * 0.9f); lineTo(w * 0.5f, w * 0.68f); lineTo(w * 0.24f, w * 0.9f); close() }
            drawPath(p, c, style = st)
        }
        "add" -> {
            drawLine(c, o(0.5f, 0.14f), o(0.5f, 0.86f), w * 0.11f, StrokeCap.Round)
            drawLine(c, o(0.14f, 0.5f), o(0.86f, 0.5f), w * 0.11f, StrokeCap.Round)
        }
        else -> { // settings
            drawCircle(c, w * 0.2f, o(0.5f, 0.5f), style = st)
            for (k in 0 until 8) {
                val a = Math.toRadians(k * 45.0)
                val dx = kotlin.math.cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
                drawLine(c, o(0.5f + dx * 0.3f, 0.5f + dy * 0.3f), o(0.5f + dx * 0.44f, 0.5f + dy * 0.44f), w * 0.13f, StrokeCap.Round)
            }
        }
    }
}
