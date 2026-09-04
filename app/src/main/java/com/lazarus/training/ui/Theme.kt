package com.lazarus.training.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.os.Build

private val LightColors = lightColorScheme(
    primary = Color(0xFF386A20), onPrimary = Color.White,
    primaryContainer = Color(0xFFD0EDB5), onPrimaryContainer = Color(0xFF102003),
    secondaryContainer = Color(0xFFE0E5D6), onSecondaryContainer = Color(0xFF191D14),
    background = Color(0xFFF7F9F2), surface = Color(0xFFF7F9F2),
    surfaceContainer = Color(0xFFEBEEE5), surfaceContainerLow = Color(0xFFF1F4EB),
    surfaceContainerHigh = Color(0xFFE5E9DF),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFACD68D), onPrimary = Color(0xFF193800),
    primaryContainer = Color(0xFF295113), onPrimaryContainer = Color(0xFFD0EDB5),
    background = Color(0xFF11140E), surface = Color(0xFF11140E),
    surfaceContainer = Color(0xFF1D2119), surfaceContainerLow = Color(0xFF191D15),
)

@Composable
fun LazarusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val view = LocalView.current
    val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(view.context) else dynamicLightColorScheme(view.context)
    } else if (dark) DarkColors else LightColors
    SideEffect {
        (view.context as? Activity)?.window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = colors, content = content)
}
