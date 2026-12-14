package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.SignTranslatorScreen
import com.example.ui.theme.SignVoiceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        scrubIncomingIntent(intent)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            SignVoiceTheme {
                SignTranslatorScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        scrubIncomingIntent(intent)
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun scrubIncomingIntent(incoming: Intent?) {
        // MainActivity expects zero external Intent extras or URIs; drop arbitrary payloads defensively.
        runCatching {
            incoming?.replaceExtras(Bundle())
            incoming?.data = null
        }
    }
}
