package com.example.ui.components

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BookmarkEntry
import com.example.data.DemoPage
import com.example.data.DemoPageCatalog
import com.example.data.FavoriteTile
import com.example.data.HistoryEntry
import com.example.data.PrivacyStats
import com.example.data.RenderMode
import com.example.data.START_PAGE_URL
import com.example.data.TabSnapshot
import com.example.engine.WebKitPageController
import com.example.data.extractHost
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.icons.SpringGlassIconButton
import com.example.ui.theme.LocalSafariTokens
import com.example.ui.theme.SafariFontFamily

@Composable
fun BrowserPageViewport(
    tabId: String,
    url: String,
    webViewEpoch: Int,
    renderMode: RenderMode,
    isPrivate: Boolean,
    fallbackReason: String?,
    favorites: List<FavoriteTile>,
    bookmarks: List<BookmarkEntry>,
    historyLog: List<HistoryEntry>,
    privacyStats: PrivacyStats,
    scrollState: ScrollState,
    findQuery: String,
    topPadding: Dp,
    bottomPadding: Dp,
    webViewController: WebKitPageController,
    onOpenUrl: (String) -> Unit,
    onFocusSearch: () -> Unit,
    onAddFavoriteClick: () -> Unit,
    onEditFavoriteClick: (FavoriteTile) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onMoveFavorite: (String, Int) -> Unit,
    onRetryLiveWebView: () -> Unit,
    onExternalProgress: (Int) -> Unit,
    onWebPageStarted: (String) -> Unit,
    onWebPageFinished: (String, Boolean, Boolean) -> Unit,
    onWebTitleReceived: (String?, String?) -> Unit,
    onWebError: (String, Int, String) -> Unit,
    onOpenExternalIntent: (String) -> Unit,
    onWebScrollChanged: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        url == START_PAGE_URL -> {
            StartPageContent(
                isPrivate = isPrivate,
                favorites = favorites,
                bookmarks = bookmarks,
                historyLog = historyLog,
                privacyStats = privacyStats,
                scrollState = scrollState,
                topPadding = topPadding,
                bottomPadding = bottomPadding,
                onOpenUrl = onOpenUrl,
                onFocusSearch = onFocusSearch,
                onAddFavoriteClick = onAddFavoriteClick,
                onEditFavoriteClick = onEditFavoriteClick,
                onRemoveFavorite = onRemoveFavorite,
                onMoveFavorite = onMoveFavorite,
                modifier = modifier,
            )
        }
        renderMode == RenderMode.LiveWebView -> {
            if (isPrivate) {
                Box(modifier.fillMaxSize().background(LocalSafariTokens.current.privateCanvas).padding(top = topPadding, bottom = bottomPadding),
                    contentAlignment = Alignment.Center) {
                    Text("WebKitプレビューではプライベートブラウズを使用できません。", color = Color.White,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                }
            } else {
                WpeLiveContent(
                    tabId = tabId, url = url, epoch = webViewEpoch, controller = webViewController,
                    onStarted = onWebPageStarted, onFinished = onWebPageFinished,
                    onProgress = onExternalProgress, onTitle = onWebTitleReceived,
                    onError = onWebError, onScroll = onWebScrollChanged,
                    modifier = modifier.padding(top = topPadding),
                )
            }
        }
        else -> {
            val page = remember(url, fallbackReason) {
                DemoPageCatalog.offlineFallbackPage(url, fallbackReason)
            }
            ReaderFallbackContent(
                page = page,
                fallbackReason = fallbackReason,
                scrollState = scrollState,
                findQuery = findQuery,
                topPadding = topPadding,
                bottomPadding = bottomPadding,
                onRetryWebView = onRetryLiveWebView,
                onOpenExternal = { onOpenExternalIntent(url) },
                onBackHome = { onOpenUrl(START_PAGE_URL) },
                modifier = modifier,
            )
        }
    }
}

/**
 * Safari-spec Start Page:
 * - Clean neutral canvas (zero pre-seeded vendor bookmarks or fake hero banners)
 * - Favorites grid with icon-driven Add / Edit / Reorder / Delete controls
 * - Real Privacy Report summary card (HTTPS upgrades & blocked SSL/403 counts)
 * - Reading List & Bookmarks preview with Safari vector glyphs
 * - Recent History section
 */
@Composable
fun StartPageContent(
    isPrivate: Boolean,
    favorites: List<FavoriteTile>,
    bookmarks: List<BookmarkEntry>,
    historyLog: List<HistoryEntry>,
    privacyStats: PrivacyStats,
    scrollState: ScrollState,
    topPadding: Dp,
    bottomPadding: Dp,
    onOpenUrl: (String) -> Unit,
    onFocusSearch: () -> Unit,
    onAddFavoriteClick: () -> Unit,
    onEditFavoriteClick: (FavoriteTile) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onMoveFavorite: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    var editingFavorites by remember { mutableStateOf(false) }

    val bgColor = if (isPrivate) tokens.privateCanvas else tokens.canvas
    val cardColor = if (isPrivate) tokens.privateSurface else tokens.surface
    val primaryInk = if (isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary
    val secondaryInk = if (isPrivate) Color(0xFFAEAEB6) else tokens.inkSecondary

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .verticalScroll(scrollState)
            .padding(
                top = topPadding + 14.dp,
                bottom = bottomPadding + 32.dp,
                start = tokens.screenHorizontalPadding,
                end = tokens.screenHorizontalPadding,
            ),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Private Mode notice banner (MaterialGlass card)
        if (isPrivate) {
            MaterialGlassCard(
                shape = RoundedCornerShape(tokens.cardRadius),
                isPrivate = true,
                elevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0x22FFFFFF)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SafariGlyph(SafariIconType.PrivateMode, tint = primaryInk, size = 21.dp, glassReflection = false)
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "プライベートブラウズ",
                            style = MaterialTheme.typography.titleLarge,
                            color = primaryInk,
                        )
                        Text(
                            text = "閲覧履歴・タブ状態・検索候補は端末に保存されません。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryInk,
                        )
                    }
                }
            }
        }

        // Favorites section header with icon buttons (Plus & Edit/Done)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SafariGlyph(SafariIconType.Pin, tint = primaryInk, size = 17.dp, glassReflection = false)
                    Text(
                        text = "お気に入り",
                        style = MaterialTheme.typography.titleLarge,
                        color = primaryInk,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpringGlassIconButton(
                        icon = SafariIconType.Plus,
                        contentDescription = "お気に入りを追加",
                        testTag = "start_add_favorite",
                        tint = primaryInk,
                        iconSize = 19.dp,
                        onClick = onAddFavoriteClick,
                    )
                    if (favorites.isNotEmpty()) {
                        SpringGlassIconButton(
                            icon = if (editingFavorites) SafariIconType.Check else SafariIconType.Edit,
                            contentDescription = if (editingFavorites) "編集を完了" else "お気に入りを編集",
                            testTag = "start_edit_favorites",
                            tint = if (editingFavorites) tokens.accent else secondaryInk,
                            iconSize = 18.dp,
                            onClick = { editingFavorites = !editingFavorites },
                        )
                    }
                }
            }

            if (favorites.isEmpty()) {
                // Clean honest empty state with icon + add trigger (MaterialGlass)
                MaterialGlassCard(
                    shape = RoundedCornerShape(tokens.cardRadius),
                    isPrivate = isPrivate,
                    elevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddFavoriteClick),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 26.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isPrivate) Color(0x1EFFFFFF) else tokens.surfaceSecondary),
                            contentAlignment = Alignment.Center,
                        ) {
                            SafariGlyph(SafariIconType.BookmarkAdd, tint = secondaryInk, size = 21.dp, glassReflection = false)
                        }
                        Text(
                            text = "お気に入りはまだ登録されていません",
                            style = MaterialTheme.typography.titleMedium,
                            color = primaryInk,
                        )
                        Text(
                            text = "タップしてよく使うサイトを追加できます",
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryInk,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    favorites.chunked(4).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { tile ->
                                FavoriteTileCard(
                                    tile = tile,
                                    isPrivate = isPrivate,
                                    editing = editingFavorites,
                                    onClick = {
                                        if (editingFavorites) onEditFavoriteClick(tile)
                                        else onOpenUrl(tile.url)
                                    },
                                    onMovePrev = { onMoveFavorite(tile.id, -1) },
                                    onMoveNext = { onMoveFavorite(tile.id, 1) },
                                    onDelete = { onRemoveFavorite(tile.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(4 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Real Privacy Report card (MaterialGlass, strictly factual counters — no mock tracker numbers)
        MaterialGlassCard(
            shape = RoundedCornerShape(tokens.cardRadius),
            isPrivate = isPrivate,
            elevation = 5.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isPrivate) Color(0x1EFFFFFF) else tokens.surfaceSecondary),
                    contentAlignment = Alignment.Center,
                ) {
                    SafariGlyph(SafariIconType.Shield, tint = primaryInk, size = 21.dp, glassReflection = false)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "プライバシーレポート",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = primaryInk,
                    )
                    Text(
                        text = "HTTPS強制と危険な接続の遮断を常時有効にしています",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = secondaryInk,
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${privacyStats.httpsUpgrades}",
                        style = MaterialTheme.typography.titleLarge,
                        color = primaryInk,
                    )
                    Text(
                        text = "保護・遮断 ${privacyStats.blockedConnections}",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk,
                    )
                }
            }
        }

        // Reading List & Bookmarks preview
        val readingList = bookmarks.filter { it.isReadingList }.take(4)
        if (readingList.isNotEmpty()) {
            StartPageLinkSection(
                icon = SafariIconType.ReadingList,
                title = "リーディングリスト",
                items = readingList,
                isPrivate = isPrivate,
                onOpenUrl = onOpenUrl,
            )
        }

        val savedBookmarks = bookmarks.filterNot { it.isReadingList }.take(4)
        if (savedBookmarks.isNotEmpty()) {
            StartPageLinkSection(
                icon = SafariIconType.Bookmarks,
                title = "ブックマーク",
                items = savedBookmarks,
                isPrivate = isPrivate,
                onOpenUrl = onOpenUrl,
            )
        }

        // Recent History
        if (!isPrivate && historyLog.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SafariGlyph(SafariIconType.History, tint = primaryInk, size = 17.dp, glassReflection = false)
                    Text(
                        text = "最近の履歴",
                        style = MaterialTheme.typography.titleLarge,
                        color = primaryInk,
                    )
                }
                MaterialGlassCard(
                    shape = RoundedCornerShape(tokens.cardRadius),
                    isPrivate = isPrivate,
                    elevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        historyLog.take(5).forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenUrl(entry.url) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isPrivate) Color(0x28FFFFFF) else tokens.surfaceSecondary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SafariGlyph(SafariIconType.Globe, tint = secondaryInk, size = 15.dp, glassReflection = false)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = primaryInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = extractHost(entry.url),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = entry.visitedAtLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondaryInk,
                                )
                            }
                            if (idx < historyLog.take(5).lastIndex) {
                                HorizontalDivider(color = tokens.divider, modifier = Modifier.padding(start = 58.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartPageLinkSection(
    icon: SafariIconType,
    title: String,
    items: List<BookmarkEntry>,
    isPrivate: Boolean,
    onOpenUrl: (String) -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val cardColor = if (isPrivate) tokens.privateSurface else tokens.surface
    val primaryInk = if (isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary
    val secondaryInk = if (isPrivate) Color(0xFFAEAEB6) else tokens.inkSecondary

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SafariGlyph(icon, tint = primaryInk, size = 17.dp, glassReflection = false)
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = primaryInk,
            )
        }
        MaterialGlassCard(
            shape = RoundedCornerShape(tokens.cardRadius),
            isPrivate = isPrivate,
            elevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                items.forEachIndexed { idx, entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenUrl(entry.url) }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isPrivate) Color(0x28FFFFFF) else tokens.surfaceSecondary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = entry.host.take(1).uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryInk,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.host,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        SafariGlyph(SafariIconType.Forward, tint = secondaryInk, size = 15.dp, glassReflection = false)
                    }
                    if (idx < items.lastIndex) {
                        HorizontalDivider(color = tokens.divider, modifier = Modifier.padding(start = 58.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun FavoriteTileCard(
    tile: FavoriteTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrivate: Boolean = false,
    editing: Boolean = false,
    onMovePrev: () -> Unit = {},
    onMoveNext: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val tokens = LocalSafariTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.88f, stiffness = 500f),
        label = "favorite_press",
    )
    val tileSurface = if (isPrivate) tokens.privateSurface else tokens.surface
    val labelInk = if (isPrivate) Color(0xFFE5E5EA) else tokens.inkPrimary

    Column(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale.coerceIn(0.9f, 1.05f); scaleY = scaleX }
            .clip(RoundedCornerShape(tokens.innerTileRadius))
            .testTag("favorite_tile_${tile.id}")
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            MaterialGlassCard(
                shape = RoundedCornerShape(16.dp),
                isPrivate = isPrivate,
                elevation = 4.dp,
                modifier = Modifier.size(58.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tile.monogram,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = labelInk,
                    )
                }
            }
            if (editing) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .minimumInteractiveComponentSize()
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(tokens.destructive)
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    SafariGlyph(SafariIconType.Close, tint = Color.White, size = 12.dp, glassReflection = false)
                }
            }
        }
        Text(
            text = tile.label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
            color = labelInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (editing) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(tokens.surfaceSecondary)
                        .clickable(onClick = onMovePrev),
                    contentAlignment = Alignment.Center,
                ) {
                    SafariGlyph(SafariIconType.Back, tint = tokens.inkPrimary, size = 12.dp, glassReflection = false)
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(tokens.surfaceSecondary)
                        .clickable(onClick = onMoveNext),
                    contentAlignment = Alignment.Center,
                ) {
                    SafariGlyph(SafariIconType.Forward, tint = tokens.inkPrimary, size = 12.dp, glassReflection = false)
                }
            }
        }
    }
}

@Composable
private fun ReaderFallbackContent(
    page: DemoPage,
    fallbackReason: String?,
    scrollState: ScrollState,
    findQuery: String,
    topPadding: Dp,
    bottomPadding: Dp,
    onRetryWebView: () -> Unit,
    onOpenExternal: () -> Unit,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val paperBg = if (tokens.isDark) Color(0xFF121214) else Color(0xFFFAF8F4)
    val ink = if (tokens.isDark) Color(0xFFECEAE4) else Color(0xFF1C1B19)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(paperBg)
            .verticalScroll(scrollState)
            .padding(
                top = topPadding + 18.dp,
                start = 24.dp,
                end = 24.dp,
                bottom = bottomPadding + 48.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(tokens.cardRadius))
                .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.78f else 0.96f))
                .border(0.7.dp, tokens.divider, RoundedCornerShape(tokens.cardRadius))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SafariGlyph(
                    icon = if (!fallbackReason.isNullOrBlank()) SafariIconType.Alert else SafariIconType.Reader,
                    tint = if (!fallbackReason.isNullOrBlank()) tokens.warning else ink,
                    size = 20.dp,
                    glassReflection = false,
                )
                Text(
                    text = if (!fallbackReason.isNullOrBlank()) "接続できませんでした" else "リーダー／フォールバック表示",
                    style = MaterialTheme.typography.titleLarge,
                    color = ink,
                )
            }
            Text(
                text = fallbackReason ?: page.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.inkSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = onRetryWebView,
                    shape = CircleShape,
                    color = tokens.accent,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SafariGlyph(SafariIconType.Reload, tint = tokens.onAccent, size = 15.dp, glassReflection = false)
                        Text(text = "再試行", style = MaterialTheme.typography.labelLarge, color = tokens.onAccent)
                    }
                }
                Surface(
                    onClick = onOpenExternal,
                    shape = CircleShape,
                    color = tokens.surfaceSecondary,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SafariGlyph(SafariIconType.ExternalLink, tint = tokens.inkPrimary, size = 15.dp, glassReflection = false)
                        Text(text = "外部", style = MaterialTheme.typography.labelLarge, color = tokens.inkPrimary)
                    }
                }
                Surface(
                    onClick = onBackHome,
                    shape = CircleShape,
                    color = tokens.surfaceSecondary,
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        SafariGlyph(SafariIconType.Home, tint = tokens.inkPrimary, size = 16.dp, glassReflection = false)
                    }
                }
            }
        }

        Text(
            text = highlightQuery(page.title, findQuery),
            style = MaterialTheme.typography.displayLarge,
            color = ink,
        )
        HorizontalDivider(color = tokens.divider)

        page.sections.forEach { section ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = highlightQuery(section.heading, findQuery),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = SafariFontFamily),
                    color = ink,
                )
                Text(
                    text = highlightQuery(section.body, findQuery),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                    color = ink.copy(alpha = 0.88f),
                )
                if (section.specPairs.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.innerTileRadius))
                            .background(tokens.surface)
                            .border(0.6.dp, tokens.divider, RoundedCornerShape(tokens.innerTileRadius))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        section.specPairs.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(text = k, style = MaterialTheme.typography.bodyMedium, color = tokens.inkSecondary)
                                Text(
                                    text = v,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Authentic Tab Preview card rendering ONLY the tab's real captured WebView snapshot Bitmap
 * (strictly matched by tabId + url). Never reuses fixed hero artwork or another tab's pixels.
 */
@Composable
fun PagePreviewCardContent(
    url: String,
    isPrivate: Boolean,
    snapshot: TabSnapshot? = null,
    titleOverride: String? = null,
    favicon: Bitmap? = null,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val bgColor = if (isPrivate) tokens.privateSurface else tokens.surface
    val primaryInk = if (isPrivate) Color(0xFFF5F5F7) else tokens.inkPrimary
    val secondaryInk = if (isPrivate) Color(0xFFAEAEB6) else tokens.inkSecondary

    when {
        url == START_PAGE_URL -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(if (isPrivate) tokens.privateCanvas else tokens.canvas),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SafariGlyph(
                        icon = if (isPrivate) SafariIconType.PrivateMode else SafariIconType.Home,
                        tint = secondaryInk,
                        size = 28.dp,
                        glassReflection = false,
                    )
                    Text(
                        text = if (isPrivate) "プライベート" else "スタートページ",
                        style = MaterialTheme.typography.titleMedium,
                        color = primaryInk,
                    )
                }
            }
        }
        snapshot != null && !snapshot.bitmap.isRecycled && snapshot.url == url -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(bgColor),
            ) {
                Image(
                    bitmap = snapshot.bitmap.asImageBitmap(),
                    contentDescription = titleOverride ?: extractHost(url),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (favicon != null) {
                            Image(
                                bitmap = favicon.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                            )
                        } else {
                            SafariGlyph(SafariIconType.Globe, tint = Color.White, size = 12.dp, glassReflection = false)
                        }
                        Text(
                            text = extractHost(url),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        else -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .background(bgColor)
                    .padding(14.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (favicon != null) {
                    Image(
                        bitmap = favicon.asImageBitmap(),
                        contentDescription = extractHost(url),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPrivate) Color(0x22FFFFFF) else tokens.surfaceSecondary),
                        contentAlignment = Alignment.Center,
                    ) {
                        SafariGlyph(
                            icon = SafariIconType.Globe,
                            tint = secondaryInk,
                            size = 20.dp,
                            glassReflection = false,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = titleOverride?.takeIf { it.isNotBlank() } ?: extractHost(url),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
                    color = primaryInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = extractHost(url),
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun highlightQuery(text: String, query: String): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    val regex = Regex.escape(q).toRegex(RegexOption.IGNORE_CASE)
    return buildAnnotatedString {
        append(text)
        regex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(
                    background = Color(0xFFFFE566),
                    color = Color(0xFF111113),
                    fontWeight = FontWeight.SemiBold,
                ),
                start = match.range.first,
                end = match.range.last + 1,
            )
        }
    }
}
