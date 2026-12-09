package com.maaz.dramatv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.maaz.dramatv.data.Repo
import com.maaz.dramatv.ui.App
import com.maaz.dramatv.ui.AppTheme
import com.maaz.dramatv.ui.C

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(C.bg)) { App() }
            }
        }
    }
}
