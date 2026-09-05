package com.lazarus.training.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// A fixed training palette instead of wallpaper-derived pastels. Components remain Material 3.
val TrainingInk = Color(0xFF171D17)
val TrainingLime = Color(0xFFC5F36B)
private val LightColors = lightColorScheme(
    primary = Color(0xFF426518), onPrimary = Color.White,
    primaryContainer = Color(0xFFD9EEB8), onPrimaryContainer = Color(0xFF172600),
    secondary = Color(0xFF53634A), secondaryContainer = Color(0xFFE1E7D8), onSecondaryContainer = Color(0xFF202A19),
    background = Color(0xFFF7F6F0), surface = Color(0xFFF7F6F0), onBackground = TrainingInk, onSurface = TrainingInk,
    onSurfaceVariant = Color(0xFF555B50), outlineVariant = Color(0xFFD5D8CB),
    surfaceContainer = Color(0xFFEBEDE3), surfaceContainerLow = Color(0xFFF0F1E9), surfaceContainerHigh = Color(0xFFE4E7DB),
)
private val DarkColors = darkColorScheme(
    primary = TrainingLime, onPrimary = Color(0xFF223300),
    primaryContainer = Color(0xFF34471B), onPrimaryContainer = Color(0xFFD9EEB8),
    secondary = Color(0xFFBCCBAA), secondaryContainer = Color(0xFF303B29), onSecondaryContainer = Color(0xFFDFE9D2),
    background = Color(0xFF101410), surface = Color(0xFF101410), onBackground = Color(0xFFE8EDDF), onSurface = Color(0xFFE8EDDF),
    onSurfaceVariant = Color(0xFFADB6A6), outlineVariant = Color(0xFF354031),
    surfaceContainer = Color(0xFF20271E), surfaceContainerLow = Color(0xFF191F18), surfaceContainerHigh = Color(0xFF293126),
)
private val TrainingType = Typography(
    displaySmall = TextStyle(fontWeight = FontWeight.Black, fontSize = 38.sp, lineHeight = 42.sp, letterSpacing = (-1.2).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.8).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.4).sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 1.sp),
)
@Composable
fun LazarusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = TrainingType, content = content)
}
