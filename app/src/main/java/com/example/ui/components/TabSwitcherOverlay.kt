package com.example.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.BrowserTab
import com.example.data.START_PAGE_URL
import com.example.data.TabGroup
import com.example.data.TabSnapshotCache
import com.example.data.TabSwitcherLayout
import com.example.data.extractHost
import com.example.motion.SafariPhysics
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.icons.SpringGlassIconButton
import com.example.ui.theme.LocalSafariTokens
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Safari-style Tab Switcher supporting Grid & Stack layouts, authentic per-tab WebView snapshots
 * from TabSnapshotCache, horizontal swipe-to-dismiss, tab group switching, and Liquid Glass dock.
 */
@Composable
fun TabSwitcherOverlay(
    tabs: List<BrowserTab>,
    activeTabId: String,
    activeGroup: TabGroup,
    layout: TabSwitcherLayout,
    favicons: Map<String, Bitmap>,
    snapshotCache: TabSnapshotCache,
    snapshotRevision: Long,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onSelectGroup: (TabGroup) -> Unit,
    onToggleLayout: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    var anyCardDragging by remember { mutableStateOf(false) }
    val gridBackdrop = rememberLayerBackdrop()

    BackHandler(onBack = onDismiss)

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val appear by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
        label = "tab_switcher_appear",
    )

    val bgBrush = if (activeGroup.isPrivate) {
        Brush.verticalGradient(
            listOf(tokens.privateCanvas, Color(0xFF0A0A0C))
        )
    } else {
        Brush.verticalGradient(
            listOf(
                tokens.canvas.copy(alpha = 0.96f),
                tokens.canvas.copy(alpha = 0.99f),
            )
        )
    }

    val primaryInk = if (activeGroup.isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary
    val secondaryInk = if (activeGroup.isPrivate) Color(0xFFAEAEB6) else tokens.inkSecondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .graphicsLayer {
                alpha = appear.coerceIn(0f, 1f)
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            // Header: Title + Grid/Stack Layout Toggle + Group Segmented Pill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = tokens.screenHorizontalPadding, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "${activeGroup.displayName} (${tabs.size})",
                            style = MaterialTheme.typography.headlineMedium,
                            color = primaryInk,
                        )
                        Text(
                            text = "",
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryInk,
                        )
                    }

                    // Grid / Stack layout switch icon button (48dp touch target)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (activeGroup.isPrivate) tokens.privateSurface else tokens.surfaceSecondary)
                            .border(0.7.dp, tokens.divider, CircleShape),
                    ) {
                        SpringGlassIconButton(
                            icon = if (layout == TabSwitcherLayout.Grid) SafariIconType.Stack else SafariIconType.Grid,
                            contentDescription = if (layout == TabSwitcherLayout.Grid) "スタック表示に切替" else "グリッド表示に切替",
                            testTag = "tab_layout_toggle",
                            tint = primaryInk,
                            iconSize = 19.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onToggleLayout,
                        )
                    }
                }


            }

            // Tab cards region captured as backdrop source for floating dock & group pill
            if (layout == TabSwitcherLayout.Grid) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(
                        start = tokens.screenHorizontalPadding,
                        end = tokens.screenHorizontalPadding,
                        top = 8.dp,
                        bottom = 112.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .layerBackdrop(gridBackdrop),
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        SwipeableTabCard(
                            tab = tab,
                            isActive = tab.id == activeTabId,
                            isStackMode = false,
                            favicon = favicons[extractHost(tab.currentUrl)],
                            snapshotCache = snapshotCache,
                            snapshotRevision = snapshotRevision,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onDraggingChange = { dragging -> anyCardDragging = dragging },
                            onSelect = { onSelectTab(tab.id) },
                            onClose = { onCloseTab(tab.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = 12.dp,
                        bottom = 128.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy((-88).dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .layerBackdrop(gridBackdrop),
                ) {
                    itemsIndexed(tabs, key = { _, tab -> tab.id }) { index, tab ->
                        SwipeableTabCard(
                            tab = tab,
                            isActive = tab.id == activeTabId,
                            isStackMode = true,
                            favicon = favicons[extractHost(tab.currentUrl)],
                            snapshotCache = snapshotCache,
                            snapshotRevision = snapshotRevision,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onDraggingChange = { dragging -> anyCardDragging = dragging },
                            onSelect = { onSelectTab(tab.id) },
                            onClose = { onCloseTab(tab.id) },
                            modifier = Modifier
                                .zIndex(if (tab.id == activeTabId) tabs.size + 1f else index.toFloat())
                                .graphicsLayer {
                                    rotationX = if (reducedMotion) 0f else -10f
                                    cameraDistance = 14f * density
                                },
                        )
                    }
                }
            }
        }

        // Subtle bottom fade behind floating action dock
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(104.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            if (activeGroup.isPrivate) Color(0xCC0A0A0C) else tokens.edgeFadeBottom,
                        )
                    )
                ),
        )

        // Floating Bottom Action Dock
        LiquidGlassSurface(
            shape = CircleShape,
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            isDragging = anyCardDragging,
            backdropOverride = gridBackdrop,
            elevation = 16.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .fillMaxWidth()
                .height(58.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpringGlassIconButton(
                    icon = SafariIconType.Plus,
                    contentDescription = stringResource(R.string.cd_new_tab),
                    testTag = "switcher_new_tab_button",
                    tint = primaryInk,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onAddTab,
                )

                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TabGroup.entries.forEach { group ->
                        val selected = group == activeGroup
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(CircleShape)
                                .background(if (selected) tokens.inkPrimary.copy(alpha = 0.13f) else Color.Transparent)
                                .clickable { onSelectGroup(group) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when {
                                    group.isPrivate -> "Private"
                                    selected -> "${tabs.size} タブ"
                                    else -> if (group == TabGroup.Personal) "個人" else "仕事"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) primaryInk else secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                SpringGlassIconButton(
                    icon = SafariIconType.Check,
                    contentDescription = stringResource(R.string.action_done),
                    testTag = "switcher_done_button",
                    tint = tokens.accent,
                    iconSize = 20.dp,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun SwipeableTabCard(
    tab: BrowserTab,
    isActive: Boolean,
    isStackMode: Boolean,
    favicon: Bitmap?,
    snapshotCache: TabSnapshotCache,
    snapshotRevision: Long,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onDraggingChange: (Boolean) -> Unit,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val offsetX = remember { Animatable(0f) }
    var cardWidthPx by remember { mutableFloatStateOf(with(density) { 170.dp.toPx() }) }
    var entered by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { entered = true }

    val scaleEnter by animateFloatAsState(
        targetValue = if (entered) 1f else if (isActive) 1.12f else 0.90f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
        label = "tab_card_enter",
    )

    val title = remember(tab.currentUrl, tab.pageTitle) {
        when {
            tab.currentUrl == START_PAGE_URL -> "スタートページ"
            !tab.pageTitle.isNullOrBlank() -> tab.pageTitle
            else -> extractHost(tab.currentUrl)
        }
    }

    val snapshot = remember(tab.id, tab.currentUrl, snapshotRevision) {
        snapshotCache.getFor(tab.id, tab.currentUrl)
    }

    val shape = RoundedCornerShape(tokens.cardRadius)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size ->
                if (size.width > 0) cardWidthPx = size.width.toFloat()
            }
            .graphicsLayer {
                translationX = offsetX.value
                val dismissProgress = (abs(offsetX.value) / cardWidthPx).coerceIn(0f, 1f)
                alpha = 1f - dismissProgress * 0.72f
                rotationZ = (offsetX.value / cardWidthPx) * 6f
                scaleX = scaleEnter * (1f - dismissProgress * 0.06f)
                scaleY = scaleEnter * (1f - dismissProgress * 0.06f)
            }
            .pointerInput(tab.id) {
                val tracker = VelocityTracker()
                var dragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        dragX = 0f
                        onDraggingChange(true)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragX += dragAmount
                        val target = dragX
                        scope.launch { offsetX.snapTo(target) }
                    },
                    onDragEnd = {
                        onDraggingChange(false)
                        val vx = tracker.calculateVelocity().x
                        val threshold = cardWidthPx * SafariPhysics.TAB_DISMISS_DISTANCE_FRACTION
                        val shouldDismiss = abs(dragX) > threshold || (abs(dragX) > cardWidthPx * 0.08f && abs(vx) > SafariPhysics.TAB_DISMISS_VELOCITY_PX)
                        scope.launch {
                            if (shouldDismiss) {
                                val target = if (dragX > 0f) cardWidthPx * 2.2f else -cardWidthPx * 2.2f
                                offsetX.animateTo(
                                    targetValue = target,
                                    animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
                                    initialVelocity = vx,
                                )
                                onClose()
                            } else {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
                                    initialVelocity = vx,
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        onDraggingChange(false)
                        scope.launch {
                            offsetX.animateTo(
                                0f,
                                SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
                            )
                        }
                    },
                )
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isStackMode) Modifier.height(220.dp)
                    else Modifier.aspectRatio(0.76f)
                )
                .shadow(
                    elevation = if (isActive) 18.dp else 8.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (tokens.isDark) 0.45f else 0.20f),
                    spotColor = Color.Black.copy(alpha = if (tokens.isDark) 0.45f else 0.20f),
                )
                .clip(shape)
                .border(
                    width = if (isActive) 2.2.dp else 0.8.dp,
                    color = if (isActive) tokens.accent else tokens.rimTop.copy(alpha = 0.45f),
                    shape = shape,
                )
                .testTag("tab_card_${tab.id}")
                .clickable(onClick = onSelect),
        ) {
            PagePreviewCardContent(
                url = tab.currentUrl,
                isPrivate = tab.group.isPrivate,
                snapshot = snapshot,
                titleOverride = tab.pageTitle,
                favicon = favicon,
            )

            // Stack mode title badge along top edge for readability when overlapping
            if (isStackMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(
                            if (tab.group.isPrivate) tokens.privateSurface.copy(alpha = 0.94f)
                            else tokens.surface.copy(alpha = 0.94f)
                        )
                        .padding(start = 14.dp, end = 52.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                        color = if (tab.group.isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Close button (top-end) keeping 48dp touch area via SpringGlassIconButton
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.52f)),
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Close,
                    contentDescription = stringResource(R.string.cd_close_tab),
                    testTag = "close_tab_${tab.id}",
                    tint = Color.White,
                    iconSize = 14.dp,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onClose,
                )
            }
        }

        if (!isStackMode) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                color = if (tab.group.isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
