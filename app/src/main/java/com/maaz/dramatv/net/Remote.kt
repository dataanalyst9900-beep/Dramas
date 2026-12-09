package com.maaz.dramatv.net

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Commands that arrive from the phone companion and must be acted on by the UI. */
sealed interface RemoteCmd {
    data class PlaySeries(val key: String, val index: Int) : RemoteCmd
    data class PlayerCmd(val cmd: String) : RemoteCmd
    data object VpnConnect : RemoteCmd
}

data class NowPlaying(
    val title: String = "",
    val cur: Double = 0.0,
    val dur: Double = 0.0,
    val playing: Boolean = false,
)

object Remote {
    val commands = MutableSharedFlow<RemoteCmd>(extraBufferCapacity = 16)
    val now = MutableStateFlow(NowPlaying())
    val log = MutableStateFlow<List<String>>(emptyList())

    /** Set by MainActivity: injects a D-pad / back key into the TV UI. */
    @Volatile var keySink: ((String) -> Unit)? = null

    /** Screen depth, so the phone's Back button can never close the app from Home. */
    @Volatile var depth: Int = 1

    fun note(m: String) {
        log.value = (listOf(m) + log.value).take(20)
    }
}
