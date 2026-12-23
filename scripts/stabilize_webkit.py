"""3.8: make the WPE-only browser usable during cold start.
No changes to the existing chrome, icon, typography, dialog or animation design.
"""
from pathlib import Path
import sys

root=Path(sys.argv[1]).resolve()
base=root/"app/src/main/java/com/example"

def load(path): return (base/path).read_text(encoding="utf-8")
def save(path,s):
    p=base/path
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text(s,encoding="utf-8")
    print("Stabilized:",path)
def rep(s,a,b):
    if s.count(a)!=1: raise RuntimeError(f"Expected one match ({s.count(a)}): {a[:110]!r}")
    return s.replace(a,b,1)

# Restore metadata only. Never start a previously open website automatically on
# cold launch. All previous tabs remain selectable in the tab overview.
s=load("ui/BrowserViewModel.kt")
s=rep(s,"            val saved = persistence.loadAsync() ?: return@launch\n            _uiState.update { current ->\n                current.copy(\n                    tabs = saved.tabs,\n                    activeTabId = saved.activeTabId,\n                    activeGroup = saved.activeGroup,",'''            val saved = persistence.loadAsync() ?: return@launch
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
                    activeGroup = if (interacted) current.activeGroup else startupGroup,''')
save("ui/BrowserViewModel.kt",s)

# WPE's pinned WKRuntime.initialize() synchronously extracts these two asset trees
# before creating the native context. Extract precisely the same assets on IO,
# serialized with a mutex, and mark completion only after every file is copied.
# Keep WPEApplication and native UI-thread lifecycle intact.
save("data/WpeStartupAssets.kt",'''package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.wpewebkit.wpe.WKVersions
import org.wpewebkit.wpe.services.ServiceUtils

object WpeStartupAssets {
    private val lock = Mutex()

    suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val app = context.applicationContext
            val version = WKVersions.versionedAssets("ui_process")
            if (!ServiceUtils.needAssets(app, version)) return@withLock
            val source = Build.SUPPORTED_ABIS.asSequence()
                .map { "injected-bundles/$it" }
                .firstOrNull { app.assets.list(it)?.isNotEmpty() == true }
                ?: throw IOException("No WebKit assets for this CPU")
            copyTree(app.assets, source, File(app.filesDir, "injected-bundles"))
            copyTree(app.assets, "mime", File(app.filesDir, "mime"))
            ServiceUtils.saveAssetsVersion(app, version)
            if (ServiceUtils.needAssets(app, version)) throw IOException("Asset marker could not be saved")
        }
    }

    private fun copyTree(assets: AssetManager, source: String, target: File) {
        val children = assets.list(source).orEmpty()
        if (children.isNotEmpty()) {
            if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create asset directory")
            for (child in children) copyTree(assets, "$source/$child", File(target, child))
        } else {
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, target.name + ".part")
            try {
                assets.open(source).use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                if (!temporary.renameTo(target)) throw IOException("Cannot install asset")
            } finally {
                if (temporary.exists()) temporary.delete()
            }
        }
    }
}
''')

# A minimal, local-only diagnosis channel. No URLs, browsing history, screenshots
# or crash reports are uploaded. The system exit reason also catches native crashes
# that Kotlin exception handlers cannot intercept.
save("data/StartupDiagnostics.kt",'''package com.example.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log

object StartupDiagnostics {
    private const val TAG = "GlassStartup"
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("engine_diagnostics", Context.MODE_PRIVATE)

    fun mark(context: Context, stage: String) {
        Log.i(TAG, stage)
        prefs(context).edit().putString("stage", stage).apply()
    }

    fun previousFailure(context: Context): String? = runCatching {
        val p = prefs(context)
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val seen = p.getLong("reported_exit", 0)
        val failure = manager.getHistoricalProcessExitReasons(null, 0, 16)
            .firstOrNull { it.timestamp > seen && it.processName == context.packageName &&
                it.reason in setOf(
                    ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE,
                    ApplicationExitInfo.REASON_ANR,
                    ApplicationExitInfo.REASON_LOW_MEMORY,
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                ) } ?: return null
        val reason = when (failure.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "ネイティブクラッシュ"
            ApplicationExitInfo.REASON_CRASH -> "アプリ例外"
            ApplicationExitInfo.REASON_ANR -> "応答停止"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "メモリ不足"
            else -> "初期化エラー"
        }
        val stage = p.getString("stage", "起動前") ?: "起動前"
        p.edit().putLong("reported_exit", failure.timestamp).apply()
        Log.w(TAG, "Previous exit: $reason; stage=$stage; status=${failure.status}; pss=${failure.pss}KB")
        "前回終了: $reason ($stage)"
    }.getOrNull()
}
''')
s=load("MainActivity.kt")
s=rep(s,"import com.example.ui.BrowserViewModel","""import com.example.ui.BrowserViewModel
import com.example.data.StartupDiagnostics
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext""")
s=rep(s,"        super.onCreate(savedInstanceState)\n\n        setContent {","""        super.onCreate(savedInstanceState)

        // Query the previous process exit without blocking Compose initialization.
        lifecycleScope.launch {
            val failure = withContext(Dispatchers.IO) { StartupDiagnostics.previousFailure(this@MainActivity) }
            StartupDiagnostics.mark(this@MainActivity, "ホーム表示")
            if (failure != null) {
                delay(400L)
                browserViewModel.showToast(failure)
            }
        }

        setContent {""")
save("MainActivity.kt",s)

# No WPEView constructor is entered until the requested navigation's first UI
# frames have settled and initial asset extraction has completed. Keep the
# official native runtime on the main thread; never initialize WPE off-thread.
s=load("ui/components/WpeLiveContent.kt")
s=rep(s,"import android.view.ViewGroup","""import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.LocalContext
import com.example.data.WpeStartupAssets
import com.example.data.StartupDiagnostics
import kotlinx.coroutines.CancellationException""")
s=rep(s,"    var pending by remember(tabId, epoch) { mutableStateOf(\"\") }\n    fun active","""    var pending by remember(tabId, epoch) { mutableStateOf("") }
    val hostContext = LocalContext.current
    var assetsReady by remember(tabId, epoch) { mutableStateOf(false) }
    val latestUrl by rememberUpdatedState(url)
    LaunchedEffect(tabId, epoch) {
        // Give search dismissal/keyboard motion time to finish before native startup.
        androidx.compose.runtime.withFrameNanos { }
        delay(240L)
        try {
            StartupDiagnostics.mark(hostContext, "WebKit素材準備")
            WpeStartupAssets.prepare(hostContext)
            assetsReady = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            android.util.Log.e("GlassStartup", "WebKit asset initialization failed", error)
            currentError(latestUrl, -1, "WebKitの準備に失敗しました")
        }
    }
    fun active""")
s=rep(s,"        key(tabId, epoch) {\n            AndroidView(\n                factory = { context ->\n                    WPEView(context).apply {","""        if (assetsReady) key(tabId, epoch) {
            AndroidView<View>(
                factory = { context ->
                    try {
                        StartupDiagnostics.mark(context, "WebKit初期化")
                        WPEView(context).apply {""")
s=rep(s,"                        if (url.startsWith(\"https://\")) { pending = url; loadUrl(url) }\n                    }\n                },\n                update = { view ->","""                        if (url.startsWith("https://")) {
                            pending = url
                            StartupDiagnostics.mark(context, "初回ページ要求")
                            loadUrl(url)
                        }
                        }
                    } catch (error: RuntimeException) {
                        android.util.Log.e("GlassStartup", "WPEView initialization failed", error)
                        context.mainExecutor.execute {
                            if (assetsReady && latestUrl == url) currentError(url, -1, "WebKit初期化に失敗しました")
                        }
                        FrameLayout(context)
                    } catch (error: LinkageError) {
                        android.util.Log.e("GlassStartup", "WPE native library could not load", error)
                        context.mainExecutor.execute {
                            if (assetsReady && latestUrl == url) currentError(url, -1, "WebKitライブラリを読み込めません")
                        }
                        FrameLayout(context)
                    }
                },
                update = { nativeView ->
                    val view = nativeView as? WPEView ?: return@AndroidView""")
s=rep(s,"                onRelease = { view ->\n                    prompt?.cancel?.invoke()","""                onRelease = { nativeView ->
                    val view = nativeView as? WPEView ?: return@AndroidView
                    prompt?.cancel?.invoke()""")
s=rep(s,"                                    currentFinished(pageUrl, false, false)","""                                    currentFinished(pageUrl, false, false)
                                    StartupDiagnostics.mark(view.context, "ページ表示済み")""")
s=rep(s,"if (!inFlight && active(view) && view.isAttachedToWindow && view.isShown && prompt == null)","if (!inFlight && active(view) && view.isAttachedToWindow && view.isShown && view.progress >= 100 && prompt == null)")
# Guard late callbacks after the view has been removed.
s=rep(s,"                    view.stopLoading()\n                    (view.parent as? ViewGroup)?.removeView(view)\n                    view.destroy()","""                    view.stopLoading()
                    view.setWPEChromeClient(null)
                    view.setWPEViewClient(WPEViewClient())
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()""")
save("ui/components/WpeLiveContent.kt",s)

# Real glass remains enabled. Stop sampling during initial page loading; leave
# the last valid bitmap in place. Adaptive frame budgets reduce allocation churn.
s=load("ui/SafariBrowserScreen.kt")
s=rep(s,"capturePaused = hasOverlayOpen || focusedWebInput != null","capturePaused = state.isLoading || hasOverlayOpen || focusedWebInput != null")
s=rep(s,"latest.webViewEpoch != epoch || latest.isTabSwitcherOpen ||","latest.webViewEpoch != epoch || latest.isLoading || latest.isTabSwitcherOpen ||")
s=rep(s,"val baseInterval = if (powerSave) 125_000_000L else if (frame < fastUntil) 33_333_333L else 66_666_666L","val baseInterval = if (powerSave) 250_000_000L else if (frame < fastUntil) 41_666_667L else 200_000_000L")
s=rep(s,"kotlinx.coroutines.delay(260L)","kotlinx.coroutines.delay(350L)")
save("ui/SafariBrowserScreen.kt",s)

# Limit bitmap allocation size, not shader strength, tint, radius or layout.
s=load("data/WpeSurfaceSampler.kt")
s=rep(s,"val scale = minOf(1f, 450f / w, 960f / h)","val scale = minOf(1f, 320f / w, 720f / h)")
save("data/WpeSurfaceSampler.kt",s)

# Check a real UI process with the existing Compose test tags, without relying
# on an external search service. A second test submits a known HTTPS URL and
# verifies that the address UI actually leaves search and launches a WPEView.
test=root/"app/src/androidTest/java/com/example/WebKitStartupSmokeTest.kt"
test.parent.mkdir(parents=True,exist_ok=True)
test.write_text('''package com.example

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.wpewebkit.wpeview.WPEView

@RunWith(AndroidJUnit4::class)
class WebKitStartupSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun hasWebKit(view: View): Boolean {
        if (view is WPEView) return true
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            if (hasWebKit(view.getChildAt(i))) return true
        }
        return false
    }

    @Test fun coldStartAndSearchSubmission() {
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag("address_bar_pill", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            assertTrue("No WPE view should be constructed on the start page",
                !hasWebKit(compose.activity.window.decorView))
        }
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performTextInput("https://example.com")
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()
        compose.waitUntil(45_000) {
            var found = false
            compose.activity.runOnUiThread {
                found = hasWebKit(compose.activity.window.decorView)
            }
            // runOnUiThread posts asynchronously when called outside UI thread;
            // use the instrumented synchronous call to obtain the actual result.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                found = hasWebKit(compose.activity.window.decorView)
            }
            found
        }
        compose.runOnIdle {
            assertTrue(hasWebKit(compose.activity.window.decorView))
        }
    }
}
'''.replace('''            compose.activity.runOnUiThread {
                found = hasWebKit(compose.activity.window.decorView)
            }
            // runOnUiThread posts asynchronously when called outside UI thread;
            // use the instrumented synchronous call to obtain the actual result.
''',''),encoding="utf-8")

g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 10","versionCode = 11")
s=rep(s,'versionName = "3.7-webkit"','versionName = "3.8-webkit"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 3.8 startup stabilization prepared.")
