"""GlassBrowser 3.1: deterministic source migration, applied after extraction."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
base = root / "app/src/main/java/com/example"
def edit(path, fn):
    p = base / path
    old = p.read_text(encoding="utf-8")
    new = fn(old)
    if new == old:
        raise RuntimeError(f"No changes in {path}")
    p.write_text(new, encoding="utf-8")
    print("Updated:", path)

def replace(s, a, b):
    if s.count(a) != 1:
        raise RuntimeError(f"Expected exactly one match: {a[:110]!r}; got {s.count(a)}")
    return s.replace(a,b,1)

def screen(s):
    s=replace(s, 'import com.example.ui.components.AddressBarSearchOverlay', 'import com.example.ui.components.CompactSafariMenu\nimport com.example.ui.components.AddressBarSearchOverlay')
    s=replace(s, 'import android.content.pm.PackageManager', 'import android.content.Intent\nimport android.content.pm.PackageManager')
    s=replace(s, '    var editorDialog by remember { mutableStateOf<EditorDialogState?>(null) }', '    var editorDialog by remember { mutableStateOf<EditorDialogState?>(null) }\n    var compactMoreOpen by remember { mutableStateOf(false) }')
    s=replace(s, '    val hasOverlayOpen = state.isTabSwitcherOpen ||', '    val hasOverlayOpen = compactMoreOpen || state.isTabSwitcherOpen ||')
    s=replace(s, '    val scrollState = rememberScrollState(initial = 0)', '    BackHandler(enabled = compactMoreOpen) { compactMoreOpen = false }\n    LaunchedEffect(activeTab.id, state.barLayoutMode, state.isTabSwitcherOpen, state.isAddressBarExpanded) {\n        compactMoreOpen = false\n    }\n\n    val scrollState = rememberScrollState(initial = 0)')
    s=replace(s, '                        .graphicsLayer {\n                            scaleX = switcherScale\n                            scaleY = switcherScale\n                            translationX = swipeOffsetX.value\n                            shape = RoundedCornerShape(switcherCorner.dp)\n                            clip = switcherCorner > 0.5f\n                        }', '                        .then(if (livePage) Modifier else Modifier.graphicsLayer {\n                            scaleX = switcherScale.coerceIn(0.86f, 1f)\n                            scaleY = switcherScale.coerceIn(0.86f, 1f)\n                            translationX = swipeOffsetX.value\n                            val corner = SafariPhysics.safeCornerRadius(switcherCorner)\n                            shape = RoundedCornerShape(corner.dp)\n                            clip = corner > 0.5f\n                        })')
    s=replace(s, 'if (isHorizontalDragging || abs(swipeOffsetX.value) > 1f) {', 'if (!livePage && (isHorizontalDragging || abs(swipeOffsetX.value) > 1f)) {')
    s=replace(s, 'if (abs(swipeOffsetX.value) > 2f) {', 'if (!livePage && abs(swipeOffsetX.value) > 2f) {')
    s=replace(s, '        label = "viewport_switcher_corner",', '        label = "viewport_switcher_corner",')
    s=replace(s, "import android.os.SystemClock", "import android.os.Build\nimport android.os.SystemClock")
    s=replace(s, "import androidx.compose.foundation.background", "import androidx.compose.foundation.Image\nimport androidx.compose.foundation.background")
    s=replace(s, "import androidx.compose.ui.graphics.toArgb", "import androidx.compose.ui.graphics.toArgb\nimport androidx.compose.ui.graphics.asImageBitmap")
    s=replace(s, "import androidx.compose.ui.platform.LocalContext", "import androidx.compose.ui.layout.ContentScale\nimport androidx.compose.ui.platform.LocalContext")
    s=replace(s, "import com.example.data.TabWebViewPool", "import com.example.data.TabSnapshot\nimport com.example.data.TabSnapshotCache\nimport com.example.data.TabWebViewPool")
    s=replace(s, "import com.example.ui.components.MaterialGlassSurface", "import com.example.ui.components.MaterialGlassSurface\nimport com.example.ui.components.rememberDevicePowerSaveMode")
    s=replace(s, "import com.kyant.backdrop.backdrops.layerBackdrop", "import com.kyant.backdrop.backdrops.LayerBackdrop\nimport com.kyant.backdrop.backdrops.layerBackdrop")
    s=replace(s, "import kotlinx.coroutines.flow.distinctUntilChanged", "import androidx.lifecycle.repeatOnLifecycle\nimport kotlinx.coroutines.isActive\nimport kotlinx.coroutines.channels.BufferOverflow\nimport kotlinx.coroutines.delay\nimport kotlinx.coroutines.flow.MutableSharedFlow\nimport kotlinx.coroutines.flow.distinctUntilChanged")
    s=replace(s, "    val themeTint = state.themeColorFor(currentUrl, tokens.canvas)", "    val themeTint = state.themeColorFor(currentUrl, tokens.canvas)\n    val glassRefresh = remember(activeTab.id, currentUrl, activeEpoch) {\n        MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)\n    }\n    val glassPowerSave = rememberDevicePowerSaveMode()\n    val refreshGlass = livePage && !lowPowerMode && !glassPowerSave &&\n        glassIntensity > 0.05f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S\n    val initialGlassSnapshot = remember(activeTab.id, currentUrl, snapshotRevision) {\n        if (livePage) viewModel.snapshotCache.getFor(activeTab.id, currentUrl) else null\n    }")
    s=replace(s, "        LocalLayerBackdrop provides if (livePage) null else pageBackdrop,", "        LocalLayerBackdrop provides pageBackdrop,")
    s=replace(s, "            val viewportWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(320f)", "            val viewportWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(320f)\n\n            // Real Kyant backdrop from a Compose-only proxy, behind the opaque native WebView.\n            // The native AndroidView must never become a child of the capture layer.\n            if (livePage) {\n                LivePageGlassBackdrop(\n                    viewModel = viewModel,\n                    tabId = activeTab.id,\n                    url = currentUrl,\n                    epoch = activeEpoch,\n                    backdrop = pageBackdrop,\n                    initialSnapshot = initialGlassSnapshot,\n                    themeTint = themeTint,\n                    refresh = glassRefresh,\n                    captureEnabled = refreshGlass,\n                )\n            }")
    s=replace(s, "                        onWebScrollChanged = handleScrollDelta,", "                        onWebScrollChanged = { y, delta ->\n                            handleScrollDelta(y, delta)\n                            if (delta != 0 && refreshGlass) glassRefresh.tryEmit(Unit)\n                        },")
    s += "\n\n/**\n * A Compose-only live background sampled from the attached native view.\n * WebView is never clipped, alpha-composited, recorded into a parent layer, or re-created.\n * Sample on frame boundaries at a nominal 30 Hz; back off when software capture is costly.\n * This does not claim zero-copy GPU or video-frame capture.\n */\n@Composable\nprivate fun LivePageGlassBackdrop(\n    viewModel: BrowserViewModel,\n    tabId: String,\n    url: String,\n    epoch: Int,\n    backdrop: LayerBackdrop,\n    initialSnapshot: TabSnapshot?,\n    themeTint: Color,\n    refresh: MutableSharedFlow<Unit>,\n    captureEnabled: Boolean,\n) {\n    val glassCache = remember(tabId, url, epoch) {\n        TabSnapshotCache(maxBytes = 2 * 1024 * 1024, maxWidthPx = 320, maxHeightPx = 720)\n    }\n    var currentSample by remember(tabId, url, epoch) { mutableStateOf<TabSnapshot?>(null) }\n    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle\n    LaunchedEffect(tabId, url, epoch, refresh, captureEnabled, lifecycle) {\n        if (!captureEnabled) {\n            currentSample = null\n            glassCache.clear()\n            return@LaunchedEffect\n        }\n        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {\n            var lastCapture = 0L\n            var interval = 33_333_333L\n            while (kotlinx.coroutines.currentCoroutineContext().isActive) {\n                val frame = androidx.compose.runtime.withFrameNanos { it }\n                if (frame - lastCapture < interval) continue\n                val latest = viewModel.uiState.value\n                if (latest.activeTab.id != tabId || latest.activeTab.currentUrl != url ||\n                    latest.webViewEpoch != epoch || latest.isTabSwitcherOpen ||\n                    latest.isAddressBarExpanded) continue\n                val webView = viewModel.webViewController.get() ?: continue\n                if (!webView.isAttachedToWindow || !webView.isShown ||\n                    webView.windowVisibility != android.view.View.VISIBLE || webView.url != url) continue\n                lastCapture = frame\n                val started = SystemClock.elapsedRealtimeNanos()\n                val next = glassCache.captureFromView(tabId, url, webView)\n                if (next != null) {\n                    val prior = currentSample\n                    if (prior == null || !prior.bitmap.sameAs(next.bitmap)) currentSample = next\n                }\n                val cost = SystemClock.elapsedRealtimeNanos() - started\n                interval = when {\n                    cost > 12_000_000L -> 100_000_000L\n                    cost > 6_000_000L -> 50_000_000L\n                    else -> 33_333_333L\n                }\n            }\n        }\n    }\n    val sample = currentSample ?: initialSnapshot\n    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(themeTint)) {\n        if (sample != null && sample.url == url && !sample.bitmap.isRecycled) {\n            val image = remember(sample.bitmap) { sample.bitmap.asImageBitmap() }\n            Image(bitmap = image, contentDescription = null,\n                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())\n        }\n    }\n}\n"
    return s

# The label replacement above is a match assertion; the actual screen changes are below.
def finish_screen(s):
    s=screen(s)
    s=replace(s, '                                onShare = { viewModel.setShareSheetOpen(true) },\n                                onBookmarks = { viewModel.setBookmarksSheetOpen(true) },\n                                onTabs = { viewModel.setTabSwitcherOpen(true) },\n                            )\n                        }\n', '                                onShare = { if (barMode == BarLayoutMode.Compact) compactMoreOpen = true else viewModel.setShareSheetOpen(true) },\n                                onBookmarks = { viewModel.setBookmarksSheetOpen(true) },\n                                onTabs = { viewModel.setTabSwitcherOpen(true) },\n                            )\n                        }\n') if False else s
    # Only replace the second (SafariBottomDock) onShare; Top layout retains its own action.
    old='                                onShare = { viewModel.setShareSheetOpen(true) },'
    i=s.index('                            SafariBottomDock(')
    before, after=s[:i],s[i:]
    after=replace(after,old,'                                onShare = { if (barMode == BarLayoutMode.Compact) compactMoreOpen = true else viewModel.setShareSheetOpen(true) },')
    s=before+after
    anchor='            // Overlays\n'
    menu='''            // The compact More menu is a sibling of the backdrop capture, not a separate Window.
            CompactSafariMenu(
                visible = compactMoreOpen,
                isLoading = state.isLoading,
                canReload = currentUrl != START_PAGE_URL,
                themeTint = themeTint,
                reducedMotion = reducedMotion,
                onDismiss = { compactMoreOpen = false },
                onNewTab = { compactMoreOpen = false; viewModel.addNewTab(openImmediately = true) },
                onTabs = { compactMoreOpen = false; viewModel.setTabSwitcherOpen(true) },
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

'''
    return replace(s,anchor,menu+anchor)

def physics(s):
    s=replace(s,'    /** Elastic rubber-band curve', '    /** Elastic rubber-band curve') if False else s
    s=replace(s,'    /** Horizontal edge-swipe navigation commit/cancel thresholds */', '''    // A spring may overshoot its target even with a nominal 0 dp endpoint.
    // Rendering constraints are independent of motion tuning or system animator scale.
    fun safeCornerRadius(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 28f) else 0f

    /** Horizontal edge-swipe navigation commit/cancel thresholds */''')
    # Keep existing spring presets but make geometrical tab morph critically damped.
    s=replace(s,'        damping = 33f,\n        mass = 1.0f,','        damping = 38f,\n        mass = 1.0f,')
    return s

def glass(s):
    s=replace(s,'    val intensity = glassIntensity.coerceIn(0f, 1f)','    val intensity = if (glassIntensity.isFinite()) glassIntensity.coerceIn(0f, 1f) else 0.85f')
    # Native WebView remains outside the backdrop; its separate bitmap proxy enables Kyant glass.
    s=replace(s, 'val surfaceOverlayColor = remember(tokens, animatedTint, intensity, simplified)', 'val surfaceOverlayColor = remember(tokens, animatedTint, intensity, simplified, lowPowerMode, powerSave)')
    s=replace(s, '.copy(alpha = 0.94f)\n        } else {', '.copy(alpha = if (lowPowerMode || powerSave || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0.94f else if (tokens.isDark) 0.86f else 0.82f)\n        } else {')
    s=replace(s,'                            lens(\n','                            lens(\n') 
    # Less opaque tint preserves the refraction; old API / power saver still gets a solid fallback.
    s=replace(s, "val blurPx = (8.dp.toPx() + 10.dp.toPx() * intensity)", "val blurPx = (3.dp.toPx() + 5.dp.toPx() * intensity)")
    s=replace(s, "refractionHeight = (6.dp.toPx() + 7.dp.toPx() * intensity)", "refractionHeight = (8.dp.toPx() + 5.dp.toPx() * intensity)")
    s=replace(s, "refractionAmount = (5.dp.toPx() + 8.dp.toPx() * intensity)", "refractionAmount = (10.dp.toPx() + 12.dp.toPx() * intensity)")
    s=replace(s,'(0.76f - intensity * 0.26f).coerceIn(0.44f, 0.78f)','(0.61f - intensity * 0.40f).coerceIn(0.24f, 0.65f)')
    s=replace(s,'(0.84f - intensity * 0.28f).coerceIn(0.50f, 0.86f)','(0.66f - intensity * 0.40f).coerceIn(0.27f, 0.70f)')
    return s

def chrome(s):
    s=replace(s,'import androidx.compose.foundation.layout.Arrangement','''import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn''')
    a=s.index('    } else if (barLayoutMode == BarLayoutMode.Compact) {')
    b=s.index('    } else {\n        androidx.compose.foundation.layout.Column(',a)
    compact='''    } else if (barLayoutMode == BarLayoutMode.Compact) {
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
                        onClick = if (url == START_PAGE_URL) onAddressTap else onShare,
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
                    if (url != START_PAGE_URL && !canGoForward) {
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
                    // iOS 27 exposes All Tabs; keep it in More on narrower navigation states.
                    if (!canGoForward) {
                        SpringGlassIconButton(
                            icon = SafariIconType.Tabs,
                            contentDescription = stringResource(R.string.cd_tabs),
                            testTag = "compact_tabs_button",
                            iconSize = 19.dp,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = onTabs,
                        )
                    }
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
'''
    s=s[:a]+compact+s[b:]
    # Avoid two simultaneous live glass copies lingering during the dock resize.
    s=replace(s,'(fadeIn(tween(if (reducedMotion) 0 else 120)) togetherWith\n                fadeOut(tween(if (reducedMotion) 0 else 90)))','(fadeIn(tween(if (reducedMotion) 0 else 130)) togetherWith\n                fadeOut(tween(if (reducedMotion) 0 else 75)))')
    # Keep the menu inside the same Compose window so Backdrop coordinates remain correct.
    s+='''

@Composable
fun CompactSafariMenu(
    visible: Boolean,
    isLoading: Boolean,
    canReload: Boolean,
    themeTint: Color,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onTabs: () -> Unit,
    onBookmarks: () -> Unit,
    onShare: () -> Unit,
    onReload: () -> Unit,
    onPageOptions: () -> Unit,
) {
    val tokens = LocalSafariTokens.current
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
                    .widthIn(max = 300.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 8.dp)) {
                    CompactMenuItem(SafariIconType.Plus, "新規タブ", onNewTab)
                    CompactMenuItem(SafariIconType.Tabs, "すべてのタブ", onTabs)
                    CompactMenuItem(SafariIconType.Bookmarks, "ブックマーク・履歴", onBookmarks)
                    if (canReload) {
                        CompactMenuItem(SafariIconType.Share, "共有", onShare)
                        CompactMenuItem(if (isLoading) SafariIconType.Stop else SafariIconType.Reload, if (isLoading) "読み込みを停止" else "再読み込み", onReload)
                    }
                    CompactMenuItem(SafariIconType.Sliders, "ページメニュー・設定", onPageOptions)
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
'''
    return s

def viewport(s):
    s=replace(s,'import androidx.compose.ui.graphics.Brush','import androidx.compose.ui.graphics.Brush\nimport androidx.compose.ui.graphics.graphicsLayer')
    # Stable view layer, without recreating WebView on scroll or toolbar compaction.
    old='                modifier = Modifier.fillMaxSize(),\n            )\n        }\n        if (cover != null && cover.url == url)'
    new='                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.999f },\n            )\n        }\n        if (cover != null && cover.url == url)'
    return replace(s,old,new)

def safari_search(s):
    s=s.replace("import androidx.compose.foundation.layout.navigationBars", "import androidx.compose.foundation.layout.navigationBars\nimport androidx.compose.foundation.layout.union")
    s=s.replace("import androidx.compose.ui.platform.LocalClipboardManager", "import androidx.compose.ui.platform.LocalClipboardManager\nimport androidx.compose.ui.platform.LocalSoftwareKeyboardController")
    a=s.index("fun AddressBarSearchOverlay(")
    b=s.index("/**",a)
    part=s[a:b]
    part=part.replace("val focusRequester = remember { FocusRequester() }", "val focusRequester = remember { FocusRequester() }\n    val keyboard = LocalSoftwareKeyboardController.current")
    part=part.replace("runCatching { focusRequester.requestFocus() }", "runCatching { focusRequester.requestFocus(); keyboard?.show() }")
    part=part.replace("tokens.canvas.copy(alpha = 0.94f * expand.coerceIn(0f, 1f))", "tokens.canvas.copy(alpha = expand.coerceIn(0f, 1f))")
    part=part.replace(".windowInsetsPadding(WindowInsets.ime)\n                .windowInsetsPadding(WindowInsets.navigationBars)", ".windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))")
    part=part.replace("verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)", "verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Top)")
    start=part.index("            // Rounded URL / Search quick-key strip")
    stop=part.index("            // Bottom-anchored Safari Search",start)
    part=part[:start]+part[stop:]
    part=part.replace('subtitle = "このURL / キーワードを開く"', 'subtitle = "検索またはWebサイトを開く"')
    part=part.replace("accentGlow = true,", "accentGlow = false,")
    part=part.replace("tint = tokens.accent, size = 18.dp", "tint = tokens.inkSecondary, size = 18.dp")
    part=part.replace("cursorBrush = SolidColor(tokens.accent)", "cursorBrush = SolidColor(tokens.inkPrimary)")
    part=part.replace("keyboardActions = KeyboardActions(onGo = { onSubmit(input) })", "keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) { keyboard?.hide(); onSubmit(input) } })")
    part=part.replace('                    tint = tokens.accent,\n                    iconSize = 19.dp,', '                    tint = tokens.inkPrimary,\n                    iconSize = 19.dp,')
    start=part.index("    MaterialGlassCard(",part.index("private fun SuggestionRow("))
    stop=part.index("        Row(",start)
    part=part[:start]+"""    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
"""+part[stop:]
    part=part.replace(".padding(horizontal = 14.dp, vertical = 12.dp)", ".padding(horizontal = 8.dp, vertical = 9.dp)")
    part=part.replace(".background(accent.copy(alpha = 0.14f))", ".background(tokens.surfaceSecondary.copy(alpha = 0.55f))")
    part=part.replace("style = MaterialTheme.typography.titleMedium,", "style = MaterialTheme.typography.bodyLarge,")
    s=s[:a]+part+s[b:]
    return s

def safari_start(s):
    a=s.index("        // Inline quick search bar trigger")
    b=s.index("        // Favorites section header",a)
    s=s[:a]+s[b:]
    s=s.replace('text = "最近の履歴"', 'text = "最近閉じたページ・履歴"') if False else s
    return s

def safari_tabs(s):
    s=s.replace('text = "横にスワイプして閉じる",','text = "",')
    s=s.replace('targetValue = 1f,\n        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher', 'targetValue = if (visible) 1f else 0f,\n        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TabSwitcher',1)
    s=s.replace('    val appear by animateFloatAsState(', '    var visible by remember { mutableStateOf(false) }\n    LaunchedEffect(Unit) { visible = true }\n    val appear by animateFloatAsState(',1)
    return s

def snapshot_cache(s):
    s=replace(s, "class TabSnapshotCache(maxBytes: Int = 12 * 1024 * 1024) {", "class TabSnapshotCache(\n    maxBytes: Int = 12 * 1024 * 1024,\n    private val maxWidthPx: Int = 520,\n    private val maxHeightPx: Int = 900,\n) {")
    s=replace(s, "        val targetW = w.coerceAtMost(520)\n        val scale = targetW.toFloat() / w.toFloat()\n        val targetH = (h * scale).roundToInt().coerceIn(1, 900)", "        val scale = minOf(1f, maxWidthPx.toFloat() / w.toFloat(), maxHeightPx.toFloat() / h.toFloat())\n        val targetW = (w * scale).roundToInt().coerceAtLeast(1)\n        val targetH = (h * scale).roundToInt().coerceAtLeast(1)")
    return s

edit('ui/components/BrowserSheets.kt',safari_search)
edit('ui/components/PageViewport.kt',safari_start)
edit('ui/components/TabSwitcherOverlay.kt',safari_tabs)
edit('data/TabSnapshotCache.kt',snapshot_cache)
edit('motion/SafariPhysics.kt',physics)
edit('ui/SafariBrowserScreen.kt',finish_screen)
edit('ui/components/LiquidGlass.kt',glass)
edit('ui/components/BrowserChrome.kt',chrome)
# Keep the native AndroidView at full opacity. Never force a WebView into an offscreen alpha layer.

# Regression test (negative, positive overshoot and invalid float values).
p=root/'app/src/test/java/com/example/SafariCornerSafetyTest.kt'
p.parent.mkdir(parents=True,exist_ok=True)
p.write_text('''package com.example

import com.example.motion.SafariPhysics
import org.junit.Assert.assertEquals
import org.junit.Test

class SafariCornerSafetyTest {
    @Test fun negativeSpringOvershootClampsToZero() {
        assertEquals(0f, SafariPhysics.safeCornerRadius(-0.037016988f), 0f)
    }
    @Test fun validAndUpperBounds() {
        assertEquals(14f, SafariPhysics.safeCornerRadius(14f), 0f)
        assertEquals(28f, SafariPhysics.safeCornerRadius(31f), 0f)
    }
    @Test fun invalidValuesDoNotReachShape() {
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.NaN), 0f)
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.POSITIVE_INFINITY), 0f)
    }
}
''',encoding='utf-8')
g=root/'app/build.gradle.kts'
s=g.read_text(encoding='utf-8')
s=replace(s,'versionCode = 3','versionCode = 7')
s=replace(s,'versionName = "3.0-safari"','versionName = "3.4-safari"')
g.write_text(s,encoding='utf-8')
print("GlassBrowser 3.4: frame-clock adaptive Kyant backdrop migration complete.")
