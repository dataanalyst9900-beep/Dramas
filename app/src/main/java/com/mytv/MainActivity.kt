package com.mytv

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.mytv.data.Repo
import com.mytv.net.Remote
import com.mytv.net.RemoteHost
import com.mytv.ui.App
import com.mytv.ui.AppTheme
import com.mytv.ui.C

class MainActivity : ComponentActivity() {
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.mytv.net.YtAuth.init(applicationContext)
        com.mytv.net.PoToken.init(applicationContext)
        com.mytv.net.PoToken.warm()
        // keep the last crash so the next launch can show what went wrong
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { java.io.File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(e).take(3500)) } catch (x: Exception) { }
            old?.uncaughtException(t, e)
        }
        Repo.init(this)
        // AdGuard DNS is switched on automatically once the one-time adb permission has been granted
        try {
            val pr = getSharedPreferences("dramatv", MODE_PRIVATE)
            if (pr.getBoolean("adguardAuto", true) && com.mytv.net.AdGuard.canWrite(this) && !com.mytv.net.AdGuard.isOn(this)) com.mytv.net.AdGuard.set(this, true)
        } catch (e: Exception) { }
        RemoteHost.start(this)
        Remote.keySink = { code -> runOnUiThread { handleRemoteKey(code) } }
        setContent {
            AppTheme {
                // Compose's default scrolls a focused item to ~30% of the screen even when it is already fully visible,
                // which dragged the hero up every time Play Now got focus. Scroll only when the item is not fully on screen.
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides com.mytv.ui.TvBringIntoView) {
                    Box(Modifier.fillMaxSize().background(C.bg)) { App() }
                }
            }
        }
    }

    private fun handleRemoteKey(code: String) {
        if (code == "back") {
            if (Remote.depth > 1) onBackPressedDispatcher.onBackPressed()
            return
        }
        val k = when (code) {
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
            else -> return
        }
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
    }

    override fun onDestroy() {
        Remote.keySink = null
        RemoteHost.stop()
        super.onDestroy()
    }
}
