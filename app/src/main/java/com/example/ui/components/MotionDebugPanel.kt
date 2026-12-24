package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motion.MotionDebugState
import com.example.motion.SafariPhysics
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.theme.LocalSafariTokens
import com.example.ui.theme.SafariTabularFamily
import kotlin.math.roundToInt

/**
 * Collapsible Motion Verification Panel anchored at the bottom edge.
 * Provides real-time control over spring stiffness, glass blur intensity,
 * low-power blur simplification, reduced motion override, and live FPS readout.
 */
@Composable
fun MotionDebugPanel(
    debugState: MotionDebugState,
    fps: Int,
    reducedMotionActive: Boolean,
    isDark: Boolean,
    onUpdate: ((MotionDebugState) -> MotionDebugState) -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
) {
    val tokens = LocalSafariTokens.current
    val fpsColor = when {
        fps >= 55 -> tokens.success
        fps >= 40 -> tokens.warning
        else -> tokens.destructive
    }

    LiquidGlassSurface(
        shape = RoundedCornerShape(22.dp),
        glassIntensity = debugState.glassIntensity,
        lowPowerMode = debugState.lowPowerMode,
        elevation = 12.dp,
        modifier = modifier
            .fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact collapsible handle header (48dp touch height)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("debug_panel_toggle")
                    .clickable { onUpdate { it.copy(panelExpanded = !it.panelExpanded) } }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SafariGlyph(
                    icon = SafariIconType.Sliders,
                    tint = tokens.accent,
                    size = 16.dp,
                    glassReflection = false,
                )
                Text(
                    text = "モーション検証",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    color = tokens.inkPrimary,
                )
                if (debugState.lowPowerMode) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.warning.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "低電力",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = tokens.warning,
                        )
                    }
                } else {
                    val tierText = when {
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && debugState.lensEnabled -> "AGSL"
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> "Blur"
                        else -> "Solid"
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = tierText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = tokens.accent,
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (debugState.showFps) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(fpsColor.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(fpsColor),
                        )
                        Text(
                            text = "$fps FPS",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SafariTabularFamily,
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            ),
                            color = fpsColor,
                        )
                    }
                }
                SafariGlyph(
                    icon = if (debugState.panelExpanded) SafariIconType.FindDown else SafariIconType.FindUp,
                    tint = tokens.inkSecondary,
                    size = 16.dp,
                    glassReflection = false,
                )
                if (onClose != null) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .testTag("debug_panel_close")
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        SafariGlyph(
                            icon = SafariIconType.Close,
                            tint = tokens.inkSecondary,
                            size = 16.dp,
                            glassReflection = false,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = debugState.panelExpanded,
                enter = fadeIn() + expandVertically(
                    animationSpec = SafariPhysics.spec(SafariPhysics.SheetExpand, debugState.stiffnessScale, reducedMotionActive)
                ),
                exit = fadeOut() + shrinkVertically(
                    animationSpec = SafariPhysics.spec(SafariPhysics.SheetExpand, debugState.stiffnessScale, reducedMotionActive)
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Spring stiffness slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "スプリング硬さ (k倍率)",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.inkSecondary,
                        )
                        Text(
                            text = "×${((debugState.stiffnessScale * 100).roundToInt() / 100f)}  (Tap ${(SafariPhysics.TapRebound.stiffness * debugState.stiffnessScale).roundToInt()})",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SafariTabularFamily,
                                fontFeatureSettings = "tnum",
                            ),
                            color = tokens.accent,
                        )
                    }
                    Slider(
                        value = debugState.stiffnessScale,
                        onValueChange = { v -> onUpdate { it.copy(stiffnessScale = v) } },
                        valueRange = 0.6f..1.6f,
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.accent,
                            activeTrackColor = tokens.accent,
                            inactiveTrackColor = tokens.divider,
                        ),
                        modifier = Modifier.fillMaxWidth().height(28.dp).testTag("debug_stiffness_slider"),
                    )

                    // Glass intensity slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "ガラス強度 (屈折/ノイズ)",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.inkSecondary,
                        )
                        Text(
                            text = "${(debugState.glassIntensity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SafariTabularFamily,
                                fontFeatureSettings = "tnum",
                            ),
                            color = tokens.accent,
                        )
                    }
                    Slider(
                        value = debugState.glassIntensity,
                        onValueChange = { v -> onUpdate { it.copy(glassIntensity = v) } },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.accent,
                            activeTrackColor = tokens.accent,
                            inactiveTrackColor = tokens.divider,
                        ),
                        modifier = Modifier.fillMaxWidth().height(28.dp).testTag("debug_glass_slider"),
                    )

                    // Quick toggles row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DebugSwitchItem(
                            label = "低電力(簡易)",
                            checked = debugState.lowPowerMode,
                            onCheckedChange = { c -> onUpdate { it.copy(lowPowerMode = c) } },
                            testTag = "debug_low_power_switch",
                            modifier = Modifier.weight(1f),
                        )
                        DebugSwitchItem(
                            label = "レンズ屈折",
                            checked = debugState.lensEnabled,
                            onCheckedChange = { c -> onUpdate { it.copy(lensEnabled = c) } },
                            testTag = "debug_lens_switch",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DebugSwitchItem(
                            label = "FPS表示",
                            checked = debugState.showFps,
                            onCheckedChange = { c -> onUpdate { it.copy(showFps = c) } },
                            testTag = "debug_fps_switch",
                            modifier = Modifier.weight(1f),
                        )
                        DebugSwitchItem(
                            label = "視差軽減",
                            checked = debugState.reducedMotionOverride,
                            onCheckedChange = { c -> onUpdate { it.copy(reducedMotionOverride = c) } },
                            testTag = "debug_reduced_motion_switch",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Tab k=${(SafariPhysics.TabSwitcher.stiffness * debugState.stiffnessScale).roundToInt()} d=30 m=1.0",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SafariTabularFamily,
                                fontFeatureSettings = "tnum",
                                fontSize = 9.5.sp,
                            ),
                            color = tokens.inkTertiary,
                        )
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tokens.accent.copy(alpha = 0.14f))
                                .clickable(onClick = onToggleTheme)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            SafariGlyph(
                                icon = if (isDark) SafariIconType.Sun else SafariIconType.Moon,
                                tint = tokens.accent,
                                size = 13.dp,
                                glassReflection = false,
                            )
                            Text(
                                text = if (isDark) "ライト" else "ダーク",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugSwitchItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.45f else 0.7f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = tokens.inkPrimary,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = tokens.onAccent,
                checkedTrackColor = tokens.accent,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}
