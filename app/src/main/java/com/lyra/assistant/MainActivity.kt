package com.lyra.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.lyra.assistant.ui.LyraBackground
import com.lyra.assistant.ui.LyraDashboardScreen
import com.lyra.assistant.ui.LyraTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LyraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LyraBackground
                ) {
                    LyraDashboardScreen()
                }
            }
        }
    }
}
