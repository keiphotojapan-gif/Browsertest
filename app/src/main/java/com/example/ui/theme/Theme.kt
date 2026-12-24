package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = NeutralAccentDark,
    onPrimary = DarkCanvas,
    secondary = DarkInkSecondary,
    tertiary = DarkInkTertiary,
    background = DarkCanvas,
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceSecondary,
    onBackground = DarkInkPrimary,
    onSurface = DarkInkPrimary,
    onSurfaceVariant = DarkInkSecondary,
    error = SemanticDangerDark,
)

private val LightColorScheme = lightColorScheme(
    primary = NeutralAccentLight,
    onPrimary = LightSurface,
    secondary = LightInkSecondary,
    tertiary = LightInkTertiary,
    background = LightCanvas,
    surface = LightSurface,
    surfaceVariant = LightSurfaceSecondary,
    onBackground = LightInkPrimary,
    onSurface = LightInkPrimary,
    onSurfaceVariant = LightInkSecondary,
    error = SemanticDangerLight,
)

private val SafariShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun GlassBrowserTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) DarkSafariTokens else LightSafariTokens
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalSafariTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = SafariShapes,
            content = content,
        )
    }
}
