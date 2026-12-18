package com.mytv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec

@OptIn(ExperimentalFoundationApi::class)
val TvBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // already fully visible: do not move the page at all
        if (offset >= 0f && offset + size <= containerSize) return 0f
        // otherwise bring it in with its top edge about a third of the way down, like a TV launcher
        val target = minOf(0.3f * containerSize, containerSize - size).coerceAtLeast(0f)
        return offset - target
    }
}
