package com.kozo.parlo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kozo.parlo.ui.ParloApp
import com.kozo.parlo.ui.theme.ParloTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ParloApplication).container
        setContent {
            ParloTheme {
                ParloApp(container = container)
            }
        }
    }
}
