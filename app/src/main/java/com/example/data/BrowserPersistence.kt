package com.example.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PersistedBrowserSnapshot(
    val tabs: List<BrowserTab>,
    val activeTabId: String,
    val activeGroup: TabGroup,
    val favorites: List<FavoriteTile>,
    val bookmarks: List<BookmarkEntry>,
    val historyLog: List<HistoryEntry>,
    val darkThemeOverride: Boolean?,
    val tabSwitcherLayout: TabSwitcherLayout = TabSwitcherLayout.Grid,
    val barLayoutMode: BarLayoutMode = BarLayoutMode.Compact,
    val privacyStats: PrivacyStats = PrivacyStats(),
)

/**
 * Thread-safe on-device JSON persistence running strictly on Dispatchers.IO.
 * Uses v3 schema (clean start with zero pre-seeded Apple/developer bookmarks)
 * and safely recovers from corrupted JSON without crashing startup.
 */
class BrowserPersistence(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    suspend fun saveAsync(snapshot: PersistedBrowserSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject().apply {
                put("version", SCHEMA_VERSION)
                put("activeTabId", snapshot.activeTabId)
                put("activeGroup", snapshot.activeGroup.name)
                put("tabSwitcherLayout", snapshot.tabSwitcherLayout.name)
                put("barLayoutMode", snapshot.barLayoutMode.name)
                if (snapshot.darkThemeOverride != null) {
                    put("darkThemeOverride", snapshot.darkThemeOverride)
                } else {
                    put("darkThemeOverride", JSONObject.NULL)
                }
                put("httpsUpgrades", snapshot.privacyStats.httpsUpgrades)
                put("blockedConnections", snapshot.privacyStats.blockedConnections)

                // Do not persist Private group tabs to disk (privacy parity with Safari)
                val persistableTabs = snapshot.tabs.filterNot { it.group.isPrivate }
                put("tabs", JSONArray().apply {
                    persistableTabs.forEach { tab ->
                        put(JSONObject().apply {
                            put("id", tab.id)
                            put("group", tab.group.name)
                            put("historyIndex", tab.historyIndex)
                            put("renderMode", tab.renderMode.name)
                            put("pageTitle", tab.pageTitle ?: JSONObject.NULL)
                            if (tab.themeColorArgb != null) put("themeColorArgb", tab.themeColorArgb)
                            else put("themeColorArgb", JSONObject.NULL)
                            put("history", JSONArray().apply {
                                tab.history.takeLast(MAX_HISTORY_PER_TAB).forEach { put(it) }
                            })
                        })
                    }
                })

                put("favorites", JSONArray().apply {
                    snapshot.favorites.take(MAX_FAVORITES).forEach { fav ->
                        put(JSONObject().apply {
                            put("id", fav.id)
                            put("label", fav.label)
                            put("url", fav.url)
                            put("host", fav.host)
                            put("monogram", fav.monogram)
                            put("neutralTint", fav.neutralTint.toArgb())
                        })
                    }
                })

                put("bookmarks", JSONArray().apply {
                    snapshot.bookmarks.take(MAX_BOOKMARKS).forEach { bm ->
                        put(JSONObject().apply {
                            put("url", bm.url)
                            put("title", bm.title)
                            put("host", bm.host)
                            put("isReadingList", bm.isReadingList)
                            put("themeColor", bm.themeColor.toArgb())
                        })
                    }
                })

                put("historyLog", JSONArray().apply {
                    snapshot.historyLog.take(MAX_HISTORY_LOG).forEach { h ->
                        put(JSONObject().apply {
                            put("url", h.url)
                            put("title", h.title)
                            put("visitedAtLabel", h.visitedAtLabel)
                            put("themeColor", h.themeColor.toArgb())
                        })
                    }
                })
            }
            prefs.edit().putString(KEY_SNAPSHOT, root.toString()).commit()
        }
    }

    suspend fun loadAsync(): PersistedBrowserSnapshot? = withContext(Dispatchers.IO) {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return@withContext null
        runCatching {
            val root = JSONObject(raw)

            val tabsArray = root.optJSONArray("tabs") ?: JSONArray()
            val tabs = buildList {
                for (i in 0 until tabsArray.length()) {
                    val obj = tabsArray.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val group = runCatching {
                        TabGroup.valueOf(obj.optString("group"))
                    }.getOrDefault(TabGroup.Personal)
                    if (group.isPrivate) continue

                    val renderMode = runCatching {
                        RenderMode.valueOf(obj.optString("renderMode"))
                    }.getOrDefault(RenderMode.LiveWebView)

                    val histArr = obj.optJSONArray("history") ?: JSONArray()
                    val history = buildList {
                        for (j in 0 until histArr.length()) {
                            val u = histArr.optString(j)
                            if (u.isNotBlank()) add(u)
                        }
                    }.ifEmpty { listOf(START_PAGE_URL) }

                    val index = obj.optInt("historyIndex", history.lastIndex)
                        .coerceIn(0, history.lastIndex)
                    val title = if (obj.isNull("pageTitle")) null
                    else obj.optString("pageTitle").takeIf { it.isNotBlank() }
                    val themeArgb = if (obj.isNull("themeColorArgb")) null
                    else obj.optInt("themeColorArgb")

                    add(
                        BrowserTab(
                            id = id,
                            group = group,
                            history = history,
                            historyIndex = index,
                            renderMode = renderMode,
                            pageTitle = title,
                            themeColorArgb = themeArgb,
                        )
                    )
                }
            }.ifEmpty {
                listOf(
                    BrowserTab(
                        id = "tab-home",
                        group = TabGroup.Personal,
                        history = listOf(START_PAGE_URL),
                        historyIndex = 0,
                    )
                )
            }

            // Always ensure a clean empty Private tab exists in memory
            val allTabs = tabs + BrowserTab(
                id = "tab-private",
                group = TabGroup.Private,
                history = listOf(START_PAGE_URL),
                historyIndex = 0,
            )

            val savedGroup = runCatching {
                TabGroup.valueOf(root.optString("activeGroup"))
            }.getOrDefault(TabGroup.Personal)
            val activeGroup = if (savedGroup.isPrivate) TabGroup.Personal else savedGroup
            val activeTabId = root.optString("activeTabId")
                .takeIf { id -> allTabs.any { it.id == id && !it.group.isPrivate } }
                ?: allTabs.firstOrNull { it.group == activeGroup }?.id
                ?: allTabs.first().id

            val layout = runCatching {
                TabSwitcherLayout.valueOf(root.optString("tabSwitcherLayout"))
            }.getOrDefault(TabSwitcherLayout.Grid)

            val barMode = runCatching {
                BarLayoutMode.valueOf(root.optString("barLayoutMode"))
            }.getOrDefault(BarLayoutMode.Compact)

            val favArray = root.optJSONArray("favorites") ?: JSONArray()
            val favorites = buildList {
                for (i in 0 until favArray.length()) {
                    val obj = favArray.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val url = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val host = obj.optString("host", extractHost(url))
                    val label = obj.optString("label", host)
                    val monogram = obj.optString("monogram", buildSiteMonogram(label, host))
                    add(
                        FavoriteTile(
                            id = id,
                            label = label,
                            url = url,
                            host = host,
                            monogram = monogram,
                            neutralTint = Color(obj.optInt("neutralTint", 0xFF3A3A3E.toInt())),
                        )
                    )
                }
            }

            val bmArray = root.optJSONArray("bookmarks") ?: JSONArray()
            val bookmarks = buildList {
                for (i in 0 until bmArray.length()) {
                    val obj = bmArray.optJSONObject(i) ?: continue
                    val url = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                    add(
                        BookmarkEntry(
                            url = url,
                            title = obj.optString("title", extractHost(url)),
                            host = obj.optString("host", extractHost(url)),
                            isReadingList = obj.optBoolean("isReadingList", false),
                            themeColor = Color(obj.optInt("themeColor", 0xFF3A3A3E.toInt())),
                        )
                    )
                }
            }

            val hArray = root.optJSONArray("historyLog") ?: JSONArray()
            val historyLog = buildList {
                for (i in 0 until hArray.length()) {
                    val obj = hArray.optJSONObject(i) ?: continue
                    val url = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                    add(
                        HistoryEntry(
                            url = url,
                            title = obj.optString("title", extractHost(url)),
                            visitedAtLabel = obj.optString("visitedAtLabel", "履歴"),
                            themeColor = Color(obj.optInt("themeColor", 0xFF3A3A3E.toInt())),
                        )
                    )
                }
            }

            val darkOverride = if (root.isNull("darkThemeOverride")) null else root.optBoolean("darkThemeOverride")
            val stats = PrivacyStats(
                httpsUpgrades = root.optInt("httpsUpgrades", 0).coerceAtLeast(0),
                blockedConnections = root.optInt("blockedConnections", 0).coerceAtLeast(0),
            )

            PersistedBrowserSnapshot(
                tabs = allTabs,
                activeTabId = activeTabId,
                activeGroup = activeGroup,
                favorites = favorites,
                bookmarks = bookmarks,
                historyLog = historyLog,
                darkThemeOverride = darkOverride,
                tabSwitcherLayout = layout,
                barLayoutMode = barMode,
                privacyStats = stats,
            )
        }.onFailure {
            prefs.edit().remove(KEY_SNAPSHOT).commit()
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "glass_browser_state_v3"
        private const val KEY_SNAPSHOT = "snapshot_json"
        private const val SCHEMA_VERSION = 3
        private const val MAX_HISTORY_PER_TAB = 25
        private const val MAX_FAVORITES = 48
        private const val MAX_BOOKMARKS = 120
        private const val MAX_HISTORY_LOG = 80
    }
}
