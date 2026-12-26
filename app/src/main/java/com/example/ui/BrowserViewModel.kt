package com.example.ui

import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.BarLayoutMode
import com.example.data.BookmarkEntry
import com.example.data.BrowserPersistence
import com.example.data.BrowserTab
import com.example.data.DemoPage
import com.example.data.DemoPageCatalog
import com.example.data.DownloadItem
import com.example.data.FavoriteTile
import com.example.data.FocusedWebInput
import com.example.data.HistoryEntry
import com.example.data.PageLoadState
import com.example.data.PendingSitePermission
import com.example.data.PersistedBrowserSnapshot
import com.example.data.PrivacyStats
import com.example.data.RenderMode
import com.example.data.START_PAGE_URL
import com.example.data.TabGroup
import com.example.data.TabSnapshotCache
import com.example.data.TabSwitcherLayout
import com.example.data.WebDateTimePickerRequest
import com.example.engine.WebKitPageController
import com.example.data.buildSiteMonogram
import com.example.data.defaultFavorites
import com.example.data.extractHost
import com.example.data.resolveNavigationInput
import com.example.data.reconcileWebHistory
import com.example.motion.MotionDebugState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.UUID

@Immutable
data class BrowserUiState(
    val tabs: List<BrowserTab> = listOf(
        BrowserTab(
            id = "tab-home",
            group = TabGroup.Personal,
            history = listOf(START_PAGE_URL),
            historyIndex = 0,
        ),
        BrowserTab(
            id = "tab-private",
            group = TabGroup.Private,
            history = listOf(START_PAGE_URL),
            historyIndex = 0,
        ),
    ),
    val activeTabId: String = "tab-home",
    val activeGroup: TabGroup = TabGroup.Personal,
    val tabSwitcherLayout: TabSwitcherLayout = TabSwitcherLayout.Grid,
    val barLayoutMode: BarLayoutMode = BarLayoutMode.Compact,
    val favorites: List<FavoriteTile> = defaultFavorites(),
    val bookmarks: List<BookmarkEntry> = DemoPageCatalog.initialBookmarks(),
    val historyLog: List<HistoryEntry> = DemoPageCatalog.initialHistory(),
    val privacyStats: PrivacyStats = PrivacyStats(),
    val isLoading: Boolean = false,
    val loadProgress: Float = 0f,
    val showProgressBar: Boolean = false,
    val pageLoadState: PageLoadState = PageLoadState.Idle,
    val webViewEpoch: Int = 0,
    val isTabSwitcherOpen: Boolean = false,
    val isAddressBarExpanded: Boolean = false,
    val isFindBarOpen: Boolean = false,
    val findQuery: String = "",
    val findMatchIndex: Int = 0,
    val webFindMatchCount: Int = 0,
    val isShareSheetOpen: Boolean = false,
    val isBookmarksSheetOpen: Boolean = false,
    val darkThemeOverride: Boolean? = null,
    val pendingDownload: DownloadItem? = null,
    val lastDownloadLabel: String? = null,
    val toastMessage: String? = null,
    /** Developer motion inspector: strictly excluded in release builds & hidden by default in debug */
    val developerPanelVisible: Boolean = false,
    val motionDebug: MotionDebugState = MotionDebugState(),
) {
    val groupTabs: List<BrowserTab>
        get() = tabs.filter { it.group == activeGroup }

    val activeTab: BrowserTab
        get() = tabs.firstOrNull { it.id == activeTabId }
            ?: groupTabs.firstOrNull()
            ?: tabs.first()

    val currentPage: DemoPage?
        get() = if (activeTab.currentUrl == START_PAGE_URL) null
        else DemoPageCatalog.offlineFallbackPage(activeTab.currentUrl, activeTab.fallbackReason)

    val findMatchCount: Int
        get() {
            val q = findQuery.trim()
            if (q.isEmpty()) return 0
            if (activeTab.renderMode == RenderMode.LiveWebView) {
                return webFindMatchCount
            }
            val page = currentPage ?: return 0
            val text = buildString {
                append(page.title).append('\n')
                append(page.subtitle).append('\n')
                page.sections.forEach { sec ->
                    append(sec.heading).append('\n')
                    append(sec.body).append('\n')
                }
            }
            return Regex.escape(q).toRegex(RegexOption.IGNORE_CASE).findAll(text).count()
        }

    fun isBookmarked(url: String): Boolean =
        bookmarks.any { it.url == url && !it.isReadingList }

    fun isInReadingList(url: String): Boolean =
        bookmarks.any { it.url == url && it.isReadingList }

    fun themeColorFor(url: String, defaultColor: Color): Color {
        if (url == START_PAGE_URL) return defaultColor
        val tab = tabs.firstOrNull { it.currentUrl == url }
        val extracted = tab?.themeColorArgb
        return if (extracted != null) Color(extracted) else defaultColor
    }
}

class BrowserViewModel(application: Application) : AndroidViewModel(application) {
    private val persistence = BrowserPersistence(application)
    val webViewController = WebKitPageController()
    val snapshotCache = TabSnapshotCache()

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _favicons = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val favicons: StateFlow<Map<String, Bitmap>> = _favicons.asStateFlow()

    private val _pendingSitePermission = MutableStateFlow<PendingSitePermission?>(null)
    val pendingSitePermission: StateFlow<PendingSitePermission?> = _pendingSitePermission.asStateFlow()

    private val _focusedWebInput = MutableStateFlow<FocusedWebInput?>(null)
    val focusedWebInput: StateFlow<FocusedWebInput?> = _focusedWebInput.asStateFlow()

    private val _dateTimePickerRequest = MutableStateFlow<WebDateTimePickerRequest?>(null)
    val dateTimePickerRequest: StateFlow<WebDateTimePickerRequest?> = _dateTimePickerRequest.asStateFlow()

    private var toastJob: Job? = null
    private var persistJob: Job? = null

    init {
        // A dead network process or missing callback must not leave the chrome
        // showing a permanent progress bar. Never call a possibly stuck native
        // engine synchronously from this watchdog.
        viewModelScope.launch {
            uiState.map { state ->
                if (state.isLoading && state.activeTab.renderMode == RenderMode.LiveWebView)
                    Triple(state.activeTab.id, state.activeTab.currentUrl, state.webViewEpoch)
                else null
            }.distinctUntilChanged().collectLatest { request ->
                if (request == null) return@collectLatest
                com.example.engine.StartupDiagnostics.mark(application, "WebKit navigation loading")
                delay(45_000L)
                val state = uiState.value
                if (state.isLoading && request == Triple(state.activeTab.id, state.activeTab.currentUrl, state.webViewEpoch)) {
                    com.example.engine.StartupDiagnostics.mark(application, "WebKit navigation timeout")
                    _uiState.update {
                        it.copy(isLoading = false, showProgressBar = false, loadProgress = 0f,
                            pageLoadState = PageLoadState.Error(request.second, -8, "読み込みがタイムアウトしました。再読み込みしてください。", true),
                            toastMessage = "読み込みがタイムアウトしました。再読み込みしてください。")
                    }
                    scheduleToastClear()
                }
            }
        }
        // Hydrate persisted state asynchronously off the main thread
        viewModelScope.launch {
            val saved = persistence.loadAsync() ?: return@launch
            val startupGroup = if (saved.activeGroup.isPrivate) TabGroup.Personal else saved.activeGroup
            val existingHome = saved.tabs.firstOrNull {
                it.group == startupGroup && it.currentUrl == START_PAGE_URL
            }
            val home = existingHome ?: BrowserTab(
                id = "tab-start-" + UUID.randomUUID().toString(),
                group = startupGroup,
                history = listOf(START_PAGE_URL),
                historyIndex = 0,
            )
            val restoredTabs = if (existingHome == null) saved.tabs + home else saved.tabs
            _uiState.update { current ->
                // Do not replace a navigation already initiated before hydration completed.
                val interacted = current.activeTab.currentUrl != START_PAGE_URL ||
                    current.activeTabId != "tab-home" || current.tabs.size > 2
                val mergedTabs = if (interacted) {
                    current.tabs + restoredTabs.filter { restored -> current.tabs.none { it.id == restored.id } }
                } else restoredTabs
                current.copy(
                    tabs = mergedTabs,
                    activeTabId = if (interacted) current.activeTabId else home.id,
                    activeGroup = if (interacted) current.activeGroup else startupGroup,
                    favorites = saved.favorites,
                    bookmarks = saved.bookmarks,
                    historyLog = saved.historyLog,
                    darkThemeOverride = saved.darkThemeOverride,
                    tabSwitcherLayout = saved.tabSwitcherLayout,
                    barLayoutMode = saved.barLayoutMode,
                    privacyStats = saved.privacyStats,
                )
            }
        }
    }

    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(320L)
            val s = _uiState.value
            persistence.saveAsync(
                PersistedBrowserSnapshot(
                    tabs = s.tabs,
                    activeTabId = s.activeTabId,
                    activeGroup = s.activeGroup,
                    favorites = s.favorites,
                    bookmarks = s.bookmarks,
                    historyLog = s.historyLog,
                    darkThemeOverride = s.darkThemeOverride,
                    tabSwitcherLayout = s.tabSwitcherLayout,
                    barLayoutMode = s.barLayoutMode,
                    privacyStats = s.privacyStats,
                )
            )
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
            ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun navigateTo(rawInput: String) {
        // Local recovery command: no network access, no history entry, no WebKit startup.
        if (rawInput.trim().trimEnd('/').equals("glass://diagnostics", ignoreCase = true)) {
            val app = getApplication<Application>()
            _uiState.update { it.copy(isAddressBarExpanded = false) }
            app.startActivity(Intent(app, com.example.diagnostics.DiagnosticsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (_uiState.value.activeTab.group.isPrivate && rawInput != START_PAGE_URL) {
            showToast("WebKitプレビューではプライベートブラウズは未対応です")
            return
        }
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        val resolved = resolveNavigationInput(trimmed)
        val tabId = _uiState.value.activeTab.id
        snapshotCache.invalidateIfUrlChanged(tabId, resolved.url)

        val offlineReason = if (
            resolved.url != START_PAGE_URL &&
            resolved.defaultMode == RenderMode.LiveWebView &&
            !isNetworkAvailable()
        ) {
            "オフラインのため接続できませんでした"
        } else null

        val targetMode = if (offlineReason != null) RenderMode.Reader else resolved.defaultMode

        _uiState.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id != state.activeTab.id) tab
                else {
                    val trimmedHistory = tab.history.take(tab.historyIndex + 1)
                    val nextHistory = if (trimmedHistory.lastOrNull() == resolved.url) {
                        trimmedHistory
                    } else {
                        trimmedHistory + resolved.url
                    }
                    tab.copy(
                        history = nextHistory,
                        historyIndex = nextHistory.lastIndex,
                        renderMode = targetMode,
                        pageTitle = if (resolved.url == START_PAGE_URL) null
                        else if (resolved.isSearchQuery) "検索: $trimmed"
                        else extractHost(resolved.url),
                        themeColorArgb = null,
                        fallbackReason = offlineReason,
                    )
                }
            }
            val nextHistoryLog = if (resolved.url == START_PAGE_URL || state.activeGroup.isPrivate) {
                state.historyLog
            } else {
                val entry = HistoryEntry(
                    url = resolved.url,
                    title = if (resolved.isSearchQuery) "検索: $trimmed" else extractHost(resolved.url),
                    visitedAtLabel = "たった今",
                    themeColor = Color(0xFF4A4A4F),
                )
                (listOf(entry) + state.historyLog.filterNot { it.url == resolved.url }).take(60)
            }
            val nextStats = if (resolved.wasHttpsUpgraded) {
                state.privacyStats.copy(httpsUpgrades = state.privacyStats.httpsUpgrades + 1)
            } else state.privacyStats
            state.copy(
                tabs = updatedTabs,
                historyLog = nextHistoryLog,
                privacyStats = nextStats,
                isAddressBarExpanded = false,
                isBookmarksSheetOpen = false,
                isTabSwitcherOpen = false,
                findQuery = "",
                findMatchIndex = 0,
                webFindMatchCount = 0,
                isLoading = resolved.url != START_PAGE_URL && offlineReason == null,
                showProgressBar = resolved.url != START_PAGE_URL && offlineReason == null,
                loadProgress = if (resolved.url != START_PAGE_URL && offlineReason == null) 0.08f else 0f,
                pageLoadState = when {
                    resolved.url == START_PAGE_URL -> PageLoadState.Idle
                    offlineReason != null -> PageLoadState.Error(resolved.url, -1, offlineReason, true)
                    else -> PageLoadState.Loading(0.08f)
                },
            )
        }
        webViewController.clearMatches()
        schedulePersist()
    }

    fun recordHttpsUpgrade() {
        _uiState.update {
            it.copy(privacyStats = it.privacyStats.copy(httpsUpgrades = it.privacyStats.httpsUpgrades + 1))
        }
        schedulePersist()
    }

    fun recordBlockedConnection() {
        _uiState.update {
            it.copy(privacyStats = it.privacyStats.copy(blockedConnections = it.privacyStats.blockedConnections + 1))
        }
        schedulePersist()
    }

    fun stopLoading() {
        if (_uiState.value.activeTab.renderMode == RenderMode.LiveWebView) {
            webViewController.stopLoading()
        }
        _uiState.update { it.copy(isLoading = false, showProgressBar = false, loadProgress = 0f) }
    }

    // --- Real WebView callback synchronization ---

    fun onWebPageStarted(url: String) {
        val activeId = _uiState.value.activeTab.id
        snapshotCache.invalidateIfUrlChanged(activeId, url)
        _uiState.update { state ->
            val tabs = state.tabs.map { tab ->
                if (tab.id != state.activeTab.id) tab
                else {
                    val safeUrl = url.takeIf { it.startsWith("http") } ?: tab.currentUrl
                    val trimmedHistory = tab.history.take(tab.historyIndex + 1)
                    val nextHistory = if (trimmedHistory.lastOrNull() == safeUrl) trimmedHistory else trimmedHistory + safeUrl
                    tab.copy(
                        history = nextHistory,
                        historyIndex = nextHistory.lastIndex,
                        fallbackReason = null,
                    )
                }
            }
            state.copy(
                tabs = tabs,
                isLoading = true,
                showProgressBar = true,
                pageLoadState = PageLoadState.Loading(state.loadProgress.coerceAtLeast(0.1f)),
            )
        }
    }

    fun onWebPageFinished(url: String, canBack: Boolean, canForward: Boolean) {
        val tabId = _uiState.value.activeTab.id

        _uiState.update { state ->
            val tabs = state.tabs.map { tab ->
                if (tab.id != state.activeTab.id) tab
                else tab.copy(
                    webCanGoBack = canBack,
                    webCanGoForward = canForward,
                )
            }
            state.copy(
                tabs = tabs,
                isLoading = false,
                loadProgress = 1f,
                pageLoadState = PageLoadState.Loaded,
            )
        }
        viewModelScope.launch {
            delay(220L)
            _uiState.update {
                if (it.activeTab.id == tabId && !it.isLoading) it.copy(showProgressBar = false, loadProgress = 0f) else it
            }
        }
        schedulePersist()
    }

    fun onWebTitleReceived(url: String?, title: String?) {
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: return
        _uiState.update { state ->
            val activeUrl = url?.takeIf { it.startsWith("http") } ?: state.activeTab.currentUrl
            val tabs = state.tabs.map { tab ->
                if (tab.id == state.activeTab.id) tab.copy(pageTitle = cleanTitle) else tab
            }
            val updatedHistory = if (state.activeGroup.isPrivate) {
                state.historyLog
            } else {
                state.historyLog.map { entry ->
                    if (entry.url == activeUrl) entry.copy(title = cleanTitle) else entry
                }
            }
            state.copy(tabs = tabs, historyLog = updatedHistory)
        }
        schedulePersist()
    }

    fun onWebIconReceived(url: String?, icon: Bitmap?) {
        if (icon == null || url.isNullOrBlank()) return
        val host = extractHost(url)
        _favicons.update { current ->
            if (current.size > 48) {
                current.entries.drop(10).associate { it.toPair() } + (host to icon)
            } else {
                current + (host to icon)
            }
        }
    }

    fun onWebError(url: String, errorCode: Int, description: String) {
        val reason = description.ifBlank { "通信エラー ($errorCode)" }
        _uiState.update { state ->
            val tabs = state.tabs.map { tab ->
                if (tab.id != state.activeTab.id) tab
                else tab.copy(
                    renderMode = RenderMode.Reader,
                    fallbackReason = reason,
                )
            }
            state.copy(
                tabs = tabs,
                isLoading = false,
                showProgressBar = false,
                loadProgress = 0f,
                pageLoadState = PageLoadState.Error(url, errorCode, reason, true),
                toastMessage = "通信失敗のためフォールバック表示へ切替",
            )
        }
        scheduleToastClear()
        schedulePersist()
    }

    fun onRenderProcessGone(didCrash: Boolean) {
        val tabId = _uiState.value.activeTab.id
        snapshotCache.evict(tabId)
        // The pool destroys the exact failed instance before the new epoch is hosted.
        _uiState.update { state ->
            state.copy(
                webViewEpoch = state.webViewEpoch + 1,
                isLoading = false,
                showProgressBar = false,
                loadProgress = 0f,
                toastMessage = if (didCrash) "レンダラーを再起動しました" else "タブを再読み込みしました",
            )
        }
        scheduleToastClear()
    }

    fun updateExternalLoadProgress(progressPercent: Int) {
        val fraction = (progressPercent / 100f).coerceIn(0f, 1f)
        _uiState.update {
            it.copy(
                loadProgress = fraction,
                isLoading = progressPercent < 100,
                showProgressBar = progressPercent < 100,
                pageLoadState = if (progressPercent < 100) PageLoadState.Loading(fraction) else PageLoadState.Loaded,
            )
        }
    }

    fun onWebFindResult(activeMatchOrdinal: Int, numberOfMatches: Int) {
        _uiState.update {
            it.copy(
                findMatchIndex = if (numberOfMatches > 0) activeMatchOrdinal.coerceIn(0, numberOfMatches - 1) else 0,
                webFindMatchCount = numberOfMatches.coerceAtLeast(0),
            )
        }
    }

    // --- Site Permissions (Camera / Mic / Geolocation) ---

    fun requestWebPermission(request: PermissionRequest) {
        val origin = request.origin?.host ?: "このサイト"
        val res = request.resources?.toList().orEmpty()
        if (res.isEmpty()) {
            request.deny()
            return
        }
        _pendingSitePermission.value = PendingSitePermission.WebMedia(origin, res, request)
    }

    fun requestGeolocationPermission(origin: String, callback: GeolocationPermissions.Callback) {
        _pendingSitePermission.value = PendingSitePermission.Geolocation(origin, callback)
    }

    fun resolveSitePermission(grant: Boolean) {
        val pending = _pendingSitePermission.value ?: return
        _pendingSitePermission.value = null
        when (pending) {
            is PendingSitePermission.WebMedia -> runCatching {
                if (grant) pending.request.grant(pending.resources.toTypedArray())
                else pending.request.deny()
            }
            is PendingSitePermission.Geolocation -> runCatching {
                pending.callback.invoke(pending.origin, grant, false)
            }
        }
    }

    // --- Navigation Controls ---

    fun goBack() {
        val tab = _uiState.value.activeTab

        if (tab.historyIndex <= 0) return
        snapshotCache.invalidateIfUrlChanged(tab.id, tab.history[tab.historyIndex - 1])
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map {
                    if (it.id == tab.id) {
                        val nextIdx = (it.historyIndex - 1).coerceAtLeast(0)
                        it.copy(
                            historyIndex = nextIdx,
                            renderMode = RenderMode.LiveWebView,
                            fallbackReason = null,
                        )
                    } else it
                },
                findQuery = "",
                findMatchIndex = 0,
                webFindMatchCount = 0,
            )
        }
        schedulePersist()
    }

    fun goForward() {
        val tab = _uiState.value.activeTab

        if (tab.historyIndex >= tab.history.lastIndex) return
        snapshotCache.invalidateIfUrlChanged(tab.id, tab.history[tab.historyIndex + 1])
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map {
                    if (it.id == tab.id) {
                        val nextIdx = (it.historyIndex + 1).coerceAtMost(it.history.lastIndex)
                        it.copy(
                            historyIndex = nextIdx,
                            renderMode = RenderMode.LiveWebView,
                            fallbackReason = null,
                        )
                    } else it
                },
                findQuery = "",
                findMatchIndex = 0,
                webFindMatchCount = 0,
            )
        }
        schedulePersist()
    }

    fun reloadOrStop() {
        val state = _uiState.value
        if (state.isLoading) {
            stopLoading()
            showToast("読み込みを停止しました")
        } else if (state.activeTab.renderMode == RenderMode.LiveWebView && state.activeTab.currentUrl != START_PAGE_URL) {
            webViewController.reload()
            _uiState.update { it.copy(isLoading = true, showProgressBar = true, loadProgress = 0.1f) }
        }
    }

    fun retryLiveWebView() {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map {
                    if (it.id == state.activeTab.id) {
                        it.copy(renderMode = RenderMode.LiveWebView, fallbackReason = null)
                    } else it
                },
                pageLoadState = PageLoadState.Loading(0.08f),
                isLoading = true,
                showProgressBar = true,
                loadProgress = 0.08f,
            )
        }
        schedulePersist()
    }

    // --- Tab Management ---

    fun switchTabGroup(group: TabGroup) {
        _uiState.update { state ->
            val targetTab = state.tabs.firstOrNull { it.group == group }
            if (targetTab != null) {
                state.copy(activeGroup = group, activeTabId = targetTab.id)
            } else {
                val created = BrowserTab(
                    id = "tab-${UUID.randomUUID().toString().take(8)}",
                    group = group,
                    history = listOf(START_PAGE_URL),
                    historyIndex = 0,
                )
                state.copy(
                    tabs = state.tabs + created,
                    activeGroup = group,
                    activeTabId = created.id,
                )
            }
        }
        schedulePersist()
    }

    fun toggleTabSwitcherLayout() {
        _uiState.update {
            val next = if (it.tabSwitcherLayout == TabSwitcherLayout.Grid) {
                TabSwitcherLayout.Stack
            } else TabSwitcherLayout.Grid
            it.copy(tabSwitcherLayout = next)
        }
        schedulePersist()
    }

    fun setBarLayoutMode(mode: BarLayoutMode) {
        _uiState.update { it.copy(barLayoutMode = mode) }
        schedulePersist()
    }

    fun onWebInputFocused(input: FocusedWebInput) {
        _focusedWebInput.value = input
    }

    fun onWebInputBlurred() {
        _focusedWebInput.value = null
    }

    fun onDateTimePickerRequested(req: WebDateTimePickerRequest) {
        _focusedWebInput.value = null
        _dateTimePickerRequest.value = req
    }

    fun applyDateTimePickerValue(value: String) {
        _dateTimePickerRequest.value = null
        webViewController.applyDateTimePickerValue(value)
    }

    fun clearDateTimePickerValue() {
        _dateTimePickerRequest.value = null
        webViewController.applyDateTimePickerValue("")
    }

    fun dismissDateTimePicker() {
        _dateTimePickerRequest.value = null
    }

    fun selectTab(tabId: String) {
        _uiState.update { state ->
            val found = state.tabs.firstOrNull { it.id == tabId } ?: return@update state
            state.copy(
                activeTabId = found.id,
                activeGroup = found.group,
                isTabSwitcherOpen = false,
                isLoading = false,
                showProgressBar = false,
                loadProgress = 0f,
                pageLoadState = PageLoadState.Idle,
                findQuery = "",
                isFindBarOpen = false,
                findMatchIndex = 0,
                webFindMatchCount = 0,
            )
        }
        schedulePersist()
    }

    fun addNewTab(openImmediately: Boolean = true) {
        _uiState.update { state ->
            val newTab = BrowserTab(
                id = "tab-${UUID.randomUUID().toString().take(8)}",
                group = state.activeGroup,
                history = listOf(START_PAGE_URL),
                historyIndex = 0,
            )
            state.copy(
                tabs = state.tabs + newTab,
                activeTabId = if (openImmediately) newTab.id else state.activeTabId,
                isTabSwitcherOpen = if (openImmediately) false else state.isTabSwitcherOpen,
            )
        }
        schedulePersist()
    }

    fun closeTab(tabId: String) {
        snapshotCache.evict(tabId)
        _uiState.update { state ->
            val closing = state.tabs.firstOrNull { it.id == tabId } ?: return@update state
            val remaining = state.tabs.filterNot { it.id == tabId }
            val remainingInGroup = remaining.filter { it.group == closing.group }

            val finalTabs = if (remainingInGroup.isEmpty()) {
                remaining + BrowserTab(
                    id = "tab-${UUID.randomUUID().toString().take(8)}",
                    group = closing.group,
                    history = listOf(START_PAGE_URL),
                    historyIndex = 0,
                )
            } else remaining

            val nextActive = if (state.activeTabId == tabId) {
                finalTabs.firstOrNull { it.group == state.activeGroup }?.id ?: finalTabs.first().id
            } else state.activeTabId

            state.copy(tabs = finalTabs, activeTabId = nextActive)
        }
        schedulePersist()
    }

    /**
     * Opens a linked popup tab synchronously created by WebChromeClient.onCreateWindow()
     * (e.g., Google Sign-In / SSO OAuth popups) and switches to it immediately.
     */
    fun openPopupTab(parentTabId: String, popupTabId: String) {
        _uiState.update { state ->
            val parent = state.tabs.firstOrNull { it.id == parentTabId } ?: state.activeTab
            val popupTab = BrowserTab(
                id = popupTabId,
                group = parent.group,
                history = listOf("about:blank"),
                historyIndex = 0,
                renderMode = RenderMode.LiveWebView,
                pageTitle = "認証ウィンドウ",
                parentTabId = parent.id,
                isPopup = true,
            )
            state.copy(
                tabs = state.tabs + popupTab,
                activeGroup = parent.group,
                activeTabId = popupTab.id,
                isTabSwitcherOpen = false,
                isAddressBarExpanded = false,
                isLoading = true,
                showProgressBar = true,
                loadProgress = 0.12f,
                pageLoadState = PageLoadState.Loading(0.12f),
            )
        }
        schedulePersist()
    }

    /**
     * Closes a popup tab (called from WebChromeClient.onCloseWindow() or user close action)
     * and seamlessly returns focus to its opener/parent tab with cookies preserved.
     */
    fun closePopupTab(popupTabId: String) {
        snapshotCache.evict(popupTabId)
        _uiState.update { state ->
            val popup = state.tabs.firstOrNull { it.id == popupTabId } ?: return@update state
            val remaining = state.tabs.filterNot { it.id == popupTabId }
            val safeRemaining = if (remaining.isEmpty()) {
                listOf(
                    BrowserTab(
                        id = "tab-${UUID.randomUUID().toString().take(8)}",
                        group = popup.group,
                        history = listOf(START_PAGE_URL),
                        historyIndex = 0,
                    )
                )
            } else remaining

            val nextActive = when {
                popup.parentTabId != null && safeRemaining.any { it.id == popup.parentTabId } -> popup.parentTabId
                state.activeTabId == popupTabId -> safeRemaining.firstOrNull { it.group == state.activeGroup }?.id
                    ?: safeRemaining.first().id
                else -> state.activeTabId
            }

            state.copy(
                tabs = safeRemaining,
                activeTabId = nextActive,
                isLoading = false,
                showProgressBar = false,
                loadProgress = 0f,
                toastMessage = if (popup.isPopup) "元のページに戻りました" else state.toastMessage,
            )
        }
        scheduleToastClear()
        schedulePersist()
    }

    fun setRenderMode(mode: RenderMode) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map {
                    if (it.id == state.activeTab.id) {
                        it.copy(
                            renderMode = mode,
                            fallbackReason = if (mode == RenderMode.LiveWebView) null else it.fallbackReason,
                        )
                    } else it
                }
            )
        }
        schedulePersist()
        showToast("${mode.label}表示に切り替えました")
    }

    // --- Favorites (Start Page Pins) CRUD & Reorder ---

    fun addFavorite(label: String, rawUrl: String) {
        val trimmedUrl = rawUrl.trim()
        if (trimmedUrl.isEmpty()) return
        val resolved = resolveNavigationInput(trimmedUrl)
        if (resolved.url == START_PAGE_URL) return
        val host = extractHost(resolved.url)
        val cleanLabel = label.trim().ifEmpty { host }
        val newFav = FavoriteTile(
            id = "fav-${UUID.randomUUID().toString().take(8)}",
            label = cleanLabel,
            url = resolved.url,
            host = host,
            monogram = buildSiteMonogram(cleanLabel, host),
        )
        _uiState.update { state ->
            if (state.favorites.any { it.url == resolved.url }) {
                state.copy(toastMessage = "すでにお気に入りに登録されています")
            } else {
                state.copy(
                    favorites = state.favorites + newFav,
                    toastMessage = "お気に入りに追加しました",
                )
            }
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun editFavorite(id: String, newLabel: String, newRawUrl: String) {
        val resolved = resolveNavigationInput(newRawUrl.trim())
        if (resolved.url == START_PAGE_URL) return
        val host = extractHost(resolved.url)
        val cleanLabel = newLabel.trim().ifEmpty { host }
        _uiState.update { state ->
            state.copy(
                favorites = state.favorites.map { fav ->
                    if (fav.id == id) fav.copy(
                        label = cleanLabel,
                        url = resolved.url,
                        host = host,
                        monogram = buildSiteMonogram(cleanLabel, host),
                    ) else fav
                },
                toastMessage = "お気に入りを更新しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun removeFavorite(id: String) {
        _uiState.update { state ->
            state.copy(
                favorites = state.favorites.filterNot { it.id == id },
                toastMessage = "お気に入りから削除しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun moveFavorite(id: String, delta: Int) {
        _uiState.update { state ->
            val list = state.favorites.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx == -1) return@update state
            val target = (idx + delta).coerceIn(0, list.lastIndex)
            if (target == idx) return@update state
            val item = list.removeAt(idx)
            list.add(target, item)
            state.copy(favorites = list)
        }
        schedulePersist()
    }

    fun pinBookmarkToFavorites(entry: BookmarkEntry) {
        addFavorite(entry.title, entry.url)
    }

    fun pinCurrentPageToFavorites() {
        val tab = _uiState.value.activeTab
        if (tab.currentUrl == START_PAGE_URL) {
            showToast("表示中のページがありません")
            return
        }
        addFavorite(tab.pageTitle ?: extractHost(tab.currentUrl), tab.currentUrl)
    }

    // --- Bookmarks, Reading List, History CRUD & Reorder ---

    fun addManualBookmark(title: String, rawUrl: String, isReadingList: Boolean = false) {
        val resolved = resolveNavigationInput(rawUrl.trim())
        if (resolved.url == START_PAGE_URL) return
        val host = extractHost(resolved.url)
        val cleanTitle = title.trim().ifEmpty { host }
        _uiState.update { state ->
            val filtered = state.bookmarks.filterNot { it.url == resolved.url && it.isReadingList == isReadingList }
            val next = listOf(
                BookmarkEntry(
                    url = resolved.url,
                    title = cleanTitle,
                    host = host,
                    isReadingList = isReadingList,
                    themeColor = Color(0xFF4A4A4F),
                )
            ) + filtered
            state.copy(
                bookmarks = next,
                toastMessage = if (isReadingList) "リーディングリストに追加しました" else "ブックマークに追加しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun editBookmark(original: BookmarkEntry, newTitle: String, newRawUrl: String) {
        val resolved = resolveNavigationInput(newRawUrl.trim())
        if (resolved.url == START_PAGE_URL) return
        val host = extractHost(resolved.url)
        val cleanTitle = newTitle.trim().ifEmpty { host }
        _uiState.update { state ->
            state.copy(
                bookmarks = state.bookmarks.map { bm ->
                    if (bm == original) bm.copy(url = resolved.url, title = cleanTitle, host = host)
                    else bm
                },
                toastMessage = "ブックマークを更新しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun moveBookmark(entry: BookmarkEntry, delta: Int) {
        _uiState.update { state ->
            val isRl = entry.isReadingList
            val sub = state.bookmarks.filter { it.isReadingList == isRl }.toMutableList()
            val idx = sub.indexOf(entry)
            if (idx == -1) return@update state
            val target = (idx + delta).coerceIn(0, sub.lastIndex)
            if (target == idx) return@update state
            val moved = sub.removeAt(idx)
            sub.add(target, moved)
            val others = state.bookmarks.filterNot { it.isReadingList == isRl }
            state.copy(bookmarks = if (isRl) others + sub else sub + others)
        }
        schedulePersist()
    }

    fun toggleBookmark() {
        val stateNow = _uiState.value
        val tab = stateNow.activeTab
        val url = tab.currentUrl
        if (url == START_PAGE_URL) {
            showToast("表示中のページがありません")
            return
        }
        val title = tab.pageTitle ?: extractHost(url)
        val themeColor = stateNow.themeColorFor(url, Color(0xFF4A4A4F))

        _uiState.update { state ->
            val exists = state.isBookmarked(url)
            val next = if (exists) {
                state.bookmarks.filterNot { it.url == url && !it.isReadingList }
            } else {
                listOf(
                    BookmarkEntry(
                        url = url,
                        title = title,
                        host = extractHost(url),
                        isReadingList = false,
                        themeColor = themeColor,
                    )
                ) + state.bookmarks
            }
            state.copy(
                bookmarks = next,
                toastMessage = if (exists) "ブックマークを解除しました" else "ブックマークに追加しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun toggleReadingList() {
        val stateNow = _uiState.value
        val tab = stateNow.activeTab
        val url = tab.currentUrl
        if (url == START_PAGE_URL) return
        val title = tab.pageTitle ?: extractHost(url)
        val themeColor = stateNow.themeColorFor(url, Color(0xFF4A4A4F))

        _uiState.update { state ->
            val exists = state.isInReadingList(url)
            val next = if (exists) {
                state.bookmarks.filterNot { it.url == url && it.isReadingList }
            } else {
                listOf(
                    BookmarkEntry(
                        url = url,
                        title = title,
                        host = extractHost(url),
                        isReadingList = true,
                        themeColor = themeColor,
                    )
                ) + state.bookmarks
            }
            state.copy(
                bookmarks = next,
                toastMessage = if (exists) "リーディングリストから削除" else "リーディングリストに追加しました",
            )
        }
        schedulePersist()
        scheduleToastClear()
    }

    fun removeBookmark(entry: BookmarkEntry) {
        _uiState.update { state ->
            state.copy(bookmarks = state.bookmarks.filterNot { it == entry })
        }
        schedulePersist()
    }

    fun clearHistory() {
        _uiState.update { it.copy(historyLog = emptyList()) }
        schedulePersist()
        showToast("閲覧履歴を消去しました")
    }

    // --- Downloads & External Intents ---

    fun onDownloadRequested(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ) {
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType).ifBlank { "download" }
        _uiState.update {
            it.copy(
                pendingDownload = DownloadItem(
                    url = url,
                    suggestedFileName = fileName,
                    mimeType = mimeType,
                    contentDisposition = contentDisposition,
                    userAgent = userAgent,
                    contentLength = contentLength,
                ),
                toastMessage = "ダウンロード候補: $fileName（共有から保存）",
            )
        }
        scheduleToastClear()
    }

    fun enqueueDownload(url: String, suggestedName: String? = null, mimeType: String? = null, userAgent: String? = null) {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
            showToast("このURLはダウンロードできません")
            return
        }
        val app = getApplication<Application>()
        val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (dm == null) {
            showToast("DownloadManager を利用できません")
            return
        }
        val safeUrl = if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url
        val fileName = suggestedName?.takeIf { it.isNotBlank() }
            ?: URLUtil.guessFileName(safeUrl, null, mimeType).ifBlank { "page_download" }

        runCatching {
            val request = DownloadManager.Request(Uri.parse(safeUrl)).apply {
                setTitle(fileName)
                setDescription("GlassBrowser ダウンロード")
                mimeType?.let { setMimeType(it) }
                userAgent?.let { addRequestHeader("User-Agent", it) }
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            dm.enqueue(request)
        }.onSuccess {
            _uiState.update { it.copy(pendingDownload = null, lastDownloadLabel = fileName) }
            showToast("保存を開始しました: $fileName")
        }.onFailure {
            showToast("ダウンロード開始に失敗しました")
        }
    }

    fun openExternalIntent(url: String) {
        val app = getApplication<Application>()
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
        }.onFailure {
            showToast("外部アプリが見つかりません")
        }
    }

    fun dismissPendingDownload() {
        _uiState.update { it.copy(pendingDownload = null) }
    }

    // --- Overlays & Find on Page ---

    fun setTabSwitcherOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isTabSwitcherOpen = open,
                isAddressBarExpanded = if (open) false else it.isAddressBarExpanded,
                isShareSheetOpen = if (open) false else it.isShareSheetOpen,
                isBookmarksSheetOpen = if (open) false else it.isBookmarksSheetOpen,
            )
        }
    }

    fun setAddressBarExpanded(expanded: Boolean) {
        _uiState.update {
            it.copy(
                isAddressBarExpanded = expanded,
                isFindBarOpen = if (expanded) false else it.isFindBarOpen,
            )
        }
    }

    fun setShareSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isShareSheetOpen = open) }
    }

    fun setBookmarksSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isBookmarksSheetOpen = open) }
    }

    fun setFindBarOpen(open: Boolean) {
        if (!open) webViewController.clearMatches()
        _uiState.update {
            it.copy(
                isFindBarOpen = open,
                isShareSheetOpen = if (open) false else it.isShareSheetOpen,
                findQuery = if (!open) "" else it.findQuery,
                findMatchIndex = 0,
                webFindMatchCount = if (!open) 0 else it.webFindMatchCount,
            )
        }
    }

    fun updateFindQuery(query: String) {
        val isWeb = _uiState.value.activeTab.renderMode == RenderMode.LiveWebView
        if (isWeb) webViewController.findAllAsync(query)
        _uiState.update {
            it.copy(
                findQuery = query,
                findMatchIndex = 0,
                webFindMatchCount = if (query.isBlank()) 0 else it.webFindMatchCount,
            )
        }
    }

    fun stepFindMatch(delta: Int) {
        val state = _uiState.value
        if (state.activeTab.renderMode == RenderMode.LiveWebView) {
            webViewController.findNext(delta >= 0)
            return
        }
        val count = state.findMatchCount
        if (count == 0) return
        _uiState.update { it.copy(findMatchIndex = (it.findMatchIndex + delta + count) % count) }
    }

    fun toggleDarkTheme(currentIsDark: Boolean) {
        _uiState.update { it.copy(darkThemeOverride = !currentIsDark) }
        schedulePersist()
    }

    /** Only enabled on DEBUG builds; completely hidden on release builds. */
    fun toggleDeveloperPanel() {
        if (!BuildConfig.DEBUG) return
        _uiState.update { it.copy(developerPanelVisible = !it.developerPanelVisible) }
    }

    fun updateMotionDebug(transform: (MotionDebugState) -> MotionDebugState) {
        if (!BuildConfig.DEBUG) return
        _uiState.update { it.copy(motionDebug = transform(it.motionDebug)) }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
        scheduleToastClear()
    }

    private fun scheduleToastClear() {
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(2200L)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        webViewController.close()
        snapshotCache.clear()
    }
}
