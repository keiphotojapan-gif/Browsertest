"""GlassBrowser 3.5, applied to the 3.4 migration output."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
base = root / "app/src/main/java/com/example"

def replace(s, a, b):
    n = s.count(a)
    if n != 1:
        raise RuntimeError(f"Expected one match ({n}): {a[:110]!r}")
    return s.replace(a, b, 1)

def edit(path, fn):
    p = base / path
    old = p.read_text(encoding="utf-8")
    new = fn(old)
    if new == old:
        raise RuntimeError("No changes: "+path)
    p.write_text(new, encoding="utf-8")
    print("Updated:", path)

def screen(s):
    s=replace(s,"import com.example.data.BarLayoutMode","import com.example.data.BarLayoutMode\nimport com.example.data.TabGroup\nimport com.example.data.LiveBackdropSampler")
    s=replace(s,"    val refreshGlass = livePage && !lowPowerMode && !glassPowerSave &&","    val refreshGlass = livePage && !lowPowerMode &&")
    s=replace(s,"        else -> statusBarTop + 8.dp","        else -> statusBarTop")
    s=replace(s,"                    captureEnabled = refreshGlass,","""                    captureEnabled = refreshGlass,
                    capturePaused = hasOverlayOpen || focusedWebInput != null || pendingPermission != null || state.toastMessage != null || state.developerPanelVisible,
                    powerSave = glassPowerSave,
                    topGuardPx = with(density) { (statusBarTop + if (barMode == BarLayoutMode.Top) 76.dp else 24.dp).roundToPx() },
                    bottomGuardPx = with(density) { (navBarBottom + (expandedDockHeight + SafariPhysics.BOTTOM_DOCK_OUTER_PADDING_DP * 2f + 20f).dp).roundToPx() },""")
    # The web content no longer extends under Android status icons. Keep only a mild
    # bottom separation behind the floating controls; don't whiten the entire edge.
    a=s.index("            // Subtle scroll-edge fade scrims")
    b=s.index("            // Status bar tap zone",a)
    s=s[:a]+"""            // A single subtle edge treatment: only where the dock overlays content.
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

"""+s[b:]
    # Pass independent page menu and tab-swipe callbacks, instead of conflating Page and More.
    i=s.index("                            SafariBottomDock(")
    a=s[:i]; b=s[i:]
    b=replace(b,"                                onTabs = { viewModel.setTabSwitcherOpen(true) },","""                                onTabs = { viewModel.setTabSwitcherOpen(true) },
                                onPageMenu = { viewModel.setShareSheetOpen(true) },
                                onStepTab = { step ->
                                    val groupTabs = viewModel.uiState.value.groupTabs
                                    val index = groupTabs.indexOfFirst { it.id == viewModel.uiState.value.activeTab.id }
                                    groupTabs.getOrNull(index + step)?.let { viewModel.selectTab(it.id) }
                                },""")
    s=a+b
    s=replace(s,"                onTabs = { compactMoreOpen = false; viewModel.setTabSwitcherOpen(true) },","""                onTabs = { compactMoreOpen = false; viewModel.setTabSwitcherOpen(true) },
                onFavorite = { compactMoreOpen = false; viewModel.pinCurrentPageToFavorites() },
                onBookmark = { compactMoreOpen = false; viewModel.toggleBookmark() },
                isBookmarked = state.isBookmarked(currentUrl),
                onNewPrivateTab = {
                    compactMoreOpen = false
                    val hadPrivate = viewModel.uiState.value.tabs.any { it.group == TabGroup.Private }
                    viewModel.switchTabGroup(TabGroup.Private)
                    if (hadPrivate) viewModel.addNewTab(openImmediately = true)
                },""")
    for state, composable in [
        ("isAddressBarExpanded","AddressBarSearchOverlay"),
        ("isShareSheetOpen","SharePageMenuSheet"),
        ("isBookmarksSheetOpen","BookmarksHistorySheet"),
    ]:
        a=f"            if (state.{state}) {{\n                {composable}("
        b=f"""            AnimatedVisibility(
                visible = state.{state},
                enter = androidx.compose.animation.EnterTransition.None,
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(androidx.compose.animation.core.tween(240)),
                modifier = Modifier.fillMaxSize(),
            ) {{
                {composable}(
                    isPresented = state.{state},"""
        s=replace(s,a,b)
    # Replace the previous software WebView.draw() frame loop. Keep an isolated proxy.
    a=s.index("/**\n * A Compose-only live background")
    s=s[:a]+"""/**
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
    var currentSample by remember(tabId, url, epoch) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(tabId, url, epoch, captureEnabled, capturePaused, powerSave, topGuardPx, bottomGuardPx, lifecycle) {
        if (!captureEnabled) {
            currentSample = null
            return@LaunchedEffect
        }
        if (capturePaused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            // Avoid sampling an overlay while its exit motion is still on screen.
            kotlinx.coroutines.delay(260L)
            var lastCapture = 0L
            var lastScroll = Int.MIN_VALUE
            var fastUntil = 0L
            var backoff = 0L
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val frame = androidx.compose.runtime.withFrameNanos { it }
                val latest = viewModel.uiState.value
                if (latest.activeTab.id != tabId || latest.activeTab.currentUrl != url ||
                    latest.webViewEpoch != epoch || latest.isTabSwitcherOpen ||
                    latest.isAddressBarExpanded || latest.isShareSheetOpen ||
                    latest.isBookmarksSheetOpen || latest.isFindBarOpen) continue
                val webView = viewModel.webViewController.get() ?: continue
                if (!webView.isAttachedToWindow || !webView.isShown ||
                    webView.windowVisibility != android.view.View.VISIBLE ||
                    webView.url?.trimEnd('/') != url.trimEnd('/')) continue
                if (lastScroll != webView.scrollY) {
                    lastScroll = webView.scrollY
                    fastUntil = frame + 350_000_000L
                }
                val baseInterval = if (powerSave) 125_000_000L else if (frame < fastUntil) 33_333_333L else 66_666_666L
                if (frame - lastCapture < maxOf(baseInterval, backoff)) continue
                lastCapture = frame
                val started = SystemClock.elapsedRealtimeNanos()
                val next = LiveBackdropSampler.capture(webView, topGuardPx, bottomGuardPx)
                if (next != null) {
                    val now = viewModel.uiState.value
                    if (now.activeTab.id == tabId && now.activeTab.currentUrl == url &&
                        now.webViewEpoch == epoch && !now.isAddressBarExpanded &&
                        !now.isTabSwitcherOpen && !now.isShareSheetOpen && !now.isBookmarksSheetOpen &&
                        !now.isFindBarOpen && viewModel.webViewController.get() === webView) {
                        val prior = currentSample
                        if (prior == null || !prior.sameAs(next)) currentSample = next
                        else next.recycle()
                    } else next.recycle()
                }
                val cost = SystemClock.elapsedRealtimeNanos() - started
                backoff = when {
                    next == null -> 125_000_000L
                    cost > 55_000_000L -> 100_000_000L
                    cost > 30_000_000L -> 50_000_000L
                    else -> 0L
                }
            }
        }
    }
    val sample = currentSample ?: initialSnapshot?.bitmap?.takeUnless { it.isRecycled }
    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(themeTint)) {
        if (sample != null && !sample.isRecycled) {
            val image = remember(sample) { sample.asImageBitmap() }
            Image(bitmap = image, contentDescription = null,
                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}
"""
    return s

def viewport(s):
    a=s.index("        renderMode == RenderMode.LiveWebView -> {")
    b=s.index("        else -> {",a)
    part=s[a:b]
    part=replace(part,"                modifier = modifier,","                modifier = modifier.padding(top = topPadding),")
    s=s[:a]+part+s[b:]
    # Animate the actual favorite tile on press, not the underlying AndroidView.
    a=s.index("fun FavoriteTileCard(")
    b=s.index("\n@Composable",a+1)
    part=s[a:b]
    part=replace(part,"    val tokens = LocalSafariTokens.current","""    val tokens = LocalSafariTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.88f, stiffness = 500f),
        label = "favorite_press",
    )""")
    part=replace(part,"        modifier = modifier\n            .clip","        modifier = modifier\n            .graphicsLayer { scaleX = pressScale.coerceIn(0.9f, 1.05f); scaleY = scaleX }\n            .clip")
    part=replace(part,"interactionSource = remember { MutableInteractionSource() },","interactionSource = interaction,")
    s=s[:a]+part+s[b:]
    for imp in ["androidx.compose.foundation.interaction.collectIsPressedAsState","androidx.compose.ui.graphics.graphicsLayer"]:
        if "import "+imp+"\n" not in s:
            s=s.replace("\nimport ", "\nimport "+imp+"\nimport ",1)
    return s

def pool(s):
    a=s.index("              var body = document.body;",s.index("fun applyBottomSafeAreaIfChanged"))
    b=s.index("            })();",a)
    # Remove our old injected spacer even if it survived a prior navigation. Do not
    # rewrite third-party layouts, ad slots or DOM content.
    s=s[:a]+"""              var sp = document.getElementById('__gb_bottom_safe_spacer__');
              if(sp) sp.remove();
"""+s[b:]
    return s

def glass(s):
    s=replace(s,"    val simplified = lowPowerMode || powerSave || backdropOverride == null","    val simplified = lowPowerMode || backdropOverride == null")
    s=replace(s,"val blended = lerp(tokens.glassFill, animatedTint, if (tokens.isDark) 0.20f else 0.12f)","val blended = lerp(tokens.glassFill, animatedTint, if (tokens.isDark) 0.08f else 0.05f)")
    s=replace(s,"val blurPx = (3.dp.toPx() + 5.dp.toPx() * intensity)","val blurPx = (3.dp.toPx() + 4.dp.toPx() * intensity)")
    return s

def chrome(s):
    for imp in ["androidx.compose.foundation.gestures.detectDragGestures","androidx.compose.ui.input.pointer.pointerInput","androidx.compose.runtime.mutableStateOf","androidx.compose.runtime.setValue","androidx.compose.runtime.rememberUpdatedState","androidx.compose.ui.graphics.TransformOrigin"]:
        if "import "+imp+"\n" not in s:
            s=s.replace("\nimport ", "\nimport "+imp+"\nimport ",1)
    a=s.index("fun SafariBottomDock(")
    b=s.index("\n@Composable",a+1)
    part=s[a:b]
    part=replace(part,"    modifier: Modifier = Modifier,\n) {","    modifier: Modifier = Modifier,\n    onPageMenu: () -> Unit = onShare,\n    onStepTab: (Int) -> Unit = {},\n) {")
    part=replace(part,"    // Keep one animated layout transition","""    // A swipe on the floating chrome is tab navigation, never a WebView transform.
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

    // Keep one animated layout transition""")
    part=replace(part,"        modifier = modifier,\n        transitionSpec = {","""        modifier = modifier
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
        transitionSpec = {""")
    part=replace(part,"if (reducedMotion) snap() else tween(220)","if (reducedMotion) snap() else SafariPhysics.spec(SafariPhysics.DockMorph, stiffnessScale, reducedMotion)")
    part=replace(part,"onClick = if (url == START_PAGE_URL) onAddressTap else onShare,","onClick = if (url == START_PAGE_URL) onAddressTap else onPageMenu,")
    part=replace(part,"if (url != START_PAGE_URL && !canGoForward) {","if (url != START_PAGE_URL) {")
    a2=part.index("                    // iOS 27 exposes All Tabs;")
    b2=part.index("                    SpringGlassIconButton(\n                        icon = SafariIconType.More,",a2)
    part=part[:a2]+part[b2:]
    s=s[:a]+part+s[b:]
    a=s.index("fun CompactSafariMenu(")
    part=s[a:]
    part=replace(part,"    onNewTab: () -> Unit,","""    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onFavorite: () -> Unit,
    onBookmark: () -> Unit,
    isBookmarked: Boolean,""")
    part=replace(part,"    val tokens = LocalSafariTokens.current\n    AnimatedVisibility(","""    val tokens = LocalSafariTokens.current
    val motion by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, 1f, reducedMotion),
        label = "more_popover",
    )
    AnimatedVisibility(""")
    part=replace(part,"                    .widthIn(max = 300.dp),","""                    .widthIn(max = 300.dp)
                    .graphicsLayer {
                        val p = motion.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(1f, 1f)
                        scaleX = 0.90f + 0.10f * p
                        scaleY = scaleX
                        translationY = (1f - p) * 12.dp.toPx()
                    },""")
    a2=part.index("                    CompactMenuItem(SafariIconType.Plus,")
    b2=part.index("\n                }",a2)
    part=part[:a2]+"""                    if (canReload) {
                        CompactMenuItem(SafariIconType.Share, "共有", onShare)
                        CompactMenuItem(SafariIconType.StarCompat, "お気に入りに追加", onFavorite)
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
                    }""".replace("SafariIconType.StarCompat","SafariIconType.Pin")+part[b2:]
    return s[:a]+part

def sheets(s):
    if "import androidx.compose.animation.AnimatedVisibility\n" not in s:
        s=s.replace("\nimport ","\nimport androidx.compose.animation.AnimatedVisibility\nimport ",1)
    if "import androidx.compose.animation.animateContentSize\n" not in s:
        s=s.replace("\nimport ","\nimport androidx.compose.animation.animateContentSize\nimport ",1)
    for name in ["AddressBarSearchOverlay","SharePageMenuSheet","BookmarksHistorySheet"]:
        a=s.index("fun "+name+"(")
        b=s.index("\n@Composable",a+1)
        part=s[a:b]
        part=replace(part,"    modifier: Modifier = Modifier,\n) {","    modifier: Modifier = Modifier,\n    isPresented: Boolean = true,\n) {")
        part=replace(part,"BackHandler(onBack = onDismiss)","BackHandler(enabled = isPresented, onBack = onDismiss)")
        if name=="AddressBarSearchOverlay":
            a2=part.index("    LaunchedEffect(Unit) {")
            b2=part.index("\n    val expand",a2)
            part=part[:a2]+"""    LaunchedEffect(isPresented) {
        visible = isPresented
        if (isPresented) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focusRequester.requestFocus(); keyboard?.show() }
        } else keyboard?.hide()
    }
"""+part[b2:]
            part=replace(part,"translationY = (1f - expand) * 56.dp.toPx()","translationY = (1f - expand.coerceIn(0f, 1f)) * 18.dp.toPx()")
        else:
            part=replace(part,"LaunchedEffect(Unit) { visible = true }","LaunchedEffect(isPresented) { visible = isPresented }")
            part=part.replace("(1f - slideProgress) * 420.dp.toPx()","(1f - slideProgress.coerceIn(0f, 1f)) * size.height")
            part=part.replace("(1f - slide) * 440.dp.toPx()","(1f - slide.coerceIn(0f, 1f)) * size.height")
        s=s[:a]+part+s[b:]
    a=s.index("private fun BookmarkRow(")
    b=s.index("\n@Composable",a+1)
    part=s[a:b]
    part=replace(part,"    onRemove: () -> Unit,\n) {","    onRemove: () -> Unit,\n    modifier: Modifier = Modifier,\n) {")
    part=replace(part,"        modifier = Modifier\n            .fillMaxWidth()","        modifier = modifier\n            .fillMaxWidth()\n            .animateContentSize()")
    part=replace(part,"        if (expandedActions) {","        AnimatedVisibility(visible = expandedActions) {\n            Column {")
    # AnimatedVisibility wraps the existing divider and action row.
    i=part.rfind("\n        }\n    }\n}")
    if i<0: raise RuntimeError("Bookmark row closure missing")
    part=part[:i]+"\n            }"+part[i:]
    s=s[:a]+part+s[b:]
    a=s.index("fun BookmarksHistorySheet("); b=s.index("private fun BookmarkRow(",a)
    part=s[a:b]
    part=part.replace("                                        entry = entry,\n                                        canMoveUp", "                                        entry = entry,\n                                        modifier = Modifier.animateItem(),\n                                        canMoveUp")
    s=s[:a]+part+s[b:]
    return s

def icons(s):
    if "import androidx.compose.foundation.background\n" not in s:
        s=s.replace("import androidx.compose.foundation.Canvas","import androidx.compose.foundation.Canvas\nimport androidx.compose.foundation.background",1)
    s=replace(s,"targetValue = if (pressed && enabled) 0.94f else 1f,","targetValue = if (pressed && enabled) 0.91f else 1f,")
    a=s.index("fun SpringGlassIconButton(")
    part=s[a:]
    part=replace(part,"    val effectiveTint = (tint ?: tokens.inkPrimary).let {","""    val highlightAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.12f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "touch_highlight_$testTag",
    )
    val effectiveTint = (tint ?: tokens.inkPrimary).let {""")
    part=replace(part,"            .clip(CircleShape)\n            .testTag(testTag)","            .clip(CircleShape)\n            .background(effectiveTint.copy(alpha = highlightAlpha.coerceIn(0f, 0.14f)))\n            .testTag(testTag)")
    part=replace(part,"                scaleX = scale\n                scaleY = scale","                scaleX = scale.coerceIn(0.88f, 1.06f)\n                scaleY = scaleX")
    return s[:a]+part

def tabs(s):
    # Placement animation preserves the actual tab identity when closing/reordering.
    a=s.index("items(tabs, key = { it.id })")
    b=s.index("            } else {",a)
    p=s[a:b]
    p=replace(p,"                            onClose = { onCloseTab(tab.id) },","                            onClose = { onCloseTab(tab.id) },\n                            modifier = Modifier.animateItem(),")
    s=s[:a]+p+s[b:]
    # Move the existing group selector to the bottom dock, retaining all groups and
    # the existing stack/grid option in the header.
    a=s.index("                // Segmented Tab Group Selector")
    b=s.index("\n            }\n\n            // Tab cards region",a)
    s=s[:a]+s[b:]
    a=s.index("                Text(\n                    text = \"${tabs.size} 個のタブ\",")
    b=s.index("\n                SpringGlassIconButton(",a)
    group="""                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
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
"""
    # Dollar interpolation above is literal Kotlin, not Python interpolation.
    s=s[:a]+group+s[b:]
    s=s.replace("tint = tokens.accent,\n                    stiffnessScale = stiffnessScale,\n                    reducedMotion = reducedMotion,\n                    onClick = onAddTab,","tint = primaryInk,\n                    stiffnessScale = stiffnessScale,\n                    reducedMotion = reducedMotion,\n                    onClick = onAddTab,",1)
    return s

edit("ui/SafariBrowserScreen.kt",screen)
edit("ui/components/PageViewport.kt",viewport)
edit("data/TabWebViewPool.kt",pool)
edit("ui/components/LiquidGlass.kt",glass)
edit("ui/components/BrowserChrome.kt",chrome)
edit("ui/components/BrowserSheets.kt",sheets)
edit("ui/icons/SafariIcons.kt",icons)
edit("ui/components/TabSwitcherOverlay.kt",tabs)

p=base/"data/LiveBackdropSampler.kt"
p.write_text("""package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine

/** No native view transformations, no software WebView.draw, no on-disk screenshots. */
object LiveBackdropSampler {
    private fun activity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) return null
            current = next
        }
        return current as? Activity
    }

    suspend fun capture(view: View, topGuardPx: Int, bottomGuardPx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 26 || !view.isAttachedToWindow) return null
        return captureWindow(view, topGuardPx, bottomGuardPx)
    }

    @RequiresApi(26)
    private suspend fun captureWindow(view: View, topGuardPx: Int, bottomGuardPx: Int): Bitmap? {
        val window = activity(view.context)?.window ?: return null
        val width = window.decorView.width
        val height = window.decorView.height
        if (width <= 0 || height <= 0 || view.width <= 0 || view.height <= 0) return null
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val visible = Rect(
            maxOf(0, location[0]),
            maxOf(topGuardPx, location[1]),
            minOf(width, location[0] + view.width),
            minOf(height - bottomGuardPx, location[1] + view.height),
        )
        if (visible.width() < 32 || visible.height() < 48) return null
        val scale = minOf(1f, 300f / width, 660f / height)
        val outW = (width * scale).roundToInt().coerceAtLeast(1)
        val outH = (height * scale).roundToInt().coerceAtLeast(1)
        val sampleW = (visible.width() * scale).roundToInt().coerceAtLeast(1)
        val sampleH = (visible.height() * scale).roundToInt().coerceAtLeast(1)
        val sample = suspendCancellableCoroutine<Bitmap?> { cont ->
            val bitmap = try {
                Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888)
            } catch (_: RuntimeException) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            try {
                PixelCopy.request(window, visible, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS && cont.isActive) cont.resume(bitmap)
                    else {
                        bitmap.recycle()
                        if (cont.isActive) cont.resume(null)
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (_: RuntimeException) {
                bitmap.recycle()
                if (cont.isActive) cont.resume(null)
            }
        } ?: return null
        return try {
            val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val shader = BitmapShader(sample, Shader.TileMode.CLAMP, Shader.TileMode.MIRROR)
            shader.setLocalMatrix(Matrix().apply {
                setScale(visible.width() * scale / sample.width, visible.height() * scale / sample.height)
                postTranslate(visible.left * scale, visible.top * scale)
            })
            Canvas(output).drawRect(0f, 0f, outW.toFloat(), outH.toFloat(),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
            output
        } catch (_: RuntimeException) {
            null
        } finally {
            sample.recycle()
        }
    }
}
""",encoding="utf-8")

g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=replace(s,"versionCode = 7","versionCode = 8")
s=replace(s,'versionName = "3.4-safari"','versionName = "3.5-safari"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 3.5 migration complete.")
