package com.example.ui

import com.example.engine.GpuBackdropMetrics
import com.example.engine.WpeSurfaceSampler
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.webkit.PermissionRequest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.BarLayoutMode
import com.example.data.TabGroup
import com.example.data.BookmarkEntry
import com.example.data.FavoriteTile
import com.example.data.PendingSitePermission
import com.example.data.RenderMode
import com.example.data.START_PAGE_URL
import com.example.data.TabSnapshot
import com.example.data.TabSnapshotCache
import com.example.data.extractHost
import com.example.motion.SafariPhysics
import com.example.motion.rememberSystemReducedMotion
import com.example.ui.components.CompactSafariMenu
import com.example.ui.components.AddressBarSearchOverlay
import com.example.ui.components.BookmarksHistorySheet
import com.example.ui.components.BrowserPageViewport
import com.example.ui.components.FindOnPageBar
import com.example.ui.components.FloatingAddressBar
import com.example.ui.components.FloatingBottomToolbar
import com.example.ui.components.KeyboardAccessoryBar
import com.example.ui.components.LinkEditorDialog
import com.example.ui.components.LocalGlassIntensity
import com.example.ui.components.LocalLayerBackdrop
import com.example.ui.components.LocalLensShaderEnabled
import com.example.ui.components.LocalLowPowerMode
import com.example.ui.components.MaterialGlassSurface
import com.example.ui.components.rememberDevicePowerSaveMode
import com.example.ui.components.PagePreviewCardContent
import com.example.ui.components.SafariBottomDock
import com.example.ui.components.SafariDateTimePickerSheet
import com.example.ui.components.SharePageMenuSheet
import com.example.ui.components.SitePermissionDialog
import com.example.ui.components.TabSwitcherOverlay
import com.example.ui.theme.LocalSafariTokens
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

private sealed interface EditorDialogState {
    data object AddFavorite : EditorDialogState
    data class EditFavorite(val tile: FavoriteTile) : EditorDialogState
    data class AddBookmark(val isReadingList: Boolean) : EditorDialogState
    data class EditBookmark(val entry: BookmarkEntry) : EditorDialogState
}

@Composable
fun SafariBrowserScreen(
    viewModel: BrowserViewModel,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val favicons by viewModel.favicons.collectAsStateWithLifecycle()
    val snapshotRevision by viewModel.snapshotCache.revision.collectAsStateWithLifecycle()
    val pendingPermission by viewModel.pendingSitePermission.collectAsStateWithLifecycle()
    val focusedWebInput by viewModel.focusedWebInput.collectAsStateWithLifecycle()
    val dateTimePickerRequest by viewModel.dateTimePickerRequest.collectAsStateWithLifecycle()

    val tokens = LocalSafariTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var editorDialog by remember { mutableStateOf<EditorDialogState?>(null) }
    var compactMoreOpen by remember { mutableStateOf(false) }

    val systemReduced = rememberSystemReducedMotion()
    val reducedMotion = systemReduced || state.motionDebug.reducedMotionOverride
    val stiffnessScale = state.motionDebug.stiffnessScale
    val glassIntensity = state.motionDebug.glassIntensity
    val lowPowerMode = state.motionDebug.lowPowerMode
    val lensEnabled = state.motionDebug.lensEnabled

    // Shared Kyant0/AndroidLiquidGlass background capture layer
    val pageBackdrop = rememberLayerBackdrop()

    val activeTab = state.activeTab
    val currentUrl = activeTab.currentUrl
    val activeEpoch = state.webViewEpoch
    val livePage = activeTab.renderMode == RenderMode.LiveWebView && currentUrl != START_PAGE_URL
    val themeTint = state.themeColorFor(currentUrl, tokens.canvas)
    val glassRefresh = remember(activeTab.id, currentUrl, activeEpoch) {
        MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    val glassPowerSave = rememberDevicePowerSaveMode()
    val refreshGlass = livePage && !lowPowerMode &&
        glassIntensity > 0.05f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val initialGlassSnapshot = remember(activeTab.id, currentUrl, snapshotRevision) {
        if (livePage) viewModel.snapshotCache.getFor(activeTab.id, currentUrl) else null
    }

    val sitePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val allGranted = results.isNotEmpty() && results.values.all { it }
        viewModel.resolveSitePermission(grant = allGranted)
    }

    val hasOverlayOpen = compactMoreOpen || state.isTabSwitcherOpen ||
        state.isAddressBarExpanded ||
        state.isShareSheetOpen ||
        state.isBookmarksSheetOpen ||
        state.isFindBarOpen ||
        dateTimePickerRequest != null ||
        editorDialog != null

    BackHandler(enabled = !hasOverlayOpen && activeTab.canGoBack) {
        viewModel.goBack()
    }

    BackHandler(enabled = compactMoreOpen) { compactMoreOpen = false }
    LaunchedEffect(activeTab.id, state.barLayoutMode, state.isTabSwitcherOpen, state.isAddressBarExpanded) {
        compactMoreOpen = false
    }

    val scrollState = rememberScrollState(initial = 0)
    LaunchedEffect(activeTab.id, currentUrl) {
        scrollState.scrollTo(0)
    }

    // Zero-recomposition scroll collapse Animatable (read inside graphicsLayer lambdas only)
    val collapseAnim = remember { Animatable(0f) }
    var isDockCompact by remember { mutableStateOf(false) }

    val hideDeltaPx = with(density) { SafariPhysics.SCROLL_HIDE_DELTA_DP.dp.toPx() }
    val showDeltaPx = with(density) { SafariPhysics.SCROLL_SHOW_DELTA_DP.dp.toPx() }
    val topExpandZonePx = with(density) { SafariPhysics.SCROLL_EXPAND_TOP_ZONE_DP.dp.toPx() }

    val scrollTrackerState = remember {
        object {
            var accumulated = 0f
            var lastToggleTimeMs = 0L
        }
    }

    val handleScrollDelta: (scrollY: Int, deltaY: Int) -> Unit = remember(
        stiffnessScale,
        reducedMotion,
        hideDeltaPx,
        showDeltaPx,
        topExpandZonePx,
    ) {
        { scrollY, deltaY ->
            val now = SystemClock.uptimeMillis()
            if (scrollY <= topExpandZonePx) {
                scrollTrackerState.accumulated = 0f
                if (isDockCompact) {
                    isDockCompact = false
                    scrollTrackerState.lastToggleTimeMs = now
                    scope.launch {
                        collapseAnim.animateTo(
                            0f,
                            SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                        )
                    }
                }
            } else {
                if ((deltaY > 0 && scrollTrackerState.accumulated < 0f) ||
                    (deltaY < 0 && scrollTrackerState.accumulated > 0f)
                ) {
                    scrollTrackerState.accumulated = 0f
                }
                scrollTrackerState.accumulated += deltaY.toFloat()

                val cooldownElapsed = (now - scrollTrackerState.lastToggleTimeMs) >= SafariPhysics.SCROLL_TOGGLE_COOLDOWN_MS
                if (cooldownElapsed && !isDockCompact && scrollTrackerState.accumulated > hideDeltaPx) {
                    isDockCompact = true
                    scrollTrackerState.accumulated = 0f
                    scrollTrackerState.lastToggleTimeMs = now
                    scope.launch {
                        collapseAnim.animateTo(
                            1f,
                            SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                        )
                    }
                } else if (cooldownElapsed && isDockCompact && scrollTrackerState.accumulated < -showDeltaPx) {
                    isDockCompact = false
                    scrollTrackerState.accumulated = 0f
                    scrollTrackerState.lastToggleTimeMs = now
                    scope.launch {
                        collapseAnim.animateTo(
                            0f,
                            SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(activeTab.id, currentUrl, stiffnessScale, reducedMotion) {
        scrollTrackerState.lastToggleTimeMs = SystemClock.uptimeMillis()
        scrollTrackerState.accumulated = 0f
        isDockCompact = false
        collapseAnim.animateTo(
            0f,
            SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
        )
        var lastScroll = scrollState.value
        snapshotFlow { scrollState.value }
            .distinctUntilChanged()
            .collect { current ->
                val delta = current - lastScroll
                lastScroll = current
                handleScrollDelta(current, delta)
            }
    }

    val swipeOffsetX = remember { Animatable(0f) }
    var isHorizontalDragging by remember { mutableStateOf(false) }

    val switcherScale by animateFloatAsState(
        targetValue = if (state.isTabSwitcherOpen) 0.86f else 1f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
        label = "viewport_switcher_scale",
    )
    val switcherCorner by animateFloatAsState(
        targetValue = if (state.isTabSwitcherOpen) 28f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher, stiffnessScale, reducedMotion),
        label = "viewport_switcher_corner",
    )

    val topSafeInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
    val statusBarTop = topSafeInsets.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barMode = state.barLayoutMode
    val topContentClearance = when (barMode) {
        BarLayoutMode.Top -> statusBarTop + 66.dp
        else -> statusBarTop
    }
    // Single source of truth for bottom safe clearance across Bottom / Top / Compact modes
    val activeDockHeightDp = when {
        isDockCompact && barMode == BarLayoutMode.Top -> 0f
        isDockCompact -> SafariPhysics.BOTTOM_DOCK_COMPACT_HEIGHT_DP
        barMode == BarLayoutMode.Compact -> 54f
        barMode == BarLayoutMode.Top -> 58f
        else -> SafariPhysics.BOTTOM_DOCK_EXPANDED_HEIGHT_DP
    }
    val bottomChromeClearance = navBarBottom + (activeDockHeightDp + SafariPhysics.BOTTOM_DOCK_OUTER_PADDING_DP * 2f + 12f).dp
    // Stable CSS clearance: do not change page layout every time the floating bar collapses.
    val expandedDockHeight = when (barMode) {
        BarLayoutMode.Compact -> 54f
        BarLayoutMode.Top -> 58f
        BarLayoutMode.Bottom -> SafariPhysics.BOTTOM_DOCK_EXPANDED_HEIGHT_DP
    }
    val bottomWebSafeAreaDp = (navBarBottom.value + expandedDockHeight + SafariPhysics.BOTTOM_DOCK_OUTER_PADDING_DP * 2f + 18f).toInt()
    val rootCanvas = if (activeTab.group.isPrivate) tokens.privateCanvas else tokens.canvas

    CompositionLocalProvider(
        LocalLayerBackdrop provides pageBackdrop,
        LocalLensShaderEnabled provides lensEnabled,
        LocalGlassIntensity provides glassIntensity,
        LocalLowPowerMode provides lowPowerMode,
    ) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(rootCanvas),
        ) {
            val viewportWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(320f)

            // Real Kyant backdrop from a Compose-only proxy, behind the opaque native WebView.
            // The native AndroidView must never become a child of the capture layer.
            if (livePage) {
                LivePageGlassBackdrop(
                    viewModel = viewModel,
                    tabId = activeTab.id,
                    url = currentUrl,
                    epoch = activeEpoch,
                    backdrop = pageBackdrop,
                    initialSnapshot = initialGlassSnapshot,
                    themeTint = themeTint,
                    refresh = glassRefresh,
                    captureEnabled = refreshGlass,
                    capturePaused = state.isLoading || hasOverlayOpen || focusedWebInput != null || pendingPermission != null || state.toastMessage != null || state.developerPanelVisible,
                    powerSave = glassPowerSave,
                    topGuardPx = with(density) { topContentClearance.roundToPx() },
                    bottomGuardPx = with(density) { (navBarBottom + (expandedDockHeight + SafariPhysics.BOTTOM_DOCK_OUTER_PADDING_DP * 2f + 20f).dp).roundToPx() },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (livePage) Modifier else Modifier.layerBackdrop(pageBackdrop)),
            ) {
                if (!livePage && (isHorizontalDragging || abs(swipeOffsetX.value) > 1f)) {
                    val targetUrl = if (swipeOffsetX.value > 0f) activeTab.previousUrl else activeTab.nextUrl
                    if (targetUrl != null) {
                        val dragProgress = (abs(swipeOffsetX.value) / viewportWidthPx).coerceIn(0f, 1f)
                        val previewSnapshot = remember(activeTab.id, targetUrl, snapshotRevision) {
                            viewModel.snapshotCache.getFor(activeTab.id, targetUrl)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = if (swipeOffsetX.value > 0f) {
                                        -viewportWidthPx * 0.24f * (1f - dragProgress)
                                    } else {
                                        viewportWidthPx * 0.24f * (1f - dragProgress)
                                    }
                                    alpha = 0.72f + 0.28f * dragProgress
                                    scaleX = 0.96f + 0.04f * dragProgress
                                    scaleY = 0.96f + 0.04f * dragProgress
                                },
                        ) {
                            PagePreviewCardContent(
                                url = targetUrl,
                                isPrivate = activeTab.group.isPrivate,
                                snapshot = previewSnapshot,
                                favicon = favicons[extractHost(targetUrl)],
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.24f * (1f - dragProgress))),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (livePage) Modifier else Modifier.graphicsLayer {
                            scaleX = switcherScale.coerceIn(0.86f, 1f)
                            scaleY = switcherScale.coerceIn(0.86f, 1f)
                            translationX = swipeOffsetX.value
                            val corner = SafariPhysics.safeCornerRadius(switcherCorner)
                            shape = RoundedCornerShape(corner.dp)
                            clip = corner > 0.5f
                        })
                        .then(
                            if (!livePage && abs(swipeOffsetX.value) > 2f) {
                                Modifier.shadow(22.dp, RoundedCornerShape(18.dp))
                            } else Modifier
                        )
                        .pointerInput(activeTab.id, activeTab.historyIndex, activeTab.renderMode, currentUrl, state.isTabSwitcherOpen) {
                            if (state.isTabSwitcherOpen || (activeTab.renderMode == RenderMode.LiveWebView && currentUrl != START_PAGE_URL)) {
                                return@pointerInput
                            }
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                    isHorizontalDragging = true
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += dragAmount
                                    val raw = dragX
                                    val clamped = when {
                                        raw > 0f && !activeTab.canGoBack -> SafariPhysics.rubberBand(raw, viewportWidthPx * 0.4f)
                                        raw < 0f && !activeTab.canGoForward -> SafariPhysics.rubberBand(raw, viewportWidthPx * 0.4f)
                                        else -> raw
                                    }
                                    scope.launch { swipeOffsetX.snapTo(clamped) }
                                },
                                onDragEnd = {
                                    isHorizontalDragging = false
                                    val vx = tracker.calculateVelocity().x
                                    val dx = dragX
                                    val commitThreshold = viewportWidthPx * SafariPhysics.SWIPE_COMMIT_DISTANCE_FRACTION

                                    val commitBack = activeTab.canGoBack &&
                                        (dx > commitThreshold || (vx > SafariPhysics.SWIPE_COMMIT_VELOCITY_PX && dx > 36f))
                                    val commitForward = activeTab.canGoForward &&
                                        (dx < -commitThreshold || (vx < -SafariPhysics.SWIPE_COMMIT_VELOCITY_PX && dx < -36f))

                                    scope.launch {
                                        when {
                                            commitBack -> {
                                                swipeOffsetX.animateTo(
                                                    viewportWidthPx,
                                                    SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                                    initialVelocity = vx,
                                                )
                                                viewModel.goBack()
                                                swipeOffsetX.snapTo(0f)
                                            }
                                            commitForward -> {
                                                swipeOffsetX.animateTo(
                                                    -viewportWidthPx,
                                                    SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                                    initialVelocity = vx,
                                                )
                                                viewModel.goForward()
                                                swipeOffsetX.snapTo(0f)
                                            }
                                            else -> {
                                                swipeOffsetX.animateTo(
                                                    0f,
                                                    SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                                    initialVelocity = vx,
                                                )
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    isHorizontalDragging = false
                                    scope.launch {
                                        swipeOffsetX.animateTo(
                                            0f,
                                            SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                        )
                                    }
                                },
                            )
                        },
                ) {
                    BrowserPageViewport(
                        tabId = activeTab.id,
                        url = currentUrl,
                        webViewEpoch = activeEpoch,
                        renderMode = activeTab.renderMode,
                        isPrivate = activeTab.group.isPrivate,
                        fallbackReason = activeTab.fallbackReason,
                        favorites = state.favorites,
                        bookmarks = state.bookmarks,
                        historyLog = state.historyLog,
                        privacyStats = state.privacyStats,
                        scrollState = scrollState,
                        findQuery = state.findQuery,
                        topPadding = topContentClearance,
                        bottomPadding = bottomChromeClearance,
                        webViewController = viewModel.webViewController,
                        onOpenUrl = viewModel::navigateTo,
                        onFocusSearch = { viewModel.setAddressBarExpanded(true) },
                        onAddFavoriteClick = { editorDialog = EditorDialogState.AddFavorite },
                        onEditFavoriteClick = { tile -> editorDialog = EditorDialogState.EditFavorite(tile) },
                        onRemoveFavorite = viewModel::removeFavorite,
                        onMoveFavorite = viewModel::moveFavorite,
                        onRetryLiveWebView = viewModel::retryLiveWebView,
                        onExternalProgress = viewModel::updateExternalLoadProgress,
                        onWebPageStarted = viewModel::onWebPageStarted,
                        onWebPageFinished = viewModel::onWebPageFinished,
                        onWebTitleReceived = viewModel::onWebTitleReceived,
                        onWebError = viewModel::onWebError,
                        onOpenExternalIntent = viewModel::openExternalIntent,
                        onWebScrollChanged = { y, delta ->
                            handleScrollDelta(y, delta)
                            if (delta != 0 && refreshGlass) glassRefresh.tryEmit(Unit)
                        },

                    )
                }
            } // end layerBackdrop

            // A single subtle edge treatment: only where the dock overlays content.
            if (!state.isTabSwitcherOpen && !state.isAddressBarExpanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(navBarBottom + (if (isDockCompact) 44.dp else if (barMode == BarLayoutMode.Bottom) 108.dp else 66.dp))
                        .background(
                            Brush.verticalGradient(listOf(
                                Color.Transparent,
                                rootCanvas.copy(alpha = 0.22f),
                            ))
                        ),
                )
            }

            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(statusBarTop).background(rootCanvas)
            )
            // Status bar tap zone to instantly expand compacted dock & scroll back to top
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(statusBarTop)
                    .align(Alignment.TopCenter)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        isDockCompact = false
                        scope.launch {
                            collapseAnim.animateTo(
                                0f,
                                SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                            )
                            if (currentUrl == START_PAGE_URL || activeTab.renderMode == RenderMode.Reader) {
                                scrollState.animateScrollTo(0)
                            } else {
                                viewModel.webViewController.scrollToTop()
                            }
                        }
                    },
            )

            // Top Address Bar for `BarLayoutMode.Top` (`Tabs Top Light/Dark.png` + `URL Top Scroll Light/Dark.png`)
            if (!state.isTabSwitcherOpen && !state.isAddressBarExpanded && barMode == BarLayoutMode.Top) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .wrapContentSize()
                        .widthIn(max = 520.dp)
                        .windowInsetsPadding(topSafeInsets)
                        .padding(horizontal = tokens.screenHorizontalPadding, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FloatingAddressBar(
                        url = currentUrl,
                        pageTitle = activeTab.pageTitle,
                        favicon = favicons[extractHost(currentUrl)],
                        renderMode = activeTab.renderMode,
                        isLoading = state.isLoading,
                        loadProgress = state.loadProgress,
                        showProgressBar = state.showProgressBar,
                        themeTint = themeTint,
                        glassIntensity = glassIntensity,
                        lowPowerMode = lowPowerMode,
                        isDragging = isHorizontalDragging,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        collapseFractionProvider = { collapseAnim.value },
                        onAddressTap = {
                            if (isDockCompact) {
                                isDockCompact = false
                                scope.launch {
                                    collapseAnim.animateTo(
                                        0f,
                                        SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                                    )
                                }
                            } else {
                                viewModel.setAddressBarExpanded(true)
                            }
                        },
                        onReloadOrStop = viewModel::reloadOrStop,
                        onToggleReader = {
                            val next = if (activeTab.renderMode == RenderMode.Reader) RenderMode.LiveWebView else RenderMode.Reader
                            viewModel.setRenderMode(next)
                        },
                    )
                }
            }

            // Bottom Floating Safari Dock + Keyboard Accessory Bar + Find-on-Page
            if (!state.isTabSwitcherOpen && !state.isAddressBarExpanded) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .wrapContentSize()
                        .widthIn(max = 520.dp)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(
                            horizontal = tokens.screenHorizontalPadding,
                            vertical = SafariPhysics.BOTTOM_DOCK_OUTER_PADDING_DP.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = focusedWebInput != null && dateTimePickerRequest == null,
                        enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn() + slideInVertically { it / 2 },
                        exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut() + slideOutVertically { it / 2 },
                    ) {
                        focusedWebInput?.let { input ->
                            KeyboardAccessoryBar(
                                focusedInput = input,
                                stiffnessScale = stiffnessScale,
                                reducedMotion = reducedMotion,
                                onPrevField = { viewModel.webViewController.moveFormFocus(-1) },
                                onNextField = { viewModel.webViewController.moveFormFocus(1) },
                                onInsertKey = { key -> viewModel.webViewController.insertTextIntoActiveField(key) },
                                onDone = {
                                    viewModel.webViewController.blurActiveFormField()
                                    viewModel.onWebInputBlurred()
                                },
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = state.isFindBarOpen,
                        enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn() + slideInVertically { it / 2 },
                        exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut() + slideOutVertically { it / 2 },
                    ) {
                        FindOnPageBar(
                            query = state.findQuery,
                            matchCount = state.findMatchCount,
                            currentIndex = state.findMatchIndex,
                            glassIntensity = glassIntensity,
                            lowPowerMode = lowPowerMode,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onQueryChange = viewModel::updateFindQuery,
                            onPrev = { viewModel.stepFindMatch(-1) },
                            onNext = { viewModel.stepFindMatch(1) },
                            onClose = { viewModel.setFindBarOpen(false) },
                        )
                    }

                    if (focusedWebInput == null) {
                        if (barMode == BarLayoutMode.Top) {
                            FloatingBottomToolbar(
                                canGoBack = activeTab.canGoBack,
                                canGoForward = activeTab.canGoForward,
                                tabCount = state.groupTabs.size,
                                themeTint = themeTint,
                                glassIntensity = glassIntensity,
                                lowPowerMode = lowPowerMode,
                                isDragging = isHorizontalDragging,
                                stiffnessScale = stiffnessScale,
                                reducedMotion = reducedMotion,
                                collapseFractionProvider = { collapseAnim.value },
                                onBack = viewModel::goBack,
                                onForward = viewModel::goForward,
                                onShare = { viewModel.setShareSheetOpen(true) },
                                onBookmarks = { viewModel.setBookmarksSheetOpen(true) },
                                onTabs = { viewModel.setTabSwitcherOpen(true) },
                            )
                        } else {
                            SafariBottomDock(
                                url = currentUrl,
                                pageTitle = activeTab.pageTitle,
                                favicon = favicons[extractHost(currentUrl)],
                                renderMode = activeTab.renderMode,
                                barLayoutMode = barMode,
                                isPopupTab = activeTab.isPopup,
                                isLoading = state.isLoading,
                                loadProgress = state.loadProgress,
                                showProgressBar = state.showProgressBar,
                                canGoBack = activeTab.canGoBack,
                                canGoForward = activeTab.canGoForward,
                                tabCount = state.groupTabs.size,
                                themeTint = themeTint,
                                glassIntensity = glassIntensity,
                                lowPowerMode = lowPowerMode,
                                isDragging = isHorizontalDragging,
                                stiffnessScale = stiffnessScale,
                                reducedMotion = reducedMotion,
                                isCompact = isDockCompact,
                                collapseFractionProvider = { collapseAnim.value },
                                onAddressTap = {
                                    if (isDockCompact) {
                                        isDockCompact = false
                                        scope.launch {
                                            collapseAnim.animateTo(
                                                0f,
                                                SafariPhysics.floatSpec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion),
                                            )
                                        }
                                    } else {
                                        viewModel.setAddressBarExpanded(true)
                                    }
                                },
                                onReloadOrStop = viewModel::reloadOrStop,
                                onToggleReader = {
                                    val next = if (activeTab.renderMode == RenderMode.Reader) {
                                        RenderMode.LiveWebView
                                    } else {
                                        RenderMode.Reader
                                    }
                                    viewModel.setRenderMode(next)
                                },
                                onClosePopup = {
                                    viewModel.closePopupTab(activeTab.id)
                                },
                                onBack = viewModel::goBack,
                                onForward = viewModel::goForward,
                                onShare = { if (barMode == BarLayoutMode.Compact) compactMoreOpen = true else viewModel.setShareSheetOpen(true) },
                                onBookmarks = { viewModel.setBookmarksSheetOpen(true) },
                                onTabs = { viewModel.setTabSwitcherOpen(true) },
                                onPageMenu = { viewModel.setShareSheetOpen(true) },
                                onStepTab = { step ->
                                    val groupTabs = viewModel.uiState.value.groupTabs
                                    val index = groupTabs.indexOfFirst { it.id == viewModel.uiState.value.activeTab.id }
                                    groupTabs.getOrNull(index + step)?.let { viewModel.selectTab(it.id) }
                                },
                            )
                        }
                    }
                }
            }

            // Transient glass Toast banner cleanly anchored near top safe area
            AnimatedVisibility(
                visible = state.toastMessage != null,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(topSafeInsets)
                    .padding(top = 12.dp),
            ) {
                state.toastMessage?.let { msg ->
                    MaterialGlassSurface(
                        shape = CircleShape,
                        glassIntensity = glassIntensity,
                        lowPowerMode = lowPowerMode,
                        elevation = 12.dp,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = tokens.inkPrimary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            // The compact More menu is a sibling of the backdrop capture, not a separate Window.
            CompactSafariMenu(
                visible = compactMoreOpen,
                isLoading = state.isLoading,
                canReload = currentUrl != START_PAGE_URL,
                themeTint = themeTint,
                reducedMotion = reducedMotion,
                onDismiss = { compactMoreOpen = false },
                onNewTab = { compactMoreOpen = false; viewModel.addNewTab(openImmediately = true) },
                onTabs = { compactMoreOpen = false; viewModel.setTabSwitcherOpen(true) },
                onFavorite = { compactMoreOpen = false; viewModel.pinCurrentPageToFavorites() },
                onBookmark = { compactMoreOpen = false; viewModel.toggleBookmark() },
                isBookmarked = state.isBookmarked(currentUrl),
                onNewPrivateTab = {
                    compactMoreOpen = false
                    val hadPrivate = viewModel.uiState.value.tabs.any { it.group == TabGroup.Private }
                    viewModel.switchTabGroup(TabGroup.Private)
                    if (hadPrivate) viewModel.addNewTab(openImmediately = true)
                },
                onBookmarks = { compactMoreOpen = false; viewModel.setBookmarksSheetOpen(true) },
                onShare = {
                    compactMoreOpen = false
                    if (currentUrl != START_PAGE_URL) {
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, currentUrl)
                            }, null))
                        }.onFailure { viewModel.showToast("共有できませんでした") }
                    }
                },
                onReload = { compactMoreOpen = false; viewModel.reloadOrStop() },
                onPageOptions = { compactMoreOpen = false; viewModel.setShareSheetOpen(true) },
            )

            // Overlays
            AnimatedVisibility(
                visible = state.isTabSwitcherOpen,
                enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn(androidx.compose.animation.core.tween(150)),
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(androidx.compose.animation.core.tween(130)),
                modifier = Modifier.fillMaxSize(),
            ) {
                TabSwitcherOverlay(
                    tabs = state.groupTabs,
                    activeTabId = activeTab.id,
                    activeGroup = state.activeGroup,
                    layout = state.tabSwitcherLayout,
                    favicons = favicons,
                    snapshotCache = viewModel.snapshotCache,
                    snapshotRevision = snapshotRevision,
                    glassIntensity = glassIntensity,
                    lowPowerMode = lowPowerMode,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onSelectTab = viewModel::selectTab,
                    onCloseTab = viewModel::closeTab,
                    onAddTab = { viewModel.addNewTab(openImmediately = true) },
                    onSelectGroup = viewModel::switchTabGroup,
                    onToggleLayout = viewModel::toggleTabSwitcherLayout,
                    onDismiss = { viewModel.setTabSwitcherOpen(false) },
                )
            }

            AnimatedVisibility(
                visible = state.isAddressBarExpanded,
                enter = androidx.compose.animation.EnterTransition.None,
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(androidx.compose.animation.core.tween(240)),
                modifier = Modifier.fillMaxSize(),
            ) {
                AddressBarSearchOverlay(
                    isPresented = state.isAddressBarExpanded,
                    currentUrl = currentUrl,
                    favorites = state.favorites,
                    bookmarks = state.bookmarks,
                    historyLog = state.historyLog,
                    glassIntensity = glassIntensity,
                    lowPowerMode = lowPowerMode,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onSubmit = viewModel::navigateTo,
                    onDismiss = { viewModel.setAddressBarExpanded(false) },
                )
            }

            AnimatedVisibility(
                visible = state.isShareSheetOpen,
                enter = androidx.compose.animation.EnterTransition.None,
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(androidx.compose.animation.core.tween(240)),
                modifier = Modifier.fillMaxSize(),
            ) {
                SharePageMenuSheet(
                    isPresented = state.isShareSheetOpen,
                    url = currentUrl,
                    pageTitle = activeTab.pageTitle,
                    favicon = favicons[extractHost(currentUrl)],
                    renderMode = activeTab.renderMode,
                    barLayoutMode = state.barLayoutMode,
                    isBookmarked = state.isBookmarked(currentUrl),
                    isInReadingList = state.isInReadingList(currentUrl),
                    pendingDownload = state.pendingDownload,
                    lastDownloadLabel = state.lastDownloadLabel,
                    isDark = isDark,
                    glassIntensity = glassIntensity,
                    lowPowerMode = lowPowerMode,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onSwitchMode = viewModel::setRenderMode,
                    onChangeBarLayoutMode = viewModel::setBarLayoutMode,
                    onPinFavorite = viewModel::pinCurrentPageToFavorites,
                    onToggleBookmark = viewModel::toggleBookmark,
                    onToggleReadingList = viewModel::toggleReadingList,
                    onOpenFindOnPage = { viewModel.setFindBarOpen(true) },
                    onReload = viewModel::reloadOrStop,
                    onOpenExternal = viewModel::openExternalIntent,
                    onDownloadUrl = viewModel::enqueueDownload,
                    onDismissPendingDownload = viewModel::dismissPendingDownload,
                    onToggleTheme = { viewModel.toggleDarkTheme(isDark) },
                    onToast = viewModel::showToast,
                    onDismiss = { viewModel.setShareSheetOpen(false) },
                )
            }

            dateTimePickerRequest?.let { req ->
                SafariDateTimePickerSheet(
                    request = req,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onConfirm = viewModel::applyDateTimePickerValue,
                    onClear = viewModel::clearDateTimePickerValue,
                    onDismiss = viewModel::dismissDateTimePicker,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            AnimatedVisibility(
                visible = state.isBookmarksSheetOpen,
                enter = androidx.compose.animation.EnterTransition.None,
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(androidx.compose.animation.core.tween(240)),
                modifier = Modifier.fillMaxSize(),
            ) {
                BookmarksHistorySheet(
                    isPresented = state.isBookmarksSheetOpen,
                    bookmarks = state.bookmarks,
                    historyLog = state.historyLog,
                    glassIntensity = glassIntensity,
                    lowPowerMode = lowPowerMode,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onOpenUrl = viewModel::navigateTo,
                    onAddBookmarkClick = { isRl -> editorDialog = EditorDialogState.AddBookmark(isRl) },
                    onEditBookmarkClick = { entry -> editorDialog = EditorDialogState.EditBookmark(entry) },
                    onPinBookmark = viewModel::pinBookmarkToFavorites,
                    onMoveBookmark = viewModel::moveBookmark,
                    onRemoveBookmark = viewModel::removeBookmark,
                    onClearHistory = viewModel::clearHistory,
                    onDismiss = { viewModel.setBookmarksSheetOpen(false) },
                )
            }

            // Favorites & Bookmarks CRUD Editor Dialog
            editorDialog?.let { dlg ->
                when (dlg) {
                    EditorDialogState.AddFavorite -> LinkEditorDialog(
                        dialogTitle = "お気に入りを追加",
                        initialTitle = if (currentUrl != START_PAGE_URL) activeTab.pageTitle.orEmpty() else "",
                        initialUrl = if (currentUrl != START_PAGE_URL) currentUrl else "https://",
                        onSave = { t, u ->
                            viewModel.addFavorite(t, u)
                            editorDialog = null
                        },
                        onDismiss = { editorDialog = null },
                    )
                    is EditorDialogState.EditFavorite -> LinkEditorDialog(
                        dialogTitle = "お気に入りを編集",
                        initialTitle = dlg.tile.label,
                        initialUrl = dlg.tile.url,
                        onSave = { t, u ->
                            viewModel.editFavorite(dlg.tile.id, t, u)
                            editorDialog = null
                        },
                        onDismiss = { editorDialog = null },
                    )
                    is EditorDialogState.AddBookmark -> LinkEditorDialog(
                        dialogTitle = if (dlg.isReadingList) "リーディングリストに追加" else "ブックマークを追加",
                        initialTitle = if (currentUrl != START_PAGE_URL) activeTab.pageTitle.orEmpty() else "",
                        initialUrl = if (currentUrl != START_PAGE_URL) currentUrl else "https://",
                        onSave = { t, u ->
                            viewModel.addManualBookmark(t, u, isReadingList = dlg.isReadingList)
                            editorDialog = null
                        },
                        onDismiss = { editorDialog = null },
                    )
                    is EditorDialogState.EditBookmark -> LinkEditorDialog(
                        dialogTitle = "ブックマークを編集",
                        initialTitle = dlg.entry.title,
                        initialUrl = dlg.entry.url,
                        onSave = { t, u ->
                            viewModel.editBookmark(dlg.entry, t, u)
                            editorDialog = null
                        },
                        onDismiss = { editorDialog = null },
                    )
                }
            }

            // Explicit WebView runtime permission dialog
            pendingPermission?.let { permission ->
                SitePermissionDialog(
                    permission = permission,
                    onAllow = {
                        val neededPermissions = when (permission) {
                            is PendingSitePermission.WebMedia -> buildList {
                                if (permission.resources.any { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }) {
                                    add(Manifest.permission.CAMERA)
                                }
                                if (permission.resources.any { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }) {
                                    add(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                            is PendingSitePermission.Geolocation -> listOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        }
                        val missing = neededPermissions.filter { perm ->
                            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
                        }
                        if (missing.isEmpty()) {
                            viewModel.resolveSitePermission(grant = true)
                        } else {
                            sitePermissionLauncher.launch(missing.toTypedArray())
                        }
                    },
                    onDeny = { viewModel.resolveSitePermission(grant = false) },
                )
            }
        }
    }
}


/**
 * Samples the actually composited window using PixelCopy, avoiding repeated software
 * WebView.draw calls. A guarded source rectangle excludes controls and system bars.
 * The obscured edge is extrapolated from nearby real pixels, not a claim of exact
 * behind-toolbar capture. Retain the last valid sample on transient copy failures.
 */
@Composable
private fun LivePageGlassBackdrop(
    viewModel: BrowserViewModel,
    tabId: String,
    url: String,
    epoch: Int,
    backdrop: LayerBackdrop,
    initialSnapshot: TabSnapshot?,
    themeTint: Color,
    refresh: MutableSharedFlow<Unit>,
    captureEnabled: Boolean,
    capturePaused: Boolean,
    powerSave: Boolean,
    topGuardPx: Int,
    bottomGuardPx: Int,
) {
    if (!BuildConfig.GLASS_GPU_EXPERIMENTAL) {
        SafePageGlassBackdrop(viewModel, tabId, url, epoch, backdrop,
            themeTint, refresh, captureEnabled, capturePaused, powerSave)
        return
    }
    val controller = viewModel.webViewController
    val frame by controller.glassFrame.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    DisposableEffect(controller, lifecycle, captureEnabled, capturePaused, powerSave) {
        fun updateCapture() {
            controller.setGlassCaptureEnabled(
                captureEnabled && !capturePaused &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),
                powerSave,
            )
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> updateCapture() }
        lifecycle.addObserver(observer)
        updateCapture()
        onDispose {
            lifecycle.removeObserver(observer)
            controller.setGlassCaptureEnabled(false)
        }
    }

    // The native SurfaceView stays outside Kyant's layer. Its GPU-only frame is
    // recorded into a Compose Canvas at the real surface position, not stretched
    // across the whole window. No PixelCopy or CPU bitmap comparison here.
    Canvas(
        Modifier.fillMaxSize()
            .layerBackdrop(backdrop)
            .background(themeTint)
            .clipToBounds()
            .onGloballyPositioned {
                val pos = it.positionInWindow()
                origin = IntOffset(pos.x.roundToInt(), pos.y.roundToInt())
            }
    ) {
        val current = frame
        if (captureEnabled && current != null &&
            current.url.trimEnd('/') == url.trimEnd('/')) {
            val rect = current.bounds
            drawImage(
                image = current.image,
                dstOffset = IntOffset(rect.left - origin.x, rect.top - origin.y),
                dstSize = IntSize(rect.width(), rect.height()),
            )
            GpuBackdropMetrics.drawnSequence.set(current.sequence)
        }
    }
}


/** Compatibility path: keep the same Kyant glass layer, never hold a producer
 * buffer or block WebKit's SurfaceControl presentation on a GPU fence. */
@Composable
private fun SafePageGlassBackdrop(
    viewModel: BrowserViewModel,
    tabId: String,
    url: String,
    epoch: Int,
    backdrop: LayerBackdrop,
    themeTint: Color,
    refresh: MutableSharedFlow<Unit>,
    captureEnabled: Boolean,
    capturePaused: Boolean,
    powerSave: Boolean,
) {
    val controller = viewModel.webViewController
    var sample by remember(tabId, url, epoch) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(controller) {
        controller.setGlassCaptureEnabled(false)
        onDispose { controller.setGlassCaptureEnabled(false) }
    }
    LaunchedEffect(tabId, url, epoch, captureEnabled, capturePaused, powerSave, themeTint, lifecycle) {
        if (!captureEnabled) { sample = null; return@LaunchedEffect }
        if (capturePaused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            delay(400)
            val events = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
            val listener = launch { refresh.collect { events.trySend(Unit) } }
            try {
                while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    val state = viewModel.uiState.value
                    val view = controller.getWpe()
                    if (view != null && view.isAttachedToWindow && view.isShown &&
                        view.windowVisibility == android.view.View.VISIBLE &&
                        state.activeTab.id == tabId && state.activeTab.currentUrl == url &&
                        state.webViewEpoch == epoch && !state.isLoading &&
                        !state.isAddressBarExpanded && !state.isTabSwitcherOpen &&
                        !state.isShareSheetOpen && !state.isBookmarksSheetOpen && !state.isFindBarOpen &&
                        view.url?.trimEnd('/') == url.trimEnd('/')) {
                        val next = WpeSurfaceSampler.capture(view, themeTint.toArgb())
                        if (next != null) {
                            val now = viewModel.uiState.value
                            if (controller.getWpe() === view && now.activeTab.id == tabId &&
                                now.activeTab.currentUrl == url && now.webViewEpoch == epoch && !now.isLoading &&
                                !now.isAddressBarExpanded && !now.isTabSwitcherOpen &&
                                !now.isShareSheetOpen && !now.isBookmarksSheetOpen && !now.isFindBarOpen) {
                                sample = next
                            } else next.recycle()
                        }
                    }
                    // Conflated wakeups, at most 4 samples/sec; 1 Hz on static pages.
                    delay(if (powerSave) 500L else 250L)
                    kotlinx.coroutines.withTimeoutOrNull(750L) { events.receive() }
                }
            } finally { listener.cancel(); events.close() }
        }
    }
    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(themeTint)) {
        sample?.let { bitmap ->
            Image(remember(bitmap) { bitmap.asImageBitmap() }, null,
                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}
