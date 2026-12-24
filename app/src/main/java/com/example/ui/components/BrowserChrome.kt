package com.example.ui.components

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BarLayoutMode
import com.example.data.RenderMode
import com.example.data.START_PAGE_URL
import com.example.data.extractHost
import com.example.motion.SafariPhysics
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.icons.SpringGlassIconButton
import com.example.ui.theme.LocalSafariTokens

/**
 * Floating Liquid Glass Address Bar with nonlinear progress indicator and
 * zero-recomposition scroll compaction driven by collapseFractionProvider.
 */
@Composable
fun FloatingAddressBar(
    url: String,
    pageTitle: String? = null,
    favicon: Bitmap? = null,
    renderMode: RenderMode,
    isLoading: Boolean,
    loadProgress: Float,
    showProgressBar: Boolean,
    themeTint: Color,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    isDragging: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    collapseFractionProvider: () -> Float,
    onAddressTap: () -> Unit,
    onReloadOrStop: () -> Unit,
    onToggleReader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "address_tap_scale",
    )

    val animatedProgress by animateFloatAsState(
        targetValue = loadProgress,
        animationSpec = tween(durationMillis = if (isLoading) 180 else 120),
        label = "load_progress",
    )

    val displayHost = remember(url) { extractHost(url) }
    val isSecure = url.startsWith("https://")
    val pillShape = RoundedCornerShape(tokens.pillRadius)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val c = collapseFractionProvider().coerceIn(0f, 1f)
                val s = 1f - 0.14f * c
                scaleX = s * pressScale
                scaleY = (1f - 0.18f * c) * pressScale
                translationY = -10.dp.toPx() * c
            },
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            shape = pillShape,
            themeTint = themeTint,
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            isDragging = isDragging,
            elevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("address_bar_pill")
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onAddressTap,
                ),
        ) {
            GlassTopHighlight()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Reader toggle on the left
                Box(
                    modifier = Modifier.graphicsLayer {
                        val c = collapseFractionProvider().coerceIn(0f, 1f)
                        alpha = (1f - c * 1.6f).coerceIn(0f, 1f)
                    }
                ) {
                    SpringGlassIconButton(
                        icon = SafariIconType.Reader,
                        contentDescription = stringResource(R.string.cd_reader),
                        testTag = "address_reader_button",
                        enabled = url != START_PAGE_URL,
                        tint = if (renderMode == RenderMode.Reader) tokens.accent else tokens.inkSecondary,
                        iconSize = 19.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onToggleReader,
                    )
                }

                // Centered Favicon / Lock + Host
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (favicon != null && url != START_PAGE_URL) {
                        Image(
                            bitmap = favicon.asImageBitmap(),
                            contentDescription = pageTitle ?: displayHost,
                            modifier = Modifier
                                .size(15.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    } else if (isSecure) {
                        SafariGlyph(
                            icon = SafariIconType.Lock,
                            tint = tokens.inkSecondary,
                            size = 13.dp,
                            glassReflection = false,
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    } else if (url == START_PAGE_URL) {
                        SafariGlyph(
                            icon = SafariIconType.Search,
                            tint = tokens.inkSecondary,
                            size = 14.dp,
                            glassReflection = false,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = displayHost,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                        ),
                        color = tokens.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (renderMode == RenderMode.LiveWebView) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tokens.success),
                        )
                    }
                }

                // Reload / Stop button on the right
                Box(
                    modifier = Modifier.graphicsLayer {
                        val c = collapseFractionProvider().coerceIn(0f, 1f)
                        alpha = (1f - c * 1.6f).coerceIn(0f, 1f)
                    }
                ) {
                    SpringGlassIconButton(
                        icon = if (isLoading) SafariIconType.Stop else SafariIconType.Reload,
                        contentDescription = stringResource(
                            if (isLoading) R.string.cd_stop_loading else R.string.cd_reload
                        ),
                        testTag = "address_reload_button",
                        enabled = url != START_PAGE_URL,
                        tint = if (isLoading) tokens.accent else tokens.inkSecondary,
                        iconSize = 19.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onReloadOrStop,
                    )
                }
            }

            // Nonlinear Load Progress Bar hugging bottom inner curve
            AnimatedVisibility(
                visible = showProgressBar,
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(240)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.6.dp)
                        .clip(CircleShape)
                        .background(tokens.accent.copy(alpha = 0.14f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0.03f, 1f))
                            .height(2.6.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        tokens.accent.copy(alpha = 0.72f),
                                        tokens.accent,
                                    )
                                )
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Floating Liquid Glass Bottom Toolbar with Back, Forward, Share, Bookmarks, and Tabs badge.
 */
@Composable
fun FloatingBottomToolbar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    tabCount: Int,
    themeTint: Color,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    isDragging: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    collapseFractionProvider: () -> Float,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onShare: () -> Unit,
    onBookmarks: () -> Unit,
    onTabs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val c = collapseFractionProvider().coerceIn(0f, 1f)
                translationY = 88.dp.toPx() * c
                alpha = (1f - c * 1.15f).coerceIn(0f, 1f)
                scaleX = 1f - 0.05f * c
                scaleY = 1f - 0.05f * c
            },
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            shape = CircleShape,
            themeTint = themeTint,
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            isDragging = isDragging,
            elevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
        ) {
            GlassTopHighlight()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpringGlassIconButton(
                    icon = SafariIconType.Back,
                    contentDescription = stringResource(R.string.cd_back),
                    testTag = "toolbar_back_button",
                    enabled = canGoBack,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onBack,
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Forward,
                    contentDescription = stringResource(R.string.cd_forward),
                    testTag = "toolbar_forward_button",
                    enabled = canGoForward,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onForward,
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Share,
                    contentDescription = stringResource(R.string.cd_share),
                    testTag = "toolbar_share_button",
                    tint = tokens.accent,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onShare,
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Bookmarks,
                    contentDescription = stringResource(R.string.cd_bookmarks),
                    testTag = "toolbar_bookmarks_button",
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onBookmarks,
                )
                // Tabs button with tiny numeric count overlay
                Box(contentAlignment = Alignment.Center) {
                    SpringGlassIconButton(
                        icon = SafariIconType.Tabs,
                        contentDescription = stringResource(R.string.cd_tabs),
                        testTag = "toolbar_tabs_button",
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onTabs,
                    )
                    
                }
            }
        }
    }
}

/**
 * Unified iOS Safari Bottom Floating Dock:
 *  - Expanded (collapseFraction = 0f): Address/Search pill + Back / Forward / Share / Bookmarks / Tabs toolbar.
 *  - Compact  (collapseFraction = 1f): Centered slim domain pill (44.dp high) that maximizes viewport area.
 *  - Strict hit-test bounds: Transparent outer margins never intercept taps destined for the WebView.
 *  - Popup mode: Displays a dedicated Close button so OAuth sign-in popups can be dismissed cleanly.
 */
@Composable
fun SafariBottomDock(
    url: String,
    pageTitle: String?,
    favicon: Bitmap?,
    renderMode: RenderMode,
    barLayoutMode: BarLayoutMode = BarLayoutMode.Bottom,
    isPopupTab: Boolean,
    isLoading: Boolean,
    loadProgress: Float,
    showProgressBar: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    tabCount: Int,
    themeTint: Color,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    isDragging: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    isCompact: Boolean,
    collapseFractionProvider: () -> Float,
    onAddressTap: () -> Unit,
    onReloadOrStop: () -> Unit,
    onToggleReader: () -> Unit,
    onClosePopup: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onShare: () -> Unit,
    onBookmarks: () -> Unit,
    onTabs: () -> Unit,
    modifier: Modifier = Modifier,
    onPageMenu: () -> Unit = onShare,
    onStepTab: (Int) -> Unit = {},
) {
    val tokens = LocalSafariTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.968f else 1f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "dock_address_tap_scale",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = loadProgress,
        animationSpec = tween(durationMillis = if (isLoading) 180 else 120),
        label = "dock_load_progress",
    )

    val displayHost = remember(url, pageTitle, isPopupTab) {
        when {
            url == "about:blank" || url.isBlank() -> pageTitle ?: "認証ウィンドウ"
            else -> extractHost(url)
        }
    }
    val isSecure = url.startsWith("https://")
    val pillShape = RoundedCornerShape(tokens.pillRadius)

    // A swipe on the floating chrome is tab navigation, never a WebView transform.
    val latestStep by rememberUpdatedState(onStepTab)
    val latestTabs by rememberUpdatedState(onTabs)
    var dragX by remember { mutableStateOf(0f) }
    var dragY by remember { mutableStateOf(0f) }
    val stretchX by animateFloatAsState(
        targetValue = dragX * 0.12f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SwipeSnap, stiffnessScale, reducedMotion),
        label = "dock_swipe_x",
    )
    val stretchY by animateFloatAsState(
        targetValue = dragY.coerceAtMost(0f) * 0.10f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SwipeSnap, stiffnessScale, reducedMotion),
        label = "dock_swipe_y",
    )

    // Keep one animated layout transition rather than switching heights in a single frame.
    AnimatedContent(
        targetState = isCompact,
        modifier = modifier
            .graphicsLayer {
                translationX = stretchX.coerceIn(-14.dp.toPx(), 14.dp.toPx())
                translationY = stretchY.coerceIn(-12.dp.toPx(), 0f)
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragX = 0f; dragY = 0f },
                    onDragCancel = { dragX = 0f; dragY = 0f },
                    onDragEnd = {
                        if (dragY < -36.dp.toPx() && kotlin.math.abs(dragY) > kotlin.math.abs(dragX)) {
                            latestTabs()
                        } else if (kotlin.math.abs(dragX) > 48.dp.toPx() && kotlin.math.abs(dragX) > kotlin.math.abs(dragY)) {
                            latestStep(if (dragX < 0f) 1 else -1)
                        }
                        dragX = 0f; dragY = 0f
                    },
                ) { change, amount ->
                    change.consume()
                    dragX += amount.x
                    dragY += amount.y
                }
            },
        transitionSpec = {
            (fadeIn(tween(if (reducedMotion) 0 else 130)) togetherWith
                fadeOut(tween(if (reducedMotion) 0 else 75))).using(
                SizeTransform(clip = false) { _, _ ->
                    if (reducedMotion) snap() else SafariPhysics.spec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion)
                }
            )
        },
        contentAlignment = Alignment.BottomCenter,
        label = "dock_compaction",
    ) { compact ->
    if (compact) {
        MaterialGlassSurface(
            shape = CircleShape,
            themeTint = themeTint,
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            isDragging = isDragging,
            elevation = 14.dp,
            modifier = Modifier
                .height(44.dp)
                .graphicsLayer {
                    val c = collapseFractionProvider().coerceIn(0f, 1f)
                    scaleX = (0.94f + 0.06f * c) * pressScale
                    scaleY = (0.94f + 0.06f * c) * pressScale
                    translationY = 4.dp.toPx() * c
                }
                .testTag("bottom_dock_compact_pill")
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onAddressTap,
                ),
        ) {
            GlassTopHighlight()
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSecure) {
                    SafariGlyph(
                        icon = SafariIconType.Lock,
                        tint = tokens.inkSecondary,
                        size = 12.dp,
                        glassReflection = false,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                } else if (url == START_PAGE_URL) {
                    SafariGlyph(
                        icon = SafariIconType.Search,
                        tint = tokens.inkSecondary,
                        size = 13.dp,
                        glassReflection = false,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = displayHost,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                    ),
                    color = tokens.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showProgressBar) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(tokens.accent.copy(alpha = 0.14f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0.05f, 1f))
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(tokens.accent),
                    )
                }
            }
        }
    } else if (barLayoutMode == BarLayoutMode.Compact) {
        // Independent glass islands: navigation | URL capsule | tab overview / More.
        // No full-width outer pill, and no nested translucent URL background.
        Row(
            modifier = Modifier.fillMaxWidth().height(54.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialGlassSurface(
                shape = CircleShape,
                themeTint = themeTint,
                glassIntensity = glassIntensity,
                lowPowerMode = lowPowerMode,
                isDragging = isDragging,
                elevation = 8.dp,
                modifier = Modifier.height(50.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpringGlassIconButton(
                        icon = if (isPopupTab) SafariIconType.Close else SafariIconType.Back,
                        contentDescription = if (isPopupTab) "認証ウィンドウを閉じる" else stringResource(R.string.cd_back),
                        testTag = "compact_back_button",
                        enabled = isPopupTab || canGoBack,
                        iconSize = 20.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = if (isPopupTab) onClosePopup else onBack,
                    )
                    AnimatedVisibility(visible = canGoForward && !isPopupTab) {
                        SpringGlassIconButton(
                            icon = SafariIconType.Forward,
                            contentDescription = stringResource(R.string.cd_forward),
                            testTag = "compact_forward_button",
                            iconSize = 19.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onForward,
                        )
                    }
                }
            }

            MaterialGlassSurface(
                shape = CircleShape,
                themeTint = themeTint,
                glassIntensity = glassIntensity,
                lowPowerMode = lowPowerMode,
                isDragging = isDragging,
                elevation = 8.dp,
                modifier = Modifier.weight(1f).height(50.dp)
                    .graphicsLayer {
                        scaleX = pressScale.coerceIn(0.9f, 1.06f)
                        scaleY = pressScale.coerceIn(0.9f, 1.06f)
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Page menu at the left of the URL. The existing page options remain available.
                    SpringGlassIconButton(
                        icon = if (url == START_PAGE_URL) SafariIconType.Search else SafariIconType.Reader,
                        contentDescription = if (url == START_PAGE_URL) "検索" else "ページメニュー",
                        testTag = "compact_page_menu",
                        iconSize = 17.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = if (url == START_PAGE_URL) onAddressTap else onPageMenu,
                    )
                    Box(
                        modifier = Modifier.weight(1f).height(48.dp)
                            .testTag("address_bar_pill")
                            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onAddressTap),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = displayHost,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            color = tokens.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (url != START_PAGE_URL) {
                        SpringGlassIconButton(
                            icon = if (isLoading) SafariIconType.Stop else SafariIconType.Reload,
                            contentDescription = stringResource(if (isLoading) R.string.cd_stop_loading else R.string.cd_reload),
                            testTag = "address_reload_button",
                            iconSize = 17.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onReloadOrStop,
                        )
                    }
                }
                if (showProgressBar) {
                    Box(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = 16.dp).height(2.dp).clip(CircleShape)
                    ) {
                        Box(Modifier.fillMaxWidth(animatedProgress.coerceIn(0f, 1f)).height(2.dp).background(tokens.accent))
                    }
                }
            }

            MaterialGlassSurface(
                shape = CircleShape,
                themeTint = themeTint,
                glassIntensity = glassIntensity,
                lowPowerMode = lowPowerMode,
                isDragging = isDragging,
                elevation = 8.dp,
                modifier = Modifier.height(50.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpringGlassIconButton(
                        icon = SafariIconType.More,
                        contentDescription = "その他",
                        testTag = "compact_more_button",
                        iconSize = 21.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onShare,
                    )
                }
            }
        }
    } else {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val c = collapseFractionProvider().coerceIn(0f, 1f)
                    scaleX = (1f - 0.10f * c)
                    scaleY = (1f - 0.08f * c)
                    translationY = 18.dp.toPx() * c
                    alpha = (1f - 0.25f * c).coerceIn(0.75f, 1f)
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Address / Search Capsule
            MaterialGlassSurface(
                shape = pillShape,
                themeTint = themeTint,
                glassIntensity = glassIntensity,
                lowPowerMode = lowPowerMode,
                isDragging = isDragging,
                elevation = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .testTag("address_bar_pill")
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onAddressTap,
                    ),
            ) {
                GlassTopHighlight()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isPopupTab) {
                        SpringGlassIconButton(
                            icon = SafariIconType.Close,
                            contentDescription = "認証ウィンドウを閉じる",
                            testTag = "popup_close_button",
                            tint = tokens.destructive,
                            iconSize = 18.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onClosePopup,
                        )
                    } else {
                        SpringGlassIconButton(
                            icon = SafariIconType.Reader,
                            contentDescription = stringResource(R.string.cd_reader),
                            testTag = "address_reader_button",
                            enabled = url != START_PAGE_URL && url != "about:blank",
                            tint = if (renderMode == RenderMode.Reader) tokens.accent else tokens.inkSecondary,
                            iconSize = 18.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onToggleReader,
                        )
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (favicon != null && url != START_PAGE_URL && url != "about:blank") {
                            Image(
                                bitmap = favicon.asImageBitmap(),
                                contentDescription = pageTitle ?: displayHost,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        } else if (isSecure) {
                            SafariGlyph(
                                icon = SafariIconType.Lock,
                                tint = tokens.inkSecondary,
                                size = 13.dp,
                                glassReflection = false,
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        } else if (url == START_PAGE_URL) {
                            SafariGlyph(
                                icon = SafariIconType.Search,
                                tint = tokens.inkSecondary,
                                size = 14.dp,
                                glassReflection = false,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = displayHost,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                            ),
                            color = tokens.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isPopupTab) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(tokens.accent),
                            )
                        } else if (renderMode == RenderMode.LiveWebView && url != START_PAGE_URL) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(tokens.success),
                            )
                        }
                    }

                    SpringGlassIconButton(
                        icon = if (isLoading) SafariIconType.Stop else SafariIconType.Reload,
                        contentDescription = stringResource(
                            if (isLoading) R.string.cd_stop_loading else R.string.cd_reload
                        ),
                        testTag = "address_reload_button",
                        enabled = url != START_PAGE_URL,
                        tint = if (isLoading) tokens.accent else tokens.inkSecondary,
                        iconSize = 18.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onReloadOrStop,
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showProgressBar,
                    enter = fadeIn(tween(90)),
                    exit = fadeOut(tween(240)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.4.dp)
                            .clip(CircleShape)
                            .background(tokens.accent.copy(alpha = 0.14f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedProgress.coerceIn(0.03f, 1f))
                                .height(2.4.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            tokens.accent.copy(alpha = 0.72f),
                                            tokens.accent,
                                        )
                                    )
                                ),
                        )
                    }
                }
            }

            // Action Toolbar Pill (Back / Forward / Share / Bookmarks / Tabs)
            MaterialGlassSurface(
                shape = CircleShape,
                themeTint = themeTint,
                glassIntensity = glassIntensity,
                lowPowerMode = lowPowerMode,
                isDragging = isDragging,
                elevation = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                GlassTopHighlight()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpringGlassIconButton(
                        icon = SafariIconType.Back,
                        contentDescription = stringResource(R.string.cd_back),
                        testTag = "toolbar_back_button",
                        enabled = canGoBack,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onBack,
                    )
                    SpringGlassIconButton(
                        icon = SafariIconType.Forward,
                        contentDescription = stringResource(R.string.cd_forward),
                        testTag = "toolbar_forward_button",
                        enabled = canGoForward,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onForward,
                    )
                    SpringGlassIconButton(
                        icon = SafariIconType.Share,
                        contentDescription = stringResource(R.string.cd_share),
                        testTag = "toolbar_share_button",
                        tint = tokens.accent,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onShare,
                    )
                    SpringGlassIconButton(
                        icon = SafariIconType.Bookmarks,
                        contentDescription = stringResource(R.string.cd_bookmarks),
                        testTag = "toolbar_bookmarks_button",
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onBookmarks,
                    )
                    Box(contentAlignment = Alignment.Center) {
                        SpringGlassIconButton(
                            icon = SafariIconType.Tabs,
                            contentDescription = stringResource(R.string.cd_tabs),
                            testTag = "toolbar_tabs_button",
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onTabs,
                        )
                        
                    }
                }
            }
        }
    }
    }
}

/**
 * Floating Find-on-Page glass pill bar.
 */
@Composable
fun FindOnPageBar(
    query: String,
    matchCount: Int,
    currentIndex: Int,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    LiquidGlassSurface(
        shape = RoundedCornerShape(tokens.pillRadius),
        glassIntensity = glassIntensity,
        lowPowerMode = lowPowerMode,
        elevation = 18.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SafariGlyph(SafariIconType.Search, tint = tokens.inkSecondary, size = 18.dp)
            Box(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                if (query.isEmpty()) {
                    Text(
                        text = "ページ内を検索",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.inkTertiary,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.inkPrimary),
                    cursorBrush = SolidColor(tokens.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNext() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("find_on_page_input"),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    text = if (matchCount == 0) "0/0" else "${currentIndex + 1}/$matchCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (matchCount == 0) tokens.destructive else tokens.inkSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            SpringGlassIconButton(
                icon = SafariIconType.FindUp,
                contentDescription = stringResource(R.string.cd_find_prev),
                testTag = "find_prev_button",
                enabled = matchCount > 0,
                iconSize = 18.dp,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onPrev,
            )
            SpringGlassIconButton(
                icon = SafariIconType.FindDown,
                contentDescription = stringResource(R.string.cd_find_next),
                testTag = "find_next_button",
                enabled = matchCount > 0,
                iconSize = 18.dp,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onNext,
            )
            SpringGlassIconButton(
                icon = SafariIconType.Close,
                contentDescription = "検索を閉じる",
                testTag = "find_close_button",
                iconSize = 17.dp,
                tint = tokens.accent,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onClose,
            )
        }
    }
}


@Composable
fun CompactSafariMenu(
    visible: Boolean,
    isLoading: Boolean,
    canReload: Boolean,
    themeTint: Color,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onFavorite: () -> Unit,
    onBookmark: () -> Unit,
    isBookmarked: Boolean,
    onTabs: () -> Unit,
    onBookmarks: () -> Unit,
    onShare: () -> Unit,
    onReload: () -> Unit,
    onPageOptions: () -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val motion by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, 1f, reducedMotion),
        label = "more_popover",
    )
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (reducedMotion) 0 else 140)),
        exit = fadeOut(tween(if (reducedMotion) 0 else 100)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.12f)).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ))
            MaterialGlassSurface(
                shape = RoundedCornerShape(26.dp),
                themeTint = themeTint,
                elevation = 16.dp,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 16.dp, end = 12.dp, bottom = 76.dp)
                    .widthIn(max = 300.dp)
                    .graphicsLayer {
                        val p = motion.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(1f, 1f)
                        scaleX = 0.90f + 0.10f * p
                        scaleY = scaleX
                        translationY = (1f - p) * 12.dp.toPx()
                    },
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 8.dp)) {
                    if (canReload) {
                        CompactMenuItem(SafariIconType.Share, "共有", onShare)
                        CompactMenuItem(SafariIconType.Pin, "お気に入りに追加", onFavorite)
                        CompactMenuItem(SafariIconType.BookmarkAdd, if (isBookmarked) "ブックマークを削除" else "ブックマークに追加", onBookmark)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(0.5.dp).background(tokens.divider))
                    }
                    CompactMenuItem(SafariIconType.Plus, "新規タブ", onNewTab)
                    CompactMenuItem(SafariIconType.PrivateMode, "新規プライベートタブ", onNewPrivateTab)
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(0.5.dp).background(tokens.divider))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).clickable(onClick = onBookmarks).padding(6.dp)) {
                            SafariGlyph(SafariIconType.Bookmarks, tint = tokens.inkPrimary, size = 21.dp, glassReflection = false)
                            Text("ブックマーク", style = MaterialTheme.typography.labelSmall, color = tokens.inkPrimary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).clickable(onClick = onTabs).padding(6.dp)) {
                            SafariGlyph(SafariIconType.Tabs, tint = tokens.inkPrimary, size = 21.dp, glassReflection = false)
                            Text("すべてのタブ", style = MaterialTheme.typography.labelSmall, color = tokens.inkPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMenuItem(icon: SafariIconType, label: String, action: () -> Unit) {
    val tokens = LocalSafariTokens.current
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(15.dp))
            .clickable(onClick = action).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tokens.inkPrimary,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(12.dp))
        SafariGlyph(icon, tint = tokens.inkPrimary, size = 20.dp, glassReflection = false)
    }
}
