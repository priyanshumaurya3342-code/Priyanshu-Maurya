package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.ThemeMode

@Immutable
data class PraqniExtendedColors(
    val userBubble: Color,
    val userBubbleInk: Color,
    val codeBackground: Color,
    val codeHeader: Color,
    val codeInk: Color,
    val accentSpark: Color,
    val accentCyan: Color,
    val hairline: Color,
    val composerBackground: Color,
    val isDark: Boolean,
)

private val LightExtended = PraqniExtendedColors(
    userBubble = LightUserBubble,
    userBubbleInk = LightUserBubbleInk,
    codeBackground = LightCodeBg,
    codeHeader = LightCodeHeader,
    codeInk = LightCodeInk,
    accentSpark = PraqniSaffron,
    accentCyan = PraqniCyan,
    hairline = LightOutlineVariant,
    composerBackground = LightSurface,
    isDark = false,
)

private val DarkExtended = PraqniExtendedColors(
    userBubble = DarkUserBubble,
    userBubbleInk = DarkUserBubbleInk,
    codeBackground = DarkCodeBg,
    codeHeader = DarkCodeHeader,
    codeInk = DarkCodeInk,
    accentSpark = PraqniSaffronLight,
    accentCyan = PraqniCyan,
    hairline = DarkOutlineVariant,
    composerBackground = DarkSurfaceContainer,
    isDark = true,
)

val LocalPraqniColors = staticCompositionLocalOf { DarkExtended }

private val PraqniLightScheme = lightColorScheme(
    primary = PraqniIndigo,
    onPrimary = Color.White,
    primaryContainer = LightUserBubble,
    onPrimaryContainer = LightUserBubbleInk,
    secondary = PraqniSaffron,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFF3DB),
    onSecondaryContainer = Color(0xFF4C2E00),
    tertiary = PraqniCyan,
    onTertiary = Color(0xFF002430),
    background = LightCanvas,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceContainer,
    onSurfaceVariant = LightInkSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = Color(0xFFF7F7F4),
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceElevated,
    surfaceContainerHighest = Color(0xFFE3E3DC),
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    onError = Color.White,
    errorContainer = LightErrorContainer,
    onErrorContainer = Color(0xFF5F1111),
)

private val PraqniDarkScheme = darkColorScheme(
    primary = PraqniIndigoLight,
    onPrimary = Color(0xFF0B1437),
    primaryContainer = DarkUserBubble,
    onPrimaryContainer = DarkUserBubbleInk,
    secondary = PraqniSaffronLight,
    onSecondary = Color(0xFF332000),
    secondaryContainer = Color(0xFF3B2B11),
    onSecondaryContainer = Color(0xFFFFE1AD),
    tertiary = PraqniCyan,
    onTertiary = Color(0xFF002430),
    background = DarkCanvas,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkInkSecondary,
    surfaceContainerLowest = Color(0xFF0A0B0F),
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerHighest = Color(0xFF2D3243),
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = Color(0xFF410E0B),
    errorContainer = DarkErrorContainer,
    onErrorContainer = Color(0xFFFFDAD6),
)

private val PraqniShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PraqniTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (isDark) PraqniDarkScheme else PraqniLightScheme
    val extended = if (isDark) DarkExtended else LightExtended

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(LocalPraqniColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PraqniTypography,
            shapes = PraqniShapes,
            content = content,
        )
    }
}
