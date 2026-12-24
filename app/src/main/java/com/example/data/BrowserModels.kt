package com.example.data

import android.net.Uri
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class TabGroup(val displayName: String, val isPrivate: Boolean = false) {
    Personal("個人"),
    Work("仕事・調査"),
    Private("プライベート", isPrivate = true),
}

enum class RenderMode(val label: String) {
    LiveWebView("Web"),
    Reader("リーダー"),
}

enum class TabSwitcherLayout(val label: String) {
    Grid("グリッド"),
    Stack("スタック"),
}

enum class BarLayoutMode(val label: String) {
    Bottom("下部"),
    Top("上部"),
    Compact("コンパクト"),
}

enum class WebFormInputType(val label: String) {
    Text("テキスト"),
    Email("メール"),
    Url("URL"),
    Search("検索"),
    Number("数値"),
    Decimal("小数"),
    Phone("電話"),
    Date("日付"),
    Time("時刻"),
    DateTime("日時"),
}

@Immutable
data class FocusedWebInput(
    val type: WebFormInputType,
    val inputMode: String = "",
    val value: String = "",
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
)

@Immutable
data class WebDateTimePickerRequest(
    val mode: WebFormInputType,
    val currentValue: String,
    val label: String,
)

sealed interface PageLoadState {
    data object Idle : PageLoadState
    data class Loading(val progress: Float) : PageLoadState
    data object Loaded : PageLoadState
    data class Error(
        val url: String,
        val code: Int,
        val description: String,
        val isBlockedOrOffline: Boolean = true,
    ) : PageLoadState
}

sealed interface PendingSitePermission {
    data class WebMedia(
        val origin: String,
        val resources: List<String>,
        val request: PermissionRequest,
    ) : PendingSitePermission

    data class Geolocation(
        val origin: String,
        val callback: GeolocationPermissions.Callback,
    ) : PendingSitePermission
}

@Immutable
data class PrivacyStats(
    val httpsUpgrades: Int = 0,
    val blockedConnections: Int = 0,
)

@Immutable
data class DownloadItem(
    val url: String,
    val suggestedFileName: String,
    val mimeType: String? = null,
    val contentDisposition: String? = null,
    val userAgent: String? = null,
    val contentLength: Long = -1L,
    val enqueuedAtLabel: String = "たった今",
)

@Immutable
data class ArticleSection(
    val heading: String,
    val body: String,
    val pullQuote: String? = null,
    val specPairs: List<Pair<String, String>> = emptyList(),
    val linkUrl: String? = null,
    val linkLabel: String? = null,
)

@Immutable
data class DemoPage(
    val url: String,
    val host: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val readTime: String,
    val author: String,
    val themeColor: Color,
    val accentColor: Color,
    val sections: List<ArticleSection>,
)

@Immutable
data class FavoriteTile(
    val id: String,
    val label: String,
    val url: String,
    val host: String,
    val monogram: String,
    val neutralTint: Color = Color(0xFF3A3A3E),
)

@Immutable
data class HistoryEntry(
    val url: String,
    val title: String,
    val visitedAtLabel: String,
    val themeColor: Color,
)

@Immutable
data class BookmarkEntry(
    val url: String,
    val title: String,
    val host: String,
    val isReadingList: Boolean = false,
    val themeColor: Color = Color(0xFF3A3A3E),
)

@Immutable
data class BrowserTab(
    val id: String,
    val group: TabGroup,
    val history: List<String>,
    val historyIndex: Int,
    val renderMode: RenderMode = RenderMode.LiveWebView,
    val scrollPositionPx: Int = 0,
    val pageTitle: String? = null,
    val themeColorArgb: Int? = null,
    val webCanGoBack: Boolean = false,
    val webCanGoForward: Boolean = false,
    val fallbackReason: String? = null,
    val parentTabId: String? = null,
    val isPopup: Boolean = false,
) {
    val currentUrl: String
        get() = history.getOrElse(historyIndex) { START_PAGE_URL }

    val canGoBack: Boolean
        get() = if (renderMode == RenderMode.LiveWebView && currentUrl != START_PAGE_URL) {
            webCanGoBack || historyIndex > 0
        } else {
            historyIndex > 0
        }

    val canGoForward: Boolean
        get() = if (renderMode == RenderMode.LiveWebView && currentUrl != START_PAGE_URL) {
            webCanGoForward || historyIndex < history.lastIndex
        } else {
            historyIndex < history.lastIndex
        }

    val previousUrl: String? get() = history.getOrNull(historyIndex - 1)
    val nextUrl: String? get() = history.getOrNull(historyIndex + 1)
}

sealed class ResolvedNavigation {
    data class Target(
        val url: String,
        val defaultMode: RenderMode,
        val isSearchQuery: Boolean,
        val wasHttpsUpgraded: Boolean = false,
    ) : ResolvedNavigation()
}

const val START_PAGE_URL = "safari://start"
private const val SEARCH_ENGINE_BASE = "https://www.google.com/search?q="

/**
 * Classifies omnibox input strictly for real web browsing:
 *  - safari://start -> Start Page
 *  - http(s)://... -> LiveWebView (plain http upgraded to https)
 *  - domain.tld/... -> https://domain.tld/... in LiveWebView
 *  - search keywords -> Google Search HTTPS query in LiveWebView
 */
fun resolveNavigationInput(rawInput: String): ResolvedNavigation.Target {
    val trimmed = rawInput.trim()
    if (trimmed.equals(START_PAGE_URL, ignoreCase = true)) {
        return ResolvedNavigation.Target(START_PAGE_URL, RenderMode.LiveWebView, false)
    }

    val hasScheme = trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    if (hasScheme) {
        val upgraded = trimmed.startsWith("http://", ignoreCase = true)
        val safeUrl = if (upgraded) {
            "https://" + trimmed.substring(7)
        } else trimmed
        return ResolvedNavigation.Target(
            url = safeUrl,
            defaultMode = RenderMode.LiveWebView,
            isSearchQuery = false,
            wasHttpsUpgraded = upgraded,
        )
    }

    val looksLikeHost = !trimmed.contains(" ") &&
        !trimmed.contains("　") &&
        Regex("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d+)?(/.*)?$").matches(trimmed)

    if (looksLikeHost) {
        return ResolvedNavigation.Target(
            url = "https://$trimmed",
            defaultMode = RenderMode.LiveWebView,
            isSearchQuery = false,
        )
    }

    val encoded = Uri.encode(trimmed)
    return ResolvedNavigation.Target(
        url = "$SEARCH_ENGINE_BASE$encoded",
        defaultMode = RenderMode.LiveWebView,
        isSearchQuery = true,
    )
}

fun extractHost(url: String): String {
    if (url == START_PAGE_URL) return "スタートページ"
    return runCatching {
        Uri.parse(url).host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
    }.getOrNull()
        ?: url
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore("/")
            .ifBlank { url }
}

/** Build a crisp 1-2 character Safari monogram from a site title or hostname. */
fun buildSiteMonogram(label: String, host: String): String {
    val clean = label.trim().ifEmpty { host.trim() }
    if (clean.isEmpty()) return "?"
    val parts = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
    return if (parts.size >= 2 && parts[0][0].isLetterOrDigit() && parts[1][0].isLetterOrDigit()) {
        "${parts[0][0].uppercaseChar()}${parts[1][0].uppercaseChar()}"
    } else {
        clean.take(1).uppercase()
    }
}

/** Clean default favorites: ZERO pre-seeded Apple / developer / vendor links. */
fun defaultFavorites(): List<FavoriteTile> = emptyList()

/** Keep app's start-page sentinel while respecting WebView's actual Back/Forward index. */
internal fun reconcileWebHistory(
    oldHistory: List<String>, oldIndex: Int, nativeUrls: List<String>, nativeIndex: Int, currentUrl: String,
): Pair<List<String>, Int> {
    if (!currentUrl.startsWith("http")) return oldHistory to oldIndex
    // A cold/restored WebView may have only one native entry; preserve app-level history.
    if (nativeUrls.size <= 1 && oldHistory.getOrNull(oldIndex) == currentUrl) return oldHistory to oldIndex
    if (nativeIndex in nativeUrls.indices && nativeUrls[nativeIndex] == currentUrl) {
        val valid = nativeUrls.withIndex().filter { it.value.startsWith("http") }
        val prefix = if (oldHistory.firstOrNull() == START_PAGE_URL) listOf(START_PAGE_URL) else emptyList()
        val index = prefix.size + valid.count { it.index < nativeIndex }
        return (prefix + valid.map { it.value }) to index
    }
    if (oldHistory.getOrNull(oldIndex) == currentUrl) return oldHistory to oldIndex
    val next = oldHistory.take((oldIndex + 1).coerceAtLeast(0)) + currentUrl
    return next to next.lastIndex
}
