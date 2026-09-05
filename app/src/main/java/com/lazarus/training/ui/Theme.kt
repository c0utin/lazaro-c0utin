package com.lazarus.training.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Native Material 3 mapping of the supplied sage / gold / rust tokens.
private val LightColors = lightColorScheme(
    primary = Color(0xFF2C6149), onPrimary = Color(0xFFF2F4F3),
    primaryContainer = Color(0xFFCFE2D8), onPrimaryContainer = Color(0xFF12241E),
    secondary = Color(0xFF46504A), onSecondary = Color(0xFFF2F4F3),
    secondaryContainer = Color(0xFFDDE2E0), onSecondaryContainer = Color(0xFF0B0E0D),
    tertiary = Color(0xFF8C7C52), onTertiary = Color(0xFF0B0E0D),
    tertiaryContainer = Color(0xFFE4DCC6), onTertiaryContainer = Color(0xFF0B0E0D),
    background = Color(0xFFF2F4F3), onBackground = Color(0xFF0B0E0D),
    surface = Color(0xFFF2F4F3), onSurface = Color(0xFF0B0E0D),
    surfaceContainerLow = Color(0xFFF2F4F3), surfaceContainer = Color(0xFFEAF2ED), surfaceContainerHigh = Color(0xFFDDE2E0),
    onSurfaceVariant = Color(0xFF46504A), outline = Color(0xFFBFC7C3), outlineVariant = Color(0xFFBFC7C3),
    error = Color(0xFF7C3527), onError = Color(0xFFF2F4F3), errorContainer = Color(0xFF7C3527), onErrorContainer = Color(0xFFF2F4F3),
    inverseSurface = Color(0xFF1E2622), inverseOnSurface = Color(0xFFF2F4F3), inversePrimary = Color(0xFF7FB29C),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FB29C), onPrimary = Color(0xFF0B0E0D),
    primaryContainer = Color(0xFF1B3A30), onPrimaryContainer = Color(0xFFCFE2D8),
    secondary = Color(0xFF9BA8A2), onSecondary = Color(0xFF0B0E0D),
    secondaryContainer = Color(0xFF2C332F), onSecondaryContainer = Color(0xFFF2F4F3),
    tertiary = Color(0xFFB9A87C), onTertiary = Color(0xFF0B0E0D),
    tertiaryContainer = Color(0xFF2C332F), onTertiaryContainer = Color(0xFFE4DCC6),
    background = Color(0xFF0B0E0D), onBackground = Color(0xFFF2F4F3),
    surface = Color(0xFF1E2622), onSurface = Color(0xFFF2F4F3),
    surfaceContainerLow = Color(0xFF1E2622), surfaceContainer = Color(0xFF12241E), surfaceContainerHigh = Color(0xFF2C332F),
    onSurfaceVariant = Color(0xFF9BA8A2), outline = Color(0xFF2C332F), outlineVariant = Color(0xFF2C332F),
    error = Color(0xFFA8503C), onError = Color(0xFFF2F4F3), errorContainer = Color(0xFFA8503C), onErrorContainer = Color(0xFFF2F4F3),
    inverseSurface = Color(0xFFF2F4F3), inverseOnSurface = Color(0xFF0B0E0D), inversePrimary = Color(0xFF2C6149),
)
private val TrainingType = Typography(
    displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp),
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
    val colors = if (dark) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, typography = TrainingType,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(10.dp), large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(20.dp))) {
        CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(colors.primary, if (dark) Color(0x38B9A87C) else Color(0x2E8C7C52)), content = content)
    }
}
