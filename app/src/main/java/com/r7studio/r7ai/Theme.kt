package com.r7studio.r7ai

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Teal = Color(0xFF0F6B63)
val Sun = Color(0xFFF4B531)
val Ink = Color(0xFF10302D)

private val Light = lightColorScheme(
    primary = Teal, background = Color(0xFFF3F8F7), onBackground = Ink,
    surface = Color.White, onSurface = Ink, onSurfaceVariant = Color(0xFF5D7875)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF3FB5A8), background = Color(0xFF0A1A19), onBackground = Color(0xFFE8F4F1),
    surface = Color(0xFF142C2A), onSurface = Color(0xFFE8F4F1), onSurfaceVariant = Color(0xFF93B3AE)
)

@Composable
fun R7Theme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, content = content)
