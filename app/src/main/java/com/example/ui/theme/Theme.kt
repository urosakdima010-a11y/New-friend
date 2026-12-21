package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.settings.ThemeMode

private val MyAiDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color(0xFF041024),
    primaryContainer = Color(0xFF172D54),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = LuminousTurquoise,
    onSecondary = Color(0xFF04211E),
    secondaryContainer = Color(0xFF0F3534),
    onSecondaryContainer = Color(0xFFBDFBF4),
    tertiary = RoyalPurple,
    onTertiary = Color(0xFF1B0A3B),
    tertiaryContainer = Color(0xFF2B1C4E),
    onTertiaryContainer = Color(0xFFE7DCFF),
    background = ObsidianVoid,
    onBackground = TextPrimaryDark,
    surface = DeepNavy,
    onSurface = TextPrimaryDark,
    surfaceVariant = CardSurfaceDark,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = DeepNavy,
    surfaceContainer = CardSurfaceDark,
    surfaceContainerHigh = CardSurfaceHighDark,
    surfaceContainerHighest = Color(0xFF202F50),
    outline = BorderSubtleDark,
    outlineVariant = Color(0xFF1B2742),
    error = ErrorRoseDark,
    onError = Color(0xFF2E0815),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFD8E0)
)

private val MyAiLightColorScheme = lightColorScheme(
    primary = BlueLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = TurquoiseLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF115E59),
    tertiary = PurpleLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDE9FE),
    onTertiaryContainer = Color(0xFF4C1D95),
    background = LightCanvas,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = Color(0xFFF8FAFF),
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDCE5F7),
    outline = BorderSubtleLight,
    outlineVariant = Color(0xFFE2E8F0),
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

val MyAiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object MyAiGradients {
    val accentHorizontal: Brush
        get() = Brush.horizontalGradient(
            listOf(ElectricBlue, LuminousTurquoise, RoyalPurple)
        )

    val userBubble: Brush
        get() = Brush.linearGradient(
            listOf(Color(0xFF2152A8), Color(0xFF463596))
        )

    val subtleSurfaceGlow: Brush
        get() = Brush.verticalGradient(
            listOf(Color(0xFF0E172C), ObsidianVoid)
        )
}

@Composable
fun MyAiTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (isDark) MyAiDarkColorScheme else MyAiLightColorScheme,
        typography = MyAiTypography,
        shapes = MyAiShapes,
        content = content
    )
}
