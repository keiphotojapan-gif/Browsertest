package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Neutral Safari semantic accents (no heavy blue system tint)
val NeutralInkLight = Color(0xFF1C1C1E)
val NeutralInkDark = Color(0xFFF2F2F7)
val NeutralAccentLight = Color(0xFF0068E0)
val NeutralAccentDark = Color(0xFF0A84FF)

// Status semantic tones (restrained, accessible contrast)
val SemanticSuccessLight = Color(0xFF1F7A3D)
val SemanticSuccessDark = Color(0xFF34C759)
val SemanticWarningLight = Color(0xFFA15C07)
val SemanticWarningDark = Color(0xFFFFB340)
val SemanticDangerLight = Color(0xFFC22B24)
val SemanticDangerDark = Color(0xFFFF453A)

// Light Mode neutral surfaces
val LightCanvas = Color(0xFFF5F5F7)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceSecondary = Color(0xFFE5E5EA)
val LightGlassFill = Color(0xCCFBFBFD)
val LightGlassFillSolid = Color(0xF6F7F7F9)
val LightGlassRimTop = Color(0xE6FFFFFF)
val LightGlassRimBottom = Color(0x1F000000)
val LightInkPrimary = Color(0xFF111113)
val LightInkSecondary = Color(0xFF56565C)
val LightInkTertiary = Color(0xFF8A8A92)
val LightDivider = Color(0x16000000)

// Dark Mode neutral surfaces
val DarkCanvas = Color(0xFF000000)
val DarkSurface = Color(0xFF1C1C1E)
val DarkSurfaceSecondary = Color(0xFF2C2C2E)
val DarkGlassFill = Color(0xC21D1D20)
val DarkGlassFillSolid = Color(0xF518181B)
val DarkGlassRimTop = Color(0x3DFFFFFF)
val DarkGlassRimBottom = Color(0x52000000)
val DarkInkPrimary = Color(0xFFF5F5F7)
val DarkInkSecondary = Color(0xFFA7A7B0)
val DarkInkTertiary = Color(0xFF6E6E77)
val DarkDivider = Color(0x22FFFFFF)

// Private browsing subtle charcoal tint
val PrivateCanvas = Color(0xFF141416)
val PrivateSurface = Color(0xFF222226)

@Immutable
data class SafariGlassTokens(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val privateCanvas: Color,
    val privateSurface: Color,
    val glassFill: Color,
    val glassFillLowPower: Color,
    val rimTop: Color,
    val rimBottom: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val destructive: Color,
    val success: Color,
    val warning: Color,
    val edgeFadeTop: Color,
    val edgeFadeBottom: Color,
    // Concentric radius & spacing tokens
    val pillRadius: Dp = 26.dp,
    val sheetOuterRadius: Dp = 32.dp,
    val cardRadius: Dp = 22.dp,
    val innerTileRadius: Dp = 16.dp,
    val screenHorizontalPadding: Dp = 12.dp,
)

val LightSafariTokens = SafariGlassTokens(
    isDark = false,
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceSecondary = LightSurfaceSecondary,
    privateCanvas = Color(0xFF232327),
    privateSurface = Color(0xFF323238),
    glassFill = LightGlassFill,
    glassFillLowPower = LightGlassFillSolid,
    rimTop = LightGlassRimTop,
    rimBottom = LightGlassRimBottom,
    inkPrimary = LightInkPrimary,
    inkSecondary = LightInkSecondary,
    inkTertiary = LightInkTertiary,
    divider = LightDivider,
    accent = NeutralAccentLight,
    onAccent = Color(0xFFFFFFFF),
    destructive = SemanticDangerLight,
    success = SemanticSuccessLight,
    warning = SemanticWarningLight,
    edgeFadeTop = LightCanvas.copy(alpha = 0.88f),
    edgeFadeBottom = LightCanvas.copy(alpha = 0.90f),
)

val DarkSafariTokens = SafariGlassTokens(
    isDark = true,
    canvas = DarkCanvas,
    surface = DarkSurface,
    surfaceSecondary = DarkSurfaceSecondary,
    privateCanvas = PrivateCanvas,
    privateSurface = PrivateSurface,
    glassFill = DarkGlassFill,
    glassFillLowPower = DarkGlassFillSolid,
    rimTop = DarkGlassRimTop,
    rimBottom = DarkGlassRimBottom,
    inkPrimary = DarkInkPrimary,
    inkSecondary = DarkInkSecondary,
    inkTertiary = DarkInkTertiary,
    divider = DarkDivider,
    accent = NeutralAccentDark,
    onAccent = Color(0xFF000000),
    destructive = SemanticDangerDark,
    success = SemanticSuccessDark,
    warning = SemanticWarningDark,
    edgeFadeTop = DarkCanvas.copy(alpha = 0.86f),
    edgeFadeBottom = DarkCanvas.copy(alpha = 0.90f),
)

val LocalSafariTokens = staticCompositionLocalOf { LightSafariTokens }
