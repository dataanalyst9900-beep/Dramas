package com.maaz.dramatv

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.net.Remote
import com.maaz.dramatv.net.RemoteHost
import com.maaz.dramatv.ui.App
import com.maaz.dramatv.ui.AppTheme
import com.maaz.dramatv.ui.C

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // keep the last crash so the next launch can show what went wrong
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { java.io.File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(e).take(3500)) } catch (x: Exception) { }
            old?.uncaughtException(t, e)
        }
        Repo.init(this)
        RemoteHost.start(this)
        Remote.keySink = { code -> runOnUiThread { handleRemoteKey(code) } }
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(C.bg)) { App() }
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
