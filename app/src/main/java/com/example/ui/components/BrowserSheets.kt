package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.BarLayoutMode
import com.example.data.BookmarkEntry
import com.example.data.DownloadItem
import com.example.data.FavoriteTile
import com.example.data.HistoryEntry
import com.example.data.PendingSitePermission
import com.example.data.RenderMode
import com.example.data.START_PAGE_URL
import com.example.data.extractHost
import com.example.motion.SafariPhysics
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.icons.SpringGlassIconButton
import com.example.ui.theme.LocalSafariTokens
import kotlinx.coroutines.launch

/**
 * Full-screen expanding Address Bar & Search Overlay driven by SheetExpand spring.
 */
@Composable
fun AddressBarSearchOverlay(
    currentUrl: String,
    favorites: List<FavoriteTile>,
    bookmarks: List<BookmarkEntry>,
    historyLog: List<HistoryEntry>,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPresented: Boolean = true,
) {
    val tokens = LocalSafariTokens.current
    var input by remember { mutableStateOf(if (currentUrl == START_PAGE_URL) "" else currentUrl) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var visible by remember { mutableStateOf(false) }

    BackHandler(enabled = isPresented, onBack = onDismiss)

    LaunchedEffect(isPresented) {
        visible = isPresented
        if (isPresented) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focusRequester.requestFocus(); keyboard?.show() }
        } else keyboard?.hide()
    }

    val expand by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
        label = "address_expand",
    )

    val suggestions = remember(input, bookmarks, historyLog) {
        val q = input.trim().lowercase()
        val bookmarkMatches = bookmarks.filter { entry ->
            q.isEmpty() ||
                entry.title.lowercase().contains(q) ||
                entry.host.lowercase().contains(q) ||
                entry.url.lowercase().contains(q)
        }.take(6)
        val historyMatches = historyLog.filter { entry ->
            (q.isEmpty() || entry.title.lowercase().contains(q) || entry.url.lowercase().contains(q)) &&
                bookmarkMatches.none { it.url == entry.url }
        }.take(10)
        Pair(bookmarkMatches, historyMatches)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas.copy(alpha = expand.coerceIn(0f, 1f)))
            .clickable(onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .clickable(enabled = false) {}
                .padding(horizontal = tokens.screenHorizontalPadding, vertical = 12.dp)
                .graphicsLayer {
                    translationY = (1f - expand.coerceIn(0f, 1f)) * 18.dp.toPx()
                    alpha = expand.coerceIn(0f, 1f)
                },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Suggestions stack cleanly ABOVE the bottom-anchored Safari input bar
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Top),
            ) {
                if (input.isBlank() && favorites.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        ) {
                            SafariGlyph(SafariIconType.Pin, tint = tokens.inkSecondary, size = 14.dp, glassReflection = false)
                            Text(
                                text = "お気に入り",
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.inkSecondary,
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            favorites.take(4).forEach { tile ->
                                FavoriteTileCard(
                                    tile = tile,
                                    onClick = { onSubmit(tile.url) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat((4 - favorites.size.coerceAtMost(4)).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else if (input.isNotBlank()) {
                    item {
                        SuggestionRow(
                            icon = SafariIconType.Search,
                            title = input,
                            subtitle = "検索またはWebサイトを開く",
                            accent = tokens.accent,
                            onClick = { onSubmit(input) },
                        )
                    }
                }

                if (suggestions.first.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            SafariGlyph(SafariIconType.Bookmarks, tint = tokens.inkSecondary, size = 14.dp, glassReflection = false)
                            Text(
                                text = "ブックマーク",
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.inkSecondary,
                            )
                        }
                    }
                    items(suggestions.first, key = { "bm-sug-${it.url}-${it.isReadingList}" }) { entry ->
                        SuggestionRow(
                            icon = if (entry.isReadingList) SafariIconType.ReadingList else SafariIconType.Bookmarks,
                            title = entry.title,
                            subtitle = entry.host,
                            accent = tokens.accent,
                            onClick = { onSubmit(entry.url) },
                        )
                    }
                }

                if (suggestions.second.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            SafariGlyph(SafariIconType.History, tint = tokens.inkSecondary, size = 14.dp, glassReflection = false)
                            Text(
                                text = "履歴",
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.inkSecondary,
                            )
                        }
                    }
                    items(suggestions.second, key = { "hist-${it.url}" }) { entry ->
                        SuggestionRow(
                            icon = SafariIconType.Globe,
                            title = entry.title,
                            subtitle = extractHost(entry.url),
                            accent = tokens.inkSecondary,
                            onClick = { onSubmit(entry.url) },
                        )
                    }
                }

                if (input.isBlank() && favorites.isEmpty() && suggestions.first.isEmpty() && suggestions.second.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SafariGlyph(SafariIconType.Search, tint = tokens.inkTertiary, size = 26.dp, glassReflection = false)
                            Text(
                                text = "URL または検索語を入力してください",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.inkTertiary,
                            )
                        }
                    }
                }
            }

            // Bottom-anchored Safari Search / URL Input Capsule (floats right above IME keyboard)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MaterialGlassSurface(
                    shape = RoundedCornerShape(tokens.pillRadius),
                    glassIntensity = glassIntensity,
                    lowPowerMode = lowPowerMode,
                    accentGlow = false,
                    elevation = 16.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SafariGlyph(SafariIconType.Search, tint = tokens.inkSecondary, size = 18.dp, glassReflection = false)
                        Spacer(modifier = Modifier.size(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (input.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.placeholder_address),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.inkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = input,
                                onValueChange = { input = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.inkPrimary),
                                cursorBrush = SolidColor(tokens.inkPrimary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Go,
                                ),
                                keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) { keyboard?.hide(); onSubmit(input) } }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .testTag("address_search_input"),
                            )
                        }
                        if (input.isNotEmpty()) {
                            SpringGlassIconButton(
                                icon = SafariIconType.Close,
                                contentDescription = stringResource(R.string.cd_clear),
                                testTag = "address_clear_button",
                                iconSize = 16.dp,
                                tint = tokens.inkSecondary,
                                stiffnessScale = stiffnessScale,
                                reducedMotion = reducedMotion,
                                onClick = { input = "" },
                            )
                        }
                    }
                }

                SpringGlassIconButton(
                    icon = SafariIconType.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                    testTag = "address_cancel_button",
                    tint = tokens.inkPrimary,
                    iconSize = 19.dp,
                    stiffnessScale = stiffnessScale,
                    reducedMotion = reducedMotion,
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun SuggestionRow(
    icon: SafariIconType,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
) {
    val tokens = LocalSafariTokens.current
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.surfaceSecondary.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                SafariGlyph(icon = icon, tint = accent, size = 18.dp, glassReflection = false)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = tokens.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Spring-driven, pointer-draggable Share & Page Menu Bottom Sheet (icon-first Safari design).
 */
@Composable
fun SharePageMenuSheet(
    url: String,
    pageTitle: String?,
    favicon: Bitmap?,
    renderMode: RenderMode,
    barLayoutMode: BarLayoutMode,
    isBookmarked: Boolean,
    isInReadingList: Boolean,
    pendingDownload: DownloadItem?,
    lastDownloadLabel: String?,
    isDark: Boolean,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onSwitchMode: (RenderMode) -> Unit,
    onChangeBarLayoutMode: (BarLayoutMode) -> Unit,
    onPinFavorite: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleReadingList: () -> Unit,
    onOpenFindOnPage: () -> Unit,
    onReload: () -> Unit,
    onOpenExternal: (String) -> Unit,
    onDownloadUrl: (String, String?, String?, String?) -> Unit,
    onDismissPendingDownload: () -> Unit,
    onToggleTheme: () -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPresented: Boolean = true,
) {
    val tokens = LocalSafariTokens.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }

    BackHandler(enabled = isPresented, onBack = onDismiss)
    LaunchedEffect(isPresented) { visible = isPresented }

    val slideProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
        label = "share_sheet_slide",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f * slideProgress.coerceIn(0f, 1f)))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LiquidGlassSurface(
            shape = RoundedCornerShape(topStart = tokens.sheetOuterRadius, topEnd = tokens.sheetOuterRadius),
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            elevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = (1f - slideProgress.coerceIn(0f, 1f)) * size.height + dragOffsetY.value.coerceAtLeast(0f)
                }
                .pointerInput(Unit) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val next = (dragOffsetY.value + amount).coerceAtLeast(0f)
                            scope.launch { dragOffsetY.snapTo(next) }
                        },
                        onDragEnd = {
                            val vy = tracker.calculateVelocity().y
                            if (dragOffsetY.value > 180f || vy > 750f) {
                                onDismiss()
                            } else {
                                scope.launch {
                                    dragOffsetY.animateTo(
                                        0f,
                                        SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                        initialVelocity = vy,
                                    )
                                }
                            }
                        },
                    )
                }
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.5.dp)
                        .clip(CircleShape)
                        .background(tokens.inkTertiary.copy(alpha = 0.45f)),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (favicon != null) {
                            Image(
                                bitmap = favicon.asImageBitmap(),
                                contentDescription = pageTitle ?: extractHost(url),
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(tokens.surfaceSecondary),
                                contentAlignment = Alignment.Center,
                            ) {
                                SafariGlyph(
                                    icon = if (url == START_PAGE_URL) SafariIconType.Home else SafariIconType.Globe,
                                    tint = tokens.inkSecondary,
                                    size = 16.dp,
                                    glassReflection = false,
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pageTitle?.takeIf { it.isNotBlank() } ?: extractHost(url),
                                style = MaterialTheme.typography.titleLarge,
                                color = tokens.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = url,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    SpringGlassIconButton(
                        icon = SafariIconType.Close,
                        contentDescription = "閉じる",
                        testTag = "share_sheet_close",
                        iconSize = 18.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onDismiss,
                    )
                }

                // Render mode switcher with Safari icons (Live WebView / Reader)
                if (url != START_PAGE_URL) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(tokens.surfaceSecondary)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        RenderMode.entries.forEach { mode ->
                            val selected = mode == renderMode
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) tokens.surface else Color.Transparent)
                                    .testTag("render_mode_${mode.name.lowercase()}")
                                    .clickable {
                                        onSwitchMode(mode)
                                        onDismiss()
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SafariGlyph(
                                    icon = if (mode == RenderMode.LiveWebView) SafariIconType.Globe else SafariIconType.Reader,
                                    tint = if (selected) tokens.accent else tokens.inkSecondary,
                                    size = 15.dp,
                                    glassReflection = false,
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 12.sp,
                                    ),
                                    color = if (selected) tokens.accent else tokens.inkSecondary,
                                )
                            }
                        }
                    }
                }

                // Icon-first Quick Actions Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SheetQuickAction(
                        icon = SafariIconType.Copy,
                        label = "コピー",
                        onClick = {
                            clipboard.setText(AnnotatedString(url))
                            onToast("URLをコピーしました")
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SheetQuickAction(
                        icon = SafariIconType.Search,
                        label = "検索",
                        onClick = onOpenFindOnPage,
                        modifier = Modifier.weight(1f),
                    )
                    SheetQuickAction(
                        icon = if (isDark) SafariIconType.Sun else SafariIconType.Moon,
                        label = if (isDark) "ライト" else "ダーク",
                        onClick = onToggleTheme,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Pending download banner
                if (pendingDownload != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(tokens.surfaceSecondary)
                            .border(0.7.dp, tokens.divider, RoundedCornerShape(18.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SafariGlyph(SafariIconType.Download, tint = tokens.accent, size = 20.dp, glassReflection = false)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pendingDownload.suggestedFileName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "ダウンロード候補",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.inkSecondary,
                            )
                        }
                        SpringGlassIconButton(
                            icon = SafariIconType.Check,
                            contentDescription = "保存する",
                            testTag = "download_confirm_button",
                            tint = tokens.accent,
                            iconSize = 18.dp,
                            onClick = {
                                onDownloadUrl(
                                    pendingDownload.url,
                                    pendingDownload.suggestedFileName,
                                    pendingDownload.mimeType,
                                    pendingDownload.userAgent,
                                )
                                onDismiss()
                            },
                        )
                        SpringGlassIconButton(
                            icon = SafariIconType.Close,
                            contentDescription = "取消",
                            testTag = "download_cancel_button",
                            tint = tokens.inkSecondary,
                            iconSize = 17.dp,
                            onClick = onDismissPendingDownload,
                        )
                    }
                }

                // Action list with dedicated Safari icons
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.58f else 0.84f))
                        .border(0.7.dp, tokens.divider, RoundedCornerShape(20.dp)),
                ) {
                    if (url != START_PAGE_URL) {
                        SheetListItem(
                            icon = SafariIconType.Pin,
                            label = "お気に入りに追加",
                            accent = tokens.inkPrimary,
                            onClick = {
                                onPinFavorite()
                                onDismiss()
                            },
                        )
                        HorizontalDivider(color = tokens.divider)
                    }
                    SheetListItem(
                        icon = if (isBookmarked) SafariIconType.Check else SafariIconType.BookmarkAdd,
                        label = if (isBookmarked) "ブックマーク解除" else "ブックマークに追加",
                        accent = if (isBookmarked) tokens.success else tokens.inkPrimary,
                        onClick = {
                            onToggleBookmark()
                            onDismiss()
                        },
                    )
                    HorizontalDivider(color = tokens.divider)
                    SheetListItem(
                        icon = if (isInReadingList) SafariIconType.Check else SafariIconType.ReadingList,
                        label = if (isInReadingList) "リーディングリストから削除" else "リーディングリストに追加",
                        accent = if (isInReadingList) tokens.success else tokens.inkPrimary,
                        onClick = {
                            onToggleReadingList()
                            onDismiss()
                        },
                    )
                    if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
                        HorizontalDivider(color = tokens.divider)
                        SheetListItem(
                            icon = SafariIconType.ExternalLink,
                            label = "外部ブラウザで開く",
                            accent = tokens.inkPrimary,
                            onClick = {
                                onOpenExternal(url)
                                onDismiss()
                            },
                        )
                        HorizontalDivider(color = tokens.divider)
                        SheetListItem(
                            icon = SafariIconType.Download,
                            label = if (lastDownloadLabel != null) "ダウンロード ($lastDownloadLabel)" else "ダウンロード",
                            accent = tokens.inkPrimary,
                            onClick = {
                                onDownloadUrl(url, null, null, null)
                                onDismiss()
                            },
                        )
                    }
                    HorizontalDivider(color = tokens.divider)
                    SheetListItem(
                        icon = SafariIconType.Reload,
                        label = "ページを再読み込み",
                        accent = tokens.inkPrimary,
                        onClick = {
                            onReload()
                            onDismiss()
                        },
                    )
                }

                // 3-Mode Bar Layout Selector (`Tabs Bottom`, `Tabs Top`, `Tabs Compact`)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(tokens.surfaceSecondary)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val modes = listOf(
                        Triple(BarLayoutMode.Bottom, SafariIconType.DockBottom, "下部"),
                        Triple(BarLayoutMode.Top, SafariIconType.DockTop, "上部"),
                        Triple(BarLayoutMode.Compact, SafariIconType.DockCompact, "コンパクト"),
                    )
                    modes.forEach { (mode, icon, label) ->
                        val selected = mode == barLayoutMode
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) tokens.surface else Color.Transparent)
                                .testTag("bar_layout_${mode.name.lowercase()}")
                                .clickable {
                                    onChangeBarLayoutMode(mode)
                                    onDismiss()
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SafariGlyph(
                                icon = icon,
                                tint = if (selected) tokens.accent else tokens.inkSecondary,
                                size = 15.dp,
                                glassReflection = false,
                            )
                            Spacer(modifier = Modifier.size(5.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 11.5.sp,
                                ),
                                color = if (selected) tokens.accent else tokens.inkSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetQuickAction(
    icon: SafariIconType,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.58f else 0.86f))
            .border(0.7.dp, tokens.divider, RoundedCornerShape(18.dp))
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SafariGlyph(icon = icon, tint = tokens.accent, size = 20.dp, glassReflection = false)
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
            color = tokens.inkPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun SheetListItem(
    icon: SafariIconType,
    label: String,
    accent: Color,
    onClick: () -> Unit,
) {
    val tokens = LocalSafariTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.inkPrimary,
        )
        SafariGlyph(icon = icon, tint = accent, size = 19.dp, glassReflection = false)
    }
}

/**
 * Safari-spec Bookmarks / Reading List / History sheet with vector-icon tabs,
 * Add / Edit / Pin / Reorder / Delete actions, and clean empty states.
 */
@Composable
fun BookmarksHistorySheet(
    bookmarks: List<BookmarkEntry>,
    historyLog: List<HistoryEntry>,
    glassIntensity: Float,
    lowPowerMode: Boolean,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onOpenUrl: (String) -> Unit,
    onAddBookmarkClick: (isReadingList: Boolean) -> Unit,
    onEditBookmarkClick: (BookmarkEntry) -> Unit,
    onPinBookmark: (BookmarkEntry) -> Unit,
    onMoveBookmark: (BookmarkEntry, Int) -> Unit,
    onRemoveBookmark: (BookmarkEntry) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPresented: Boolean = true,
) {
    val tokens = LocalSafariTokens.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }

    BackHandler(enabled = isPresented, onBack = onDismiss)
    LaunchedEffect(isPresented) { visible = isPresented }

    val slide by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
        label = "bookmarks_sheet_slide",
    )

    val tabIcons = listOf(SafariIconType.Bookmarks, SafariIconType.ReadingList, SafariIconType.History)
    val tabLabels = listOf("ブックマーク", "リーディングリスト", "履歴")

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f * slide.coerceIn(0f, 1f)))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LiquidGlassSurface(
            shape = RoundedCornerShape(topStart = tokens.sheetOuterRadius, topEnd = tokens.sheetOuterRadius),
            glassIntensity = glassIntensity,
            lowPowerMode = lowPowerMode,
            elevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 380.dp, max = 580.dp)
                .graphicsLayer {
                    translationY = (1f - slide.coerceIn(0f, 1f)) * size.height
                }
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.5.dp)
                        .clip(CircleShape)
                        .background(tokens.inkTertiary.copy(alpha = 0.45f)),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tabLabels[selectedTab],
                        style = MaterialTheme.typography.headlineMedium,
                        color = tokens.inkPrimary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedTab < 2) {
                            SpringGlassIconButton(
                                icon = SafariIconType.Plus,
                                contentDescription = "追加",
                                testTag = "bm_sheet_add",
                                tint = tokens.inkPrimary,
                                iconSize = 19.dp,
                                onClick = { onAddBookmarkClick(selectedTab == 1) },
                            )
                        } else if (historyLog.isNotEmpty()) {
                            SpringGlassIconButton(
                                icon = SafariIconType.Trash,
                                contentDescription = "履歴を消去",
                                testTag = "bm_sheet_clear_history",
                                tint = tokens.destructive,
                                iconSize = 18.dp,
                                onClick = onClearHistory,
                            )
                        }
                        SpringGlassIconButton(
                            icon = SafariIconType.Check,
                            contentDescription = "完了",
                            testTag = "bm_sheet_done",
                            tint = tokens.accent,
                            iconSize = 20.dp,
                            onClick = onDismiss,
                        )
                    }
                }

                // Icon-first Segmented Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.surfaceSecondary)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    tabIcons.forEachIndexed { idx, icon ->
                        val active = idx == selectedTab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) tokens.surface else Color.Transparent)
                                .semantics { contentDescription = tabLabels[idx] }
                                .testTag("bm_tab_$idx")
                                .clickable { selectedTab = idx },
                            contentAlignment = Alignment.Center,
                        ) {
                            SafariGlyph(
                                icon = icon,
                                tint = if (active) tokens.inkPrimary else tokens.inkSecondary,
                                size = 19.dp,
                                glassReflection = false,
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (selectedTab) {
                        0 -> {
                            val list = bookmarks.filterNot { it.isReadingList }
                            if (list.isEmpty()) {
                                item {
                                    EmptySheetNotice(
                                        icon = SafariIconType.Bookmarks,
                                        message = "ブックマークはありません",
                                    )
                                }
                            } else {
                                itemsIndexed(list, key = { _, it -> "bm-${it.url}" }) { idx, entry ->
                                    BookmarkRow(
                                        entry = entry,
                                        modifier = Modifier.animateItem(),
                                        canMoveUp = idx > 0,
                                        canMoveDown = idx < list.lastIndex,
                                        onOpenUrl = onOpenUrl,
                                        onPin = { onPinBookmark(entry) },
                                        onEdit = { onEditBookmarkClick(entry) },
                                        onMoveUp = { onMoveBookmark(entry, -1) },
                                        onMoveDown = { onMoveBookmark(entry, 1) },
                                        onRemove = { onRemoveBookmark(entry) },
                                    )
                                }
                            }
                        }
                        1 -> {
                            val list = bookmarks.filter { it.isReadingList }
                            if (list.isEmpty()) {
                                item {
                                    EmptySheetNotice(
                                        icon = SafariIconType.ReadingList,
                                        message = "リーディングリストは空です",
                                    )
                                }
                            } else {
                                itemsIndexed(list, key = { _, it -> "rl-${it.url}" }) { idx, entry ->
                                    BookmarkRow(
                                        entry = entry,
                                        modifier = Modifier.animateItem(),
                                        canMoveUp = idx > 0,
                                        canMoveDown = idx < list.lastIndex,
                                        onOpenUrl = onOpenUrl,
                                        onPin = { onPinBookmark(entry) },
                                        onEdit = { onEditBookmarkClick(entry) },
                                        onMoveUp = { onMoveBookmark(entry, -1) },
                                        onMoveDown = { onMoveBookmark(entry, 1) },
                                        onRemove = { onRemoveBookmark(entry) },
                                    )
                                }
                            }
                        }
                        else -> {
                            if (historyLog.isEmpty()) {
                                item {
                                    EmptySheetNotice(
                                        icon = SafariIconType.History,
                                        message = "閲覧履歴はありません",
                                    )
                                }
                            } else {
                                items(historyLog, key = { "hs-${it.url}-${it.visitedAtLabel}" }) { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.58f else 0.88f))
                                            .clickable { onOpenUrl(entry.url) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(tokens.surfaceSecondary),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SafariGlyph(SafariIconType.Globe, tint = tokens.inkSecondary, size = 15.dp, glassReflection = false)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = tokens.inkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = extractHost(entry.url),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tokens.inkSecondary,
                                            )
                                        }
                                        Text(
                                            text = entry.visitedAtLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.inkTertiary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkRow(
    entry: BookmarkEntry,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpenUrl: (String) -> Unit,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    var expandedActions by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.58f else 0.88f))
            .clickable { onOpenUrl(entry.url) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.surfaceSecondary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = entry.host.take(1).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.inkPrimary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SpringGlassIconButton(
                icon = SafariIconType.More,
                contentDescription = "操作",
                testTag = "bm_more_${entry.host}",
                iconSize = 18.dp,
                tint = tokens.inkSecondary,
                onClick = { expandedActions = !expandedActions },
            )
        }
        AnimatedVisibility(visible = expandedActions) {
            Column {
            HorizontalDivider(color = tokens.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpringGlassIconButton(
                    icon = SafariIconType.Pin,
                    contentDescription = "お気に入りにピン止め",
                    testTag = "bm_pin_${entry.host}",
                    iconSize = 17.dp,
                    tint = tokens.inkPrimary,
                    onClick = {
                        onPin()
                        expandedActions = false
                    },
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Edit,
                    contentDescription = "編集",
                    testTag = "bm_edit_${entry.host}",
                    iconSize = 17.dp,
                    tint = tokens.inkPrimary,
                    onClick = {
                        onEdit()
                        expandedActions = false
                    },
                )
                SpringGlassIconButton(
                    icon = SafariIconType.ArrowUp,
                    contentDescription = "上へ移動",
                    testTag = "bm_up_${entry.host}",
                    enabled = canMoveUp,
                    iconSize = 17.dp,
                    tint = tokens.inkPrimary,
                    onClick = onMoveUp,
                )
                SpringGlassIconButton(
                    icon = SafariIconType.ArrowDown,
                    contentDescription = "下へ移動",
                    testTag = "bm_down_${entry.host}",
                    enabled = canMoveDown,
                    iconSize = 17.dp,
                    tint = tokens.inkPrimary,
                    onClick = onMoveDown,
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Trash,
                    contentDescription = "削除",
                    testTag = "bm_del_${entry.host}",
                    iconSize = 17.dp,
                    tint = tokens.destructive,
                    onClick = onRemove,
                )
            }
            }
        }
    }
}

@Composable
private fun EmptySheetNotice(
    icon: SafariIconType,
    message: String,
) {
    val tokens = LocalSafariTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SafariGlyph(icon = icon, tint = tokens.inkTertiary, size = 26.dp, glassReflection = false)
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.inkTertiary,
        )
    }
}

/**
 * Clean reusable dialog for adding/editing Favorites, Bookmarks, or Reading List entries.
 */
@Composable
fun LinkEditorDialog(
    dialogTitle: String,
    initialTitle: String,
    initialUrl: String,
    onSave: (title: String, url: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    SafariPrompt(
        title = dialogTitle,
        onDismiss = onDismiss,
        confirmLabel = "保存",
        confirmEnabled = url.trim().let { it.isNotEmpty() && it != "https://" && it != "http://" },
        onConfirm = { onSave(title, url) },
    ) {
        SafariPromptField("タイトル", title, { title = it }, tag = "link_editor_title")
        SafariPromptField("URL", url, { url = it }, KeyboardType.Uri, "link_editor_url")
    }
}

@Composable
fun SitePermissionDialog(
    permission: PendingSitePermission,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val (origin, detail) = when (permission) {
        is PendingSitePermission.WebMedia -> {
            val labels = permission.resources.mapNotNull {
                when {
                    it.contains("VIDEO", true) -> "カメラ"
                    it.contains("AUDIO", true) -> "マイク"
                    else -> null
                }
            }.distinct().ifEmpty { listOf("メディアデバイス") }
            permission.origin to "「${labels.joinToString("・")}」へのアクセスを求めています。"
        }
        is PendingSitePermission.Geolocation -> permission.origin to "現在地情報へのアクセスを求めています。"
    }
    SafariPrompt(title = origin, message = detail, confirmLabel = "許可",
        cancelLabel = "許可しない", onConfirm = onAllow, onDismiss = onDeny)
}
