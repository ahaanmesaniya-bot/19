package com.r7studio.r7ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { R7Theme { HomeScreen() } }
        startForegroundService(android.content.Intent(this, KeepAlive::class.java))
    }
}
