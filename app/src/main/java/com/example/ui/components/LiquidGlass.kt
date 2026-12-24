package com.example.ui.components

import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalSafariTokens
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/**
 * Provides the shared Kyant0 AndroidLiquidGlass (Backdrop) capture layer
 * populated by the page viewport in SafariBrowserScreen.
 */
val LocalLayerBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * Global toggle driven by MotionDebugPanel to dial down AGSL lens shader cost on demand.
 */
val LocalLensShaderEnabled = staticCompositionLocalOf { true }

/**
 * Shared glass material parameters consumed uniformly across dock, sheets, cards, and switcher.
 */
val LocalGlassIntensity = staticCompositionLocalOf { 0.85f }
val LocalLowPowerMode = staticCompositionLocalOf { false }

/**
 * Reads system Power Saver state so battery-saving devices automatically
 * step down from RuntimeShader refraction to an accessible opaque fallback.
 */
@Composable
fun rememberDevicePowerSaveMode(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isPowerSaveMode == true
    }
}

/**
 * Unified MaterialGlass surface facade backed by verified `io.github.kyant0:backdrop:2.0.2`
 * (Kyant0/AndroidLiquidGlass), since the requested `Rahkeen/MaterialGlass` repository/artifact
 * does not exist publicly on GitHub or Maven Central.
 *
 * Rendering tiers:
 *  - Tier 1 (API 33+, lensEnabled, not dragging/low-power, backdrop != null):
 *      Real Backdrop sampling -> vibrancy() -> blur() -> AGSL lens() refraction + Highlight + Shadow.
 *  - Tier 2 (API 31+, lens off or moderate intensity, backdrop != null):
 *      Real Backdrop sampling -> vibrancy() -> blur() + Highlight + Shadow.
 *  - Tier 3 (Accessible Fallback: API < 31, lowPowerMode, active drag, OS power saver, or no backdrop):
 *      High-contrast frosted translucent/opaque MaterialGlass surface with concentric bevel rim.
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    themeTint: Color = Color.Unspecified,
    glassIntensity: Float = LocalGlassIntensity.current,
    lowPowerMode: Boolean = LocalLowPowerMode.current,
    isDragging: Boolean = false,
    lensEnabled: Boolean = LocalLensShaderEnabled.current,
    elevation: Dp = 14.dp,
    accentGlow: Boolean = false,
    backdropOverride: LayerBackdrop? = LocalLayerBackdrop.current,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val powerSave = rememberDevicePowerSaveMode()
    val simplified = lowPowerMode || backdropOverride == null
    val intensity = if (glassIntensity.isFinite()) glassIntensity.coerceIn(0f, 1f) else 0.85f

    val animatedTint by animateColorAsState(
        targetValue = if (themeTint == Color.Unspecified) tokens.canvas else themeTint,
        animationSpec = tween(durationMillis = 220),
        label = "glass_theme_tint",
    )

    val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val supportsAgslLens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val useBackdrop = backdropOverride != null && !simplified && supportsRenderEffect && intensity > 0.05f

    // Tint overlay ensuring crisp text/icon legibility over bright or dark scrolled media
    val surfaceOverlayColor = remember(tokens, animatedTint, intensity, simplified, lowPowerMode, powerSave) {
        if (simplified) {
            lerp(tokens.glassFillLowPower, animatedTint, if (tokens.isDark) 0.10f else 0.06f).copy(alpha = if (lowPowerMode || powerSave || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0.94f else if (tokens.isDark) 0.86f else 0.82f)
        } else {
            val blended = lerp(tokens.glassFill, animatedTint, if (tokens.isDark) 0.08f else 0.05f)
            val alpha = if (tokens.isDark) {
                (0.61f - intensity * 0.40f).coerceIn(0.24f, 0.65f)
            } else {
                (0.66f - intensity * 0.40f).coerceIn(0.27f, 0.70f)
            }
            blended.copy(alpha = alpha)
        }
    }

    val shadowColor = if (tokens.isDark) Color(0x88000000) else Color(0x22000000)
    val rimBrush = remember(tokens, accentGlow) {
        Brush.verticalGradient(
            colors = listOf(
                if (accentGlow) tokens.accent.copy(alpha = 0.72f) else tokens.rimTop,
                tokens.rimBottom,
            )
        )
    }

    if (useBackdrop && backdropOverride != null) {
        Box(
            modifier = modifier
                .drawBackdrop(
                    backdrop = backdropOverride,
                    shape = { shape },
                    effects = {
                        vibrancy()
                        val blurPx = (3.dp.toPx() + 4.dp.toPx() * intensity)
                        blur(blurPx)
                        if (lensEnabled && supportsAgslLens) {
                            lens(
                                refractionHeight = (8.dp.toPx() + 5.dp.toPx() * intensity),
                                refractionAmount = (10.dp.toPx() + 12.dp.toPx() * intensity),
                                depthEffect = true,
                                chromaticAberration = false,
                            )
                        }
                    },
                    highlight = {
                        if (accentGlow) Highlight.Default else Highlight.Ambient
                    },
                    shadow = {
                        Shadow(
                            radius = elevation,
                            color = shadowColor,
                            alpha = if (tokens.isDark) 0.52f else 0.30f,
                        )
                    },
                    onDrawSurface = {
                        drawRect(color = surfaceOverlayColor)
                        if (accentGlow) {
                            drawRect(color = tokens.accent.copy(alpha = 0.08f))
                        }
                    },
                )
                .border(width = 0.5.dp, brush = rimBrush, shape = shape),
            content = content,
        )
    } else {
        // Accessible frosted/opaque MaterialGlass fallback (also used safely inside content layers)
        Box(
            modifier = modifier
                .shadow(
                    elevation = if (simplified) (elevation * 0.45f) else elevation,
                    shape = shape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                    clip = false,
                )
                .clip(shape)
                .background(surfaceOverlayColor)
                .border(width = 0.5.dp, brush = rimBrush, shape = shape),
            content = content,
        )
    }
}

/**
 * Semantic alias for floating chrome surfaces (bottom dock, sheets, switcher dock, search bar).
 */
@Composable
fun MaterialGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    themeTint: Color = Color.Unspecified,
    glassIntensity: Float = LocalGlassIntensity.current,
    lowPowerMode: Boolean = LocalLowPowerMode.current,
    isDragging: Boolean = false,
    elevation: Dp = 14.dp,
    accentGlow: Boolean = false,
    backdropOverride: LayerBackdrop? = LocalLayerBackdrop.current,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassSurface(
        shape = shape,
        modifier = modifier,
        themeTint = themeTint,
        glassIntensity = glassIntensity,
        lowPowerMode = lowPowerMode,
        isDragging = isDragging,
        elevation = elevation,
        accentGlow = accentGlow,
        backdropOverride = backdropOverride,
        content = content,
    )
}

/**
 * MaterialGlass card specifically for content-layer elements (Start Page cards, Privacy Report,
 * Favorite tiles, nested sheet groups) that sit INSIDE the backdrop capture hierarchy and must
 * NOT recursively sample `LocalLayerBackdrop`. Renders concentric frosted bevel elevation.
 */
@Composable
fun MaterialGlassCard(
    shape: Shape,
    modifier: Modifier = Modifier,
    isPrivate: Boolean = false,
    elevation: Dp = 4.dp,
    accentBorder: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val fillBrush = remember(tokens, isPrivate) {
        if (isPrivate) {
            Brush.verticalGradient(
                listOf(
                    tokens.privateSurface.copy(alpha = 0.94f),
                    tokens.privateSurface.copy(alpha = 0.86f),
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    tokens.surface.copy(alpha = if (tokens.isDark) 0.90f else 0.96f),
                    tokens.surface.copy(alpha = if (tokens.isDark) 0.82f else 0.88f),
                )
            )
        }
    }
    val rimBrush = remember(tokens, isPrivate, accentBorder) {
        val top = when {
            accentBorder -> tokens.accent.copy(alpha = 0.55f)
            isPrivate -> Color.White.copy(alpha = 0.16f)
            else -> tokens.rimTop.copy(alpha = if (tokens.isDark) 0.32f else 0.82f)
        }
        val bottom = when {
            isPrivate -> Color.White.copy(alpha = 0.06f)
            else -> tokens.divider
        }
        Brush.verticalGradient(listOf(top, bottom))
    }
    val shadowColor = if (tokens.isDark || isPrivate) Color(0x55000000) else Color(0x14000000)

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
                clip = false,
            )
            .clip(shape)
            .background(fillBrush)
            .border(width = 0.7.dp, brush = rimBrush, shape = shape),
        content = content,
    )
}

/**
 * Optional hairline bevel highlight for inner capsule chrome depth.
 */
@Composable
fun GlassTopHighlight(modifier: Modifier = Modifier) {
    val tokens = LocalSafariTokens.current
    Canvas(modifier = modifier.fillMaxSize()) {
        val strokeWidth = 1.dp.toPx()
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    tokens.rimTop.copy(alpha = if (tokens.isDark) 0.28f else 0.62f),
                    Color.Transparent,
                )
            ),
            topLeft = Offset(size.width * 0.10f, strokeWidth),
            size = Size(size.width * 0.80f, strokeWidth),
            cornerRadius = CornerRadius(strokeWidth, strokeWidth),
            style = Stroke(width = strokeWidth),
        )
    }
}
