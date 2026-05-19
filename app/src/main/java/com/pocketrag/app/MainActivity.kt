package com.pocketrag.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pocketrag.app.ui.main.MainScreen
import com.pocketrag.app.ui.theme.PocketRagTheme
import com.pocketrag.app.ui.theme.ThemePreference

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemePreference.init(this)
        enableEdgeToEdge()
        setContent {
            PocketRagTheme(mode = ThemePreference.mode) {
                MainScreen()
            }
        }
    }
}
