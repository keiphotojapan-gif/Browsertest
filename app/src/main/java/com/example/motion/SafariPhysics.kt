package com.example.motion

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Spring physics specification parameterized in (stiffness, damping, mass)
 * matching iOS Safari / Motion.dev tuning presets.
 *
 * Conversion to Compose SpringSpec:
 *   effectiveStiffness = stiffness / mass
 *   dampingRatio       = damping / (2 * sqrt(stiffness * mass))
 */
@Immutable
data class SpringConfig(
    val label: String,
    val stiffness: Float,
    val damping: Float,
    val mass: Float,
) {
    fun toSpringSpec(
        stiffnessScale: Float = 1f,
        visibilityThreshold: Float? = null,
    ): SpringSpec<Float> {
        val k = (stiffness * stiffnessScale).coerceAtLeast(80f)
        val ratio = (damping / (2f * sqrt(k * mass))).coerceIn(0.45f, 1.25f)
        return spring(
            dampingRatio = ratio,
            stiffness = k / mass,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun <T> toTypedSpringSpec(
        stiffnessScale: Float = 1f,
        visibilityThreshold: T? = null,
    ): SpringSpec<T> {
        val k = (stiffness * stiffnessScale).coerceAtLeast(80f)
        val ratio = (damping / (2f * sqrt(k * mass))).coerceIn(0.45f, 1.25f)
        return spring(
            dampingRatio = ratio,
            stiffness = k / mass,
            visibilityThreshold = visibilityThreshold,
        )
    }
}

/**
 * Central repository of all motion physics constants for GlassBrowser.
 * Tune these values here (or interactively via the Motion Verification Panel).
 */
object SafariPhysics {
    /** Tap / press rebound (whileTap equivalent — crisp tactile detent) */
    val TapRebound = SpringConfig(
        label = "Tap",
        stiffness = 520f,
        damping = 38f,
        mass = 0.72f,
    )

    /** Bottom sheets / expanding search overlay (magnetized settle) */
    val SheetExpand = SpringConfig(
        label = "Sheet",
        stiffness = 360f,
        damping = 36f,
        mass = 0.90f,
    )

    /** Bottom dock compact/expand morph (near-critically damped, zero chatter) */
    val DockMorph = SpringConfig(
        label = "Dock",
        stiffness = 390f,
        damping = 37f,
        mass = 0.85f,
    )

    /** Edge swipe / tab card snap-back (velocity-coupled magnetic finish) */
    val SwipeSnap = SpringConfig(
        label = "Swipe",
        stiffness = 420f,
        damping = 36f,
        mass = 0.88f,
    )

    /** Tab switcher convergence (layout / shared-element transition) */
    val TabSwitcher = SpringConfig(
        label = "Tab",
        stiffness = 340f,
        damping = 38f,
        mass = 1.0f,
    )

    // A spring may overshoot its target even with a nominal 0 dp endpoint.
    // Rendering constraints are independent of motion tuning or system animator scale.
    fun safeCornerRadius(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 28f) else 0f

    /** Horizontal edge-swipe navigation commit/cancel thresholds */
    const val SWIPE_COMMIT_DISTANCE_FRACTION = 0.28f
    const val SWIPE_COMMIT_VELOCITY_PX = 860f
    const val TAB_DISMISS_DISTANCE_FRACTION = 0.30f
    const val TAB_DISMISS_VELOCITY_PX = 780f
    const val DRAG_ELASTIC_RESISTANCE = 0.36f

    /** Density-independent scroll hysteresis thresholds (dp) preventing fling flicker */
    const val SCROLL_HIDE_DELTA_DP = 42f
    const val SCROLL_SHOW_DELTA_DP = 24f
    const val SCROLL_EXPAND_TOP_ZONE_DP = 56f
    const val SCROLL_TOGGLE_COOLDOWN_MS = 320L

    /** Shared single source of truth for bottom dock heights (dp) */
    const val BOTTOM_DOCK_EXPANDED_HEIGHT_DP = 112f
    const val BOTTOM_DOCK_COMPACT_HEIGHT_DP = 44f
    const val BOTTOM_DOCK_OUTER_PADDING_DP = 10f

    fun floatSpec(
        preset: SpringConfig,
        stiffnessScale: Float,
        reducedMotion: Boolean,
        visibilityThreshold: Float = 0.001f,
    ): FiniteAnimationSpec<Float> =
        if (reducedMotion) snap()
        else preset.toSpringSpec(stiffnessScale, visibilityThreshold)

    fun <T> spec(
        preset: SpringConfig,
        stiffnessScale: Float,
        reducedMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else preset.toTypedSpringSpec(stiffnessScale, visibilityThreshold)

    /**
     * Elastic rubber-band curve mimicking iOS UIScrollView / Motion dragElastic.
     */
    fun rubberBand(offset: Float, limit: Float, resistance: Float = DRAG_ELASTIC_RESISTANCE): Float {
        if (limit <= 0f) return offset * resistance
        val absOffset = abs(offset)
        val sign = if (offset < 0f) -1f else 1f
        val damped = (1f - (1f / ((absOffset * resistance / limit) + 1f))) * limit
        return sign * damped
    }
}

@Immutable
data class MotionDebugState(
    val stiffnessScale: Float = 1.0f,
    val glassIntensity: Float = 0.85f,
    val lowPowerMode: Boolean = false,
    val lensEnabled: Boolean = true,
    val showFps: Boolean = false,
    val reducedMotionOverride: Boolean = false,
    val panelExpanded: Boolean = false,
)

@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        } catch (_: Exception) {
            1f
        }
        scale == 0f
    }
}

/**
 * Lightweight frame-rate monitor sampled every ~320ms so it doesn't trigger
 * per-frame recompositions inside the browser shell.
 */
@Composable
fun rememberFpsState(enabled: Boolean): State<Int> {
    val fps = remember { mutableIntStateOf(60) }
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        var frameCount = 0
        var windowStart = 0L
        while (true) {
            withFrameNanos { now ->
                if (windowStart == 0L) {
                    windowStart = now
                    frameCount = 0
                } else {
                    frameCount++
                    val elapsedNs = now - windowStart
                    if (elapsedNs >= 320_000_000L) {
                        val computed = (frameCount * 1_000_000_000L / elapsedNs).toInt().coerceIn(1, 144)
                        fps.intValue = computed
                        windowStart = now
                        frameCount = 0
                    }
                }
            }
        }
    }
    return fps
}
