"""4.0: split app chrome from the WebKit runtime/session lifecycle.

Pinned to WPE Android 0.3.3. Does not change the native ABI, renderer shaders,
layout, typography, icons or animation specifications.
"""
from pathlib import Path
import re
import sys

root=Path(sys.argv[1]).resolve()
base=root/"app/src/main/java/com/example"

def read(path): return (base/path).read_text(encoding="utf-8")
def write(path,s):
    p=base/path
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text(s,encoding="utf-8")
    print("Updated:",path)
def rep(s,a,b):
    if s.count(a)!=1: raise RuntimeError(f"Expected one anchor ({s.count(a)}): {a[:120]!r}")
    return s.replace(a,b,1)

# WPEApplication v0.3.3 loads native libraries in its static initializer,
# before MainActivity's first frame. Reuse that initializer, but only when a
# navigation requires it in the UI process. Auxiliary processes still load the
# exact upstream libraries synchronously before their service onCreate.
# The native WKRuntime.initialize() / WPEContext / WPEView remain on the UI
# thread, as required by the upstream GLib/Android MessagePump implementation.
write("GlassApplication.kt",'''package com.example

import android.app.Application
import com.example.engine.EngineRuntime

class GlassApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != packageName) {
            EngineRuntime.initializeAuxiliaryProcess(this)
        }
    }
}
''')
write("engine/EngineRuntime.kt",'''package com.example.engine

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.wpewebkit.wpe.WKActivityObserver
import org.wpewebkit.wpe.WKVersions

/**
 * Application-facing runtime boundary for WPE Android 0.3.3.
 * Loading the JNI libraries is distinct from constructing the UI-bound WebKit
 * context. Upstream JNI_OnLoad registers mappings and versions; its native
 * GLib message pump is created later by WKRuntime.initialize().
 *
 * Do not use this pinned adapter with another WPE ABI without revalidation.
 */
object EngineRuntime {
    private val mutex = Mutex()
    @Volatile var nativeReady: Boolean = false
        private set
    private var activityObserver: WKActivityObserver? = null

    private fun loadUpstreamLibraries(context: Context) {
        Class.forName("org.wpewebkit.WPEApplication", true, context.classLoader)
    }

    fun initializeAuxiliaryProcess(context: Context) {
        val name = Application.getProcessName().substringAfter(':', "")
        if (name.matches(Regex("WPE(Web|Network|WebDriver)Process[0-9]*"))) {
            loadUpstreamLibraries(context)
        }
    }

    suspend fun prepare(context: Context) {
        val app = context.applicationContext as Application
        check(Application.getProcessName() == app.packageName)
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!nativeReady) {
                    StartupDiagnostics.mark(app, "WebKit JNIロード")
                    val started = SystemClock.elapsedRealtime()
                    loadUpstreamLibraries(app)
                    check(WKVersions.WEBKIT.isNotBlank()) { "WPE JNI versions were not initialized" }
                    nativeReady = true
                    Log.i("GlassStartup", "Native library load ms=" + (SystemClock.elapsedRealtime() - started))
                }
                StartupDiagnostics.mark(app, "WebKit素材準備")
                WpeStartupAssets.prepare(app)
            }
        }
        withContext(Dispatchers.Main.immediate) {
            // The upstream Application constructor normally registers this
            // observer. Our lazy application adapter must do that explicitly.
            if (activityObserver == null) {
                val observer = WKActivityObserver()
                app.registerActivityLifecycleCallbacks(observer)
                activityObserver = observer
                val activity = findActivity(context)
                if (activity is LifecycleOwner &&
                    activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    observer.onActivityStarted(activity)
                }
            }
        }
    }

    private fun findActivity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        return current as? Activity
    }

    fun requireUiThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "WebKit UI objects require the main looper" }
    }
}
''')

# A context owns the normal browsing network session. Reuse it across tab
# transitions rather than starting a new WPEContext and network session for
# every composition. Private browsing remains explicitly unsupported in this
# pinned edition; never share this context with private tabs.
write("engine/WebKitSession.kt",'''package com.example.engine

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import java.util.Collections
import java.util.IdentityHashMap
import org.wpewebkit.wpeview.WPEContext
import org.wpewebkit.wpeview.WPEView
import org.wpewebkit.wpeview.WPEViewClient

internal class WebKitSession {
    private var context: WPEContext? = null
    private val pages = Collections.newSetFromMap(IdentityHashMap<WPEView, Boolean>())
    private var closing = false

    fun createPage(uiContext: Context): WPEView {
        EngineRuntime.requireUiThread()
        check(EngineRuntime.nativeReady)
        check(!closing)
        val session = context ?: run {
            StartupDiagnostics.mark(uiContext, "WebKitセッション初期化")
            val started = SystemClock.elapsedRealtime()
            WPEContext(uiContext.applicationContext).also {
                context = it
                Log.i("GlassStartup", "WebKit context ms=" + (SystemClock.elapsedRealtime() - started))
            }
        }
        StartupDiagnostics.mark(uiContext, "WebKitページ生成")
        val started = SystemClock.elapsedRealtime()
        return WPEView(session).also {
            pages.add(it)
            Log.i("GlassStartup", "WebKit page ms=" + (SystemClock.elapsedRealtime() - started))
        }
    }

    fun releasePage(view: WPEView) {
        EngineRuntime.requireUiThread()
        if (!pages.remove(view)) return
        // Never deliver stale callbacks to another selected tab.
        try {
            view.setWPEChromeClient(null)
            view.setWPEViewClient(WPEViewClient())
            view.stopLoading()
            (view.parent as? ViewGroup)?.removeView(view)
        } finally {
            try { view.destroy() } finally {
                if (closing) releaseIdle()
            }
        }
    }

    fun releaseIdle() {
        EngineRuntime.requireUiThread()
        if (pages.isNotEmpty()) return
        val idle = context ?: return
        context = null
        idle.destroy()
    }

    fun close() {
        EngineRuntime.requireUiThread()
        closing = true
        releaseIdle()
    }
}
''')

# Move the existing engine-specific code out of persistent browser data.
moves={
    "WebViewController.kt":"WebKitPageController.kt",
    "WpeStartupAssets.kt":"WpeStartupAssets.kt",
    "WpeSurfaceSampler.kt":"WpeSurfaceSampler.kt",
    "StartupDiagnostics.kt":"StartupDiagnostics.kt",
}
for old,new in moves.items():
    s=read("data/"+old)
    s=rep(s,"package com.example.data","package com.example.engine")
    if old=="WebViewController.kt":
        s=rep(s,"class WebViewController {","class WebKitPageController {")
        s=rep(s,"    private var findQuery = \"\"","""    private var findQuery = ""
    private val session = WebKitSession()
    fun createPage(context: android.content.Context): WPEView = session.createPage(context)
    fun releasePage(view: WPEView) {
        detachWpe(view)
        session.releasePage(view)
    }
    fun releaseIdleSession() = session.releaseIdle()
    fun close() = session.close()""")
    write("engine/"+new,s)
    (base/"data"/old).unlink()

# All production and test imports follow the new engine boundary.
for scope in (root/"app/src/main/java",root/"app/src/test/java",root/"app/src/androidTest/java"):
    for p in scope.rglob("*.kt"):
        s=p.read_text(encoding="utf-8")
        t=s
        for old,new in moves.items():
            t=t.replace("com.example.data."+old[:-3],"com.example.engine."+new[:-3])
        # Rename every reference, including parameter annotations such as
        # webViewController: WebViewController in PageViewport.kt.
        t=re.sub(r"\bWebViewController\b", "WebKitPageController", t)
        if t!=s: p.write_text(t,encoding="utf-8")
        
p=base/"ui/BrowserViewModel.kt"
s=p.read_text(encoding="utf-8")
s=rep(s,"        super.onCleared()\n        snapshotCache.clear()","""        super.onCleared()
        webViewController.close()
        snapshotCache.clear()""")
p.write_text(s,encoding="utf-8")

# SharedPreferences loading already uses IO. Defer constructing the preference
# object too so that no preference load starts before the first composition.
p=base/"data/BrowserPersistence.kt"
s=p.read_text(encoding="utf-8")
s=rep(s,"    private val prefs: SharedPreferences =\n        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)","""    private val appContext = context.applicationContext
    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }""")
p.write_text(s,encoding="utf-8")

# The upstream WKWebView constructor adds its internal SurfaceView on the next
# UI cycle. Do not call loadUrl inside factory, before that view exists.
p=base/"ui/components/WpeLiveContent.kt"
s=p.read_text(encoding="utf-8")
s=rep(s,"import com.example.engine.WpeStartupAssets","import com.example.engine.EngineRuntime")
s=rep(s,"            WpeStartupAssets.prepare(hostContext)","            EngineRuntime.prepare(hostContext)")
# A missing native dependency must fail the navigation, not crash the chrome.
s=rep(s,"        } catch (error: Exception) {\n            android.util.Log.e(\"GlassStartup\", \"WebKit asset initialization failed\", error)\n            currentError(latestUrl, -1, \"WebKitの準備に失敗しました\")\n        }","""        } catch (error: Exception) {
            android.util.Log.e("GlassStartup", "WebKit preparation failed", error)
            currentError(latestUrl, -1, "WebKitの準備に失敗しました")
        } catch (error: LinkageError) {
            android.util.Log.e("GlassStartup", "WebKit native loader failed", error)
            currentError(latestUrl, -1, "WebKitライブラリを読み込めません")
        }""")
s=rep(s,"    var assetsReady by remember(tabId, epoch) { mutableStateOf(false) }","""    var assetsReady by remember(tabId, epoch) { mutableStateOf(false) }
    var viewReady by remember(tabId, epoch) { mutableStateOf(false) }""")
s=rep(s,"                factory = { context ->\n                    try {","""                factory = { context ->
                    var created: WPEView? = null
                    try {""")
s=rep(s,"                        WPEView(context).apply {\n                        controller.attachWpe(this)","""                        controller.createPage(context).apply {
                        created = this
                        controller.attachWpe(this)""")
s=rep(s,"                        setWPEViewClient(object : WPEViewClient() {\n                            override fun onPageStarted","""                        setWPEViewClient(object : WPEViewClient() {
                            override fun onViewReady(view: WPEView) {
                                if (active(view)) viewReady = true
                            }
                            override fun onPageStarted""")
s=rep(s,"""                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) {
                                    // App-level history controls navigation until native history
                                    // can be reconciled without duplicating entries.
                                    currentStarted(pageUrl)
                                    currentFinished(pageUrl, false, false)""","""                                val priorUrl = pending
                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) {
                                    if (priorUrl != pageUrl) currentStarted(pageUrl)
                                    currentFinished(pageUrl, false, false)""")
s=rep(s,"""                        if (url.startsWith("https://")) {
                            pending = url
                            StartupDiagnostics.mark(context, "初回ページ要求")
                            loadUrl(url)
                        }
                        }""","""                        // First navigation is dispatched after onViewReady.
                        }""")
for typ in ("RuntimeException","LinkageError"):
    a="                    } catch (error: "+typ+") {\n                        android.util.Log.e(\"GlassStartup\","
    b="                    } catch (error: "+typ+") {\n                        created?.let { failed -> runCatching { controller.releasePage(failed) } }\n                        if (engine === created) engine = null\n                        android.util.Log.e(\"GlassStartup\","
    s=rep(s,a,b)
a=s.index("                update = { nativeView ->")
b=s.index("                modifier = Modifier.fillMaxSize(),",a)
s=s[:a]+'''                update = { },
                onRelease = { nativeView ->
                    val view = nativeView as? WPEView ?: return@AndroidView
                    runCatching { prompt?.cancel?.invoke() }
                    prompt = null
                    if (engine === view) {
                        engine = null
                        viewReady = false
                    }
                    runCatching { controller.releasePage(view) }.onFailure {
                        android.util.Log.e("GlassStartup", "WebKit page release failed", it)
                    }
                },
'''+s[b:]
s=rep(s,"        val lifecycle = LocalLifecycleOwner.current.lifecycle","""        // One non-blocking navigation dispatch per selected URL. Wait for the
        // native surface to be attached instead of forcing creation in factory.
        LaunchedEffect(engine, viewReady, url) {
            val view = engine ?: return@LaunchedEffect
            if (!viewReady || !url.startsWith("https://") || pending == url || view.url == url) {
                return@LaunchedEffect
            }
            val ready = kotlinx.coroutines.withTimeoutOrNull(8000L) {
                while (active(view) && !hasReadySurface(view)) delay(32L)
                active(view) && hasReadySurface(view)
            } == true
            if (!active(view)) return@LaunchedEffect
            if (!ready) {
                currentError(url, -1, "WebKitの描画面を準備できませんでした")
                return@LaunchedEffect
            }
            pending = url
            StartupDiagnostics.mark(view.context, "WebKitページ要求")
            try {
                view.loadUrl(url)
            } catch (error: RuntimeException) {
                android.util.Log.e("GlassStartup", "WebKit navigation failed", error)
                currentError(url, -1, "ページを読み込めませんでした")
            }
        }
        val lifecycle = LocalLifecycleOwner.current.lifecycle""")
s=rep(s,"if (!inFlight && active(view) && view.isAttachedToWindow && view.isShown && view.progress >= 100 && prompt == null)","if (!inFlight && viewReady && pending.isNotEmpty() && active(view) && view.isAttachedToWindow && view.isShown && view.progress >= 100 && prompt == null)")
s+='''
private fun hasReadySurface(view: View): Boolean {
    if (view is android.view.SurfaceView) return view.isAttachedToWindow && view.holder.surface.isValid
    if (view is ViewGroup) for (i in 0 until view.childCount) {
        if (hasReadySurface(view.getChildAt(i))) return true
    }
    return false
}
'''
p.write_text(s,encoding="utf-8")

# Add a lifecycle-scoped watchdog to capture the actual Java/native entry point
# on a main-loop stall. No pages, text, URLs or files leave the device.
write("engine/UiResponsivenessMonitor.kt",'''package com.example.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class UiResponsivenessMonitor {
    private val handler = Handler(Looper.getMainLooper())
    private val postedAt = AtomicLong(0L)
    private var executor: ScheduledExecutorService? = null
    private val ack = Runnable { postedAt.set(0L) }

    fun start() {
        if (executor != null) return
        val worker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "GlassUiMonitor").apply { isDaemon = true }
        }
        executor = worker
        var reported = false
        worker.scheduleAtFixedRate({
            val now = SystemClock.elapsedRealtime()
            val sent = postedAt.get()
            if (sent == 0L) {
                reported = false
                if (postedAt.compareAndSet(0L, now)) handler.post(ack)
            } else if (!reported && now - sent > 2500L) {
                reported = true
                val stack = Looper.getMainLooper().thread.stackTrace.take(40).joinToString("\\n")
                Log.w("GlassWatchdog", "Main loop unresponsive for " + (now - sent) + " ms\\n" + stack)
            }
        }, 0L, 1000L, TimeUnit.MILLISECONDS)
    }

    fun stop() {
        executor?.shutdownNow()
        executor = null
        handler.removeCallbacks(ack)
        postedAt.set(0L)
    }
}
'''.replace("\\\\n","\\n"))
s=read("MainActivity.kt")
s=rep(s,"    private val browserViewModel: BrowserViewModel by viewModels()","""    private val browserViewModel: BrowserViewModel by viewModels()
    private val uiMonitor = com.example.engine.UiResponsivenessMonitor()

    override fun onStart() {
        super.onStart()
        uiMonitor.start()
    }

    override fun onStop() {
        uiMonitor.stop()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { browserViewModel.webViewController.releaseIdleSession() }
        }
    }""")
write("MainActivity.kt",s)

manifest=root/"app/src/main/AndroidManifest.xml"
s=manifest.read_text(encoding="utf-8")
s=rep(s,'android:name="org.wpewebkit.WPEApplication"','android:name=".GlassApplication"\\n        tools:replace="android:name"'.replace("\\n","\n"))
manifest.write_text(s,encoding="utf-8")

# A real instrumentation test, not just a check that a WPEView object exists.
# Verify cold start without JNI, real address input, a mapped native surface,
# local HTML/JavaScript rendering and a responsive chrome after navigation.
test=root/"app/src/androidTest/java/com/example/WebKitStartupSmokeTest.kt"
test.write_text('''package com.example

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.engine.EngineRuntime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.wpewebkit.wpeview.WPEView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class WebKitStartupSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun webKit(view: View): WPEView? {
        if (view is WPEView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            webKit(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun surfaceReady(view: View): Boolean {
        if (view is SurfaceView) return view.holder.surface.isValid
        if (view is ViewGroup) for (i in 0 until view.childCount)
            if (surfaceReady(view.getChildAt(i))) return true
        return false
    }

    @Test fun coldStartAndSearchSubmission() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitUntil(30_000L) {
            compose.onAllNodesWithTag("address_bar_pill", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            assertFalse("Cold start must not load native WebKit", EngineRuntime.nativeReady)
            assertNull(webKit(compose.activity.window.decorView))
        }
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true)
            .performTextInput("https://example.com")
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()
        compose.waitUntil(60_000L) {
            var ready = false
            instrumentation.runOnMainSync {
                val view = webKit(compose.activity.window.decorView)
                ready = view != null && surfaceReady(view) && view.originalUrl?.startsWith("https://example.com") == true
            }
            ready
        }
        // Exercise WebKit rendering and JavaScript without relying on an
        // external website's availability. Stop the pending HTTPS request.
        instrumentation.runOnMainSync {
            val view = checkNotNull(webKit(compose.activity.window.decorView))
            view.stopLoading()
            view.loadHtml("<html><head><title>GlassSmoke</title></head><body><p id='proof'>WebKit OK</p></body></html>",
                "https://example.com/")
        }
        compose.waitUntil(30_000L) {
            var loaded = false
            instrumentation.runOnMainSync {
                loaded = webKit(compose.activity.window.decorView)?.title == "GlassSmoke"
            }
            loaded
        }
        val callback = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        instrumentation.runOnMainSync {
            checkNotNull(webKit(compose.activity.window.decorView)).evaluateJavascript(
                "document.getElementById('proof').textContent", { value ->
                    ok.set(value?.contains("WebKit OK") == true)
                    callback.countDown()
                })
        }
        assertTrue("JavaScript result timed out", callback.await(10L, TimeUnit.SECONDS))
        assertTrue("Native WebKit page was not rendered", ok.get())
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).assertExists()
    }
}
''',encoding="utf-8")

g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 12","versionCode = 13")
s=rep(s,'versionName = "3.9-webkit"','versionName = "4.0-webkit"')
g.write_text(s,encoding="utf-8")
# Catch incomplete controller renames before running the Kotlin compiler.
for scope in (root/"app/src/main/java", root/"app/src/test/java", root/"app/src/androidTest/java"):
    for p in scope.rglob("*.kt"):
        if re.search(r"\bWebViewController\b", p.read_text(encoding="utf-8")):
            raise RuntimeError(f"Obsolete controller reference: {p}")
print("GlassBrowser 4.0: separated runtime, session, page and chrome.")


# 4.1: stage auxiliary-process files before the first WebKit context. The
# upstream v0.3.3 WebProcessService and NetworkProcessService synchronously
# extract these same assets inside Service.onCreate(). Keep codecs and all
# original features. Leave the official fallback intact when staging fails.
s=read("engine/WpeStartupAssets.kt")
a=s.index("            val version = WKVersions.versionedAssets(\"ui_process\")")
b=s.index("\n        }\n    }\n\n    private fun copyTree",a)
s=s[:a]+'''            val uiVersion = WKVersions.versionedAssets("ui_process")
            if (ServiceUtils.needAssets(app, uiVersion)) {
                copyTree(app.assets, abiSource(app.assets, "injected-bundles"),
                    File(app.filesDir, "injected-bundles"))
                copyTree(app.assets, "mime", File(app.filesDir, "mime"))
                complete(app, uiVersion)
            }
            // The service performs these extractions on its main looper.
            // Mark only fully successful copies as prepared.
            stageOptional(app, "web_process") {
                copyTree(app.assets, abiSource(app.assets, "gstreamer-1.0"),
                    File(app.filesDir, "gstreamer-1.0"))
                copyTree(app.assets, "fontconfig/fonts.conf",
                    File(app.filesDir, "fontconfig/fonts.conf"))
            }
            stageOptional(app, "network_process") {
                copyTree(app.assets, abiSource(app.assets, "gio"), File(app.filesDir, "gio"))
            }'''+s[b:]
s=rep(s,"    private fun copyTree(assets: AssetManager, source: String, target: File) {",'''    private fun abiSource(assets: AssetManager, path: String): String =
        Build.SUPPORTED_ABIS.asSequence().map { "$path/$it" }
            .firstOrNull { assets.list(it)?.isNotEmpty() == true }
            ?: throw IOException("No assets for current ABI: $path")

    private fun complete(app: Context, version: String) {
        ServiceUtils.saveAssetsVersion(app, version)
        if (ServiceUtils.needAssets(app, version)) throw IOException("Asset marker could not be saved")
    }

    private fun stageOptional(app: Context, component: String, copy: () -> Unit) {
        val version = WKVersions.versionedAssets(component)
        if (!ServiceUtils.needAssets(app, version)) return
        try {
            copy()
            complete(app, version)
            android.util.Log.i("GlassStartup", "Prepared " + component)
        } catch (e: IOException) {
            android.util.Log.w("GlassStartup", "Using upstream asset fallback for " + component, e)
        }
    }

    private fun copyTree(assets: AssetManager, source: String, target: File) {''')
write("engine/WpeStartupAssets.kt",s)

# Persist the stall stack outside the main looper, including a timestamp.
# No automatic transmission; a separate diagnostic process can read it
# even when the normal browser is stuck.
s=read("engine/UiResponsivenessMonitor.kt")
s=rep(s,"class UiResponsivenessMonitor {","class UiResponsivenessMonitor(private val context: android.content.Context) {")
needle='                Log.w("GlassWatchdog", "Main loop unresponsive for " + (now - sent) + " ms\\n" + stack)'
s=rep(s,needle,r'''                val report = "Time: " + java.util.Date() + "\nMain loop stalled for " +
                    (now - sent) + " ms\n" + stack
                Log.w("GlassWatchdog", report)
                runCatching {
                    val file = android.util.AtomicFile(java.io.File(context.noBackupFilesDir, "glass-ui-stall.txt"))
                    val stream = file.startWrite()
                    try {
                        stream.write(report.toByteArray(Charsets.UTF_8))
                        file.finishWrite(stream)
                    } catch (e: Exception) {
                        file.failWrite(stream)
                    }
                }''')
write("engine/UiResponsivenessMonitor.kt",s)
s=read("MainActivity.kt")
s=rep(s,"private val uiMonitor = com.example.engine.UiResponsivenessMonitor()",
        "private val uiMonitor by lazy { com.example.engine.UiResponsivenessMonitor(applicationContext) }")
s=rep(s,"    override fun onCreate(savedInstanceState: Bundle?) {",
        "    override fun onCreate(savedInstanceState: Bundle?) {\n        uiMonitor.start()")
write("MainActivity.kt",s)

# Diagnostic activity runs in :diagnostics, with no WPE or Compose dependency
# and no access to page snapshots or browser database. The user can review
# the OS trace before choosing to copy or share it.
write("diagnostics/DiagnosticsActivity.kt",r'''package com.example.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DiagnosticsActivity : ComponentActivity() {
    private var report = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val body = TextView(this).apply {
            text = "診断情報を読み込んでいます"
            textSize = 13f
            setTextIsSelectable(true)
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        val copy = button("診断情報をコピー") {
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("GlassBrowser diagnostic", report))
        }.apply { isEnabled = false }
        val share = button("診断情報を共有") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, report)
            }, "診断情報を共有"))
        }.apply { isEnabled = false }
        val refresh = button("再読み込み") {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { collectReport() }
                report = result
                body.text = result
                copy.isEnabled = true
                share.isEnabled = true
            }
        }
        content.addView(TextView(this).apply {
            text = "GlassBrowser 応答停止診断"
            textSize = 20f
        })
        content.addView(TextView(this).apply {
            text = "端末内の診断情報です。共有前に内容を確認してください。"
            textSize = 13f
        })
        content.addView(copy)
        content.addView(share)
        content.addView(refresh)
        content.addView(button("WebKit単体テスト（ガラスなし）") {
            startActivity(Intent(this, WebKitProbeActivity::class.java))
        })
        content.addView(ScrollView(this).apply { addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(content)
        refresh.performClick()
    }

    private fun collectReport(): String = buildString {
        append("GlassBrowser 4.1 diagnostic\n")
        append("Android API ").append(android.os.Build.VERSION.SDK_INT)
            .append(" / ").append(android.os.Build.MANUFACTURER).append(" ")
            .append(android.os.Build.MODEL).append('\n')
        val stall = File(noBackupFilesDir, "glass-ui-stall.txt")
        if (stall.isFile) {
            append("\n--- Last main-loop stall ---\n")
            append(runCatching { stall.readText().take(24000) }.getOrElse { it.javaClass.simpleName })
            append('\n')
        }
        val manager = getSystemService(ActivityManager::class.java)
        val failures = runCatching {
            manager?.getHistoricalProcessExitReasons(null, 0, 16).orEmpty()
        }.getOrDefault(emptyList()).filter {
            it.reason in setOf(ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
        }.take(4)
        if (failures.isEmpty() && !stall.isFile) append("\n応答停止・異常終了の記録はありません。")
        for ((index, entry) in failures.withIndex()) {
            append("\n--- Exit ---\n")
            append(java.util.Date(entry.timestamp)).append('\n')
            append("process=").append(entry.processName)
            append(" reason=").append(entry.reason).append(" status=").append(entry.status)
            append(" pss=").append(entry.pss).append(" KB\n")
            if (index == 0) {
                runCatching {
                    entry.traceInputStream?.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0
                        while (total < buffer.size) {
                            val n = input.read(buffer, total, buffer.size - total)
                            if (n <= 0) break
                            total += n
                        }
                        append(String(buffer, 0, total, Charsets.UTF_8))
                        if (total == buffer.size) append("\n[trace truncated]")
                    }
                }
            }
            append('\n')
        }
    }
}
''')

# The bare probe is deliberately independent of all browser chrome, the
# persistent tab store, and PixelCopy. It uses the pinned upstream WPEView.
write("diagnostics/WebKitProbeActivity.kt",r'''package com.example.diagnostics

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.example.engine.EngineRuntime
import com.example.engine.StartupDiagnostics
import com.example.engine.UiResponsivenessMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.wpewebkit.wpeview.WPEView
import org.wpewebkit.wpeview.WPEViewClient

class WebKitProbeActivity : ComponentActivity() {
    @Volatile var probeResult = "PREPARING"
        private set
    private var page: WPEView? = null
    private val monitor by lazy { UiResponsivenessMonitor(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        monitor.start()
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(this).apply { text = "WebKit単体テスト：準備中"; setPadding(16,16,16,16) }
        root.addView(status)
        setContentView(root)
        fun report(result: String) {
            probeResult = result
            status.text = "WebKit単体テスト：$result"
            android.util.Log.i("GlassProbe", result)
        }
        lifecycleScope.launch {
            try {
                EngineRuntime.prepare(this@WebKitProbeActivity)
                StartupDiagnostics.mark(this@WebKitProbeActivity, "単体テスト・ビュー生成")
                val view = WPEView(this@WebKitProbeActivity)
                page = view
                view.setWPEViewClient(object : WPEViewClient() {
                    override fun onViewReady(view: WPEView) {
                        if (page !== view) return
                        report("LOADING")
                        view.loadHtml("<html><head><title>GlassProbe</title></head><body><p id='proof'>WebKit OK</p></body></html>", "https://example.com/")
                    }
                    override fun onPageFinished(view: WPEView, pageUrl: String) {
                        if (page !== view || view.title != "GlassProbe") return
                        view.evaluateJavascript("document.getElementById('proof').textContent") { value ->
                            if (page === view) report(if (value?.contains("WebKit OK") == true) "OK" else "JS_FAILED")
                        }
                    }
                })
                root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("FAILED: " + e.javaClass.simpleName)
            } catch (e: LinkageError) {
                report("FAILED: " + e.javaClass.simpleName)
            }
        }
    }

    override fun onDestroy() {
        monitor.stop()
        val view = page
        page = null
        if (view != null) {
            runCatching {
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
            }
        }
        super.onDestroy()
    }
}
''')
manifest=root/"app/src/main/AndroidManifest.xml"
s=manifest.read_text(encoding="utf-8")
s=rep(s,"    </application>",'''        <activity
            android:name=".diagnostics.DiagnosticsActivity"
            android:exported="true"
            android:process=":diagnostics"
            android:label="GlassBrowser 診断">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <activity android:name=".diagnostics.WebKitProbeActivity" android:exported="false" />
    </application>''')
manifest.write_text(s,encoding="utf-8")

# Independently test the engine with no Compose, glass or network. Run this
# in a separate instrumentation invocation from the full browser test.
test=root/"app/src/androidTest/java/com/example/BareWebKitSmokeTest.kt"
test.write_text('''package com.example

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.diagnostics.WebKitProbeActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BareWebKitSmokeTest {
    @Test fun localHtmlAndJavascript() {
        ActivityScenario.launch(WebKitProbeActivity::class.java).use { scenario ->
            lateinit var probe: WebKitProbeActivity
            scenario.onActivity { probe = it }
            val deadline = android.os.SystemClock.elapsedRealtime() + 60_000L
            while (probe.probeResult in setOf("PREPARING", "LOADING") &&
                android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(200)
            }
            assertEquals("Bare WPE did not finish", "OK", probe.probeResult)
        }
    }
}
''',encoding="utf-8")
g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 13","versionCode = 14")
s=rep(s,'versionName = "4.0-webkit"','versionName = "4.1-webkit"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 4.1: auxiliary asset staging and independent ANR diagnostics.")


# 4.2: respond to the actual 4.1 emulator logs. The load-finished event
# and title notification are independent upstream signals. Do not interpret
# absence of a title at that instant as a broken WebKit engine.
s=read("diagnostics/WebKitProbeActivity.kt")
s=rep(s,"import kotlinx.coroutines.launch","import kotlinx.coroutines.launch\nimport kotlinx.coroutines.delay\nimport kotlinx.coroutines.withTimeoutOrNull")
s=rep(s,"    private var page: WPEView? = null","    private var page: WPEView? = null\n    private var requested = false\n    private var finished = false")
a=s.index("                    override fun onViewReady(view: WPEView) {")
b=s.index("\n                })",a)
s=s[:a]+r'''                    override fun onViewReady(view: WPEView) {
                        if (page !== view || requested) return
                        requested = true
                        lifecycleScope.launch {
                            val ready = withTimeoutOrNull(8000L) {
                                while (page === view && !surfaceReady(view)) delay(32L)
                                page === view && surfaceReady(view)
                            } == true
                            if (page !== view) return@launch
                            if (!ready) {
                                report("SURFACE_TIMEOUT")
                                return@launch
                            }
                            report("LOADING")
                            view.loadHtml("<html><head><title>GlassProbe</title></head><body><p id='proof'>WebKit OK</p></body></html>", "https://example.com/")
                            delay(30000L)
                            if (page === view && !finished) report("LOAD_TIMEOUT")
                        }
                    }
                    override fun onPageStarted(view: WPEView, pageUrl: String) {
                        if (page === view) android.util.Log.i("GlassProbe", "onPageStarted")
                    }
                    override fun onPageFinished(view: WPEView, pageUrl: String) {
                        if (page !== view || finished || !requested) return
                        finished = true
                        android.util.Log.i("GlassProbe", "onPageFinished: title=" + view.title + " progress=" + view.progress)
                        report("VERIFYING")
                        lifecycleScope.launch {
                            // Let the load callback unwind before calling into WebKit.
                            delay(150L)
                            if (page !== view) return@launch
                            view.evaluateJavascript("document.getElementById('proof')?.textContent") { value ->
                                if (page === view) {
                                    android.util.Log.i("GlassProbe", "DOM verification result=" + value)
                                    report(if (value?.contains("WebKit OK") == true) "OK" else "JS_FAILED")
                                }
                            }
                            delay(10000L)
                            if (page === view && probeResult == "VERIFYING") report("JS_TIMEOUT")
                        }
                    }'''+s[b:]
s=rep(s,"    override fun onDestroy() {",'''    private fun surfaceReady(view: android.view.View): Boolean {
        if (view is android.view.SurfaceView) return view.isAttachedToWindow &&
            view.width > 0 && view.height > 0 && view.holder.surface.isValid
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            if (surfaceReady(view.getChildAt(i))) return true
        }
        return false
    }

    override fun onDestroy() {''')
write("diagnostics/WebKitProbeActivity.kt",s)
# Upstream scanner executable is absent in the packaged Android build; the
# log shows repeated unsuccessful spawn attempts. Limit this workaround to
# the WPE WebProcess, which already falls back to in-process scanning.
# Preserve all media codecs; this is not a memory optimization guarantee.
s=read("engine/EngineRuntime.kt")
s=rep(s,'            loadUpstreamLibraries(context)\n        }\n    }\n\n    suspend fun prepare', '''            if (name.startsWith("WPEWebProcess")) {
                runCatching {
                    android.system.Os.setenv("GST_REGISTRY_FORK", "no", true)
                }.onFailure { Log.w("GlassStartup", "Cannot configure GStreamer registry scanning", it) }
            }
            loadUpstreamLibraries(context)
        }
    }

    suspend fun prepare''')
write("engine/EngineRuntime.kt",s)

test=root/"app/src/androidTest/java/com/example/BareWebKitSmokeTest.kt"
s=test.read_text(encoding="utf-8")
s=rep(s,'setOf("PREPARING", "LOADING")','setOf("PREPARING", "LOADING", "VERIFYING")')
test.write_text(s,encoding="utf-8")

# Keep the full test's DOM check, rather than waiting on a title notification.
# It still must prove successful native JavaScript execution.
test=root/"app/src/androidTest/java/com/example/WebKitStartupSmokeTest.kt"
s=test.read_text(encoding="utf-8")
s=rep(s,'loaded = webKit(compose.activity.window.decorView)?.title == "GlassSmoke"','loaded = webKit(compose.activity.window.decorView)?.progress == 100')
s=rep(s,'assertTrue("Native WebKit page was not rendered", ok.get())','assertTrue("Native WebKit DOM verification failed", ok.get())')
test.write_text(s,encoding="utf-8")
g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 14","versionCode = 15")
s=rep(s,'versionName = "4.1-webkit"','versionName = "4.2-webkit"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 4.2: surface-ready probe and Android GStreamer scanner workaround.")


# 4.3: the 4.2 device trace proves that a standalone WPEView loads local
# HTML/JS, but the browser's AndroidView never receives surfaceCreated.
# Give the native renderer a real, measured FrameLayout first; instantiate
# WPE only after the host is attached. Keep the native view outside Compose
# capture/transforms and use the same Activity-context constructor as the
# successful bare probe. The controller remains the sole page owner.
s=read("engine/WebKitSession.kt")
a=s.index("        val session = context ?: run {")
b=s.index("\n    fun releasePage(",a)
s=s[:a]+'''        StartupDiagnostics.mark(uiContext, "WebKitページ生成")
        val started = SystemClock.elapsedRealtime()
        return WPEView(uiContext).also {
            pages.add(it)
            Log.i("GlassStartup", "WebKit page ms=" + (SystemClock.elapsedRealtime() - started))
        }
    }
'''+s[b:]
# WPEView(Context) owns its context and destroys it itself. Do not construct
# or destroy a second shared native context while isolating this failure.
s=rep(s,"import org.wpewebkit.wpeview.WPEContext\n","")
s=rep(s,"    private var context: WPEContext? = null\n","")
s=rep(s,"        val idle = context ?: return\n        context = null\n        idle.destroy()",
      "        // Each current page owns its WPEContext; there is no idle native context.")
write("engine/WebKitSession.kt",s)

s=read("ui/components/WpeLiveContent.kt")
s=rep(s,"    var viewReady by remember(tabId, epoch) { mutableStateOf(false) }",
        """    var viewReady by remember(tabId, epoch) { mutableStateOf(false) }
    var nativeHost by remember(tabId, epoch) { mutableStateOf<FrameLayout?>(null) }""")
a=s.index("        if (assetsReady) key(tabId, epoch) {")
b=s.index("        val lifecycle = LocalLifecycleOwner.current.lifecycle",a)
# Preserve the actual existing WPE callbacks and all security/dialog settings.
c=s.index("                        controller.createPage(context).apply {",a)
d=s.index("                        // First navigation is dispatched after onViewReady.",c)
callbacks=s[c:d].replace("                        controller.createPage(context).apply {","                val view = controller.createPage(context).apply {",1)
callbacks=rep(callbacks,"                        engine = this\n","")
callbacks=rep(callbacks,"                                if (active(view)) viewReady = true",
    '                                if (active(view)) android.util.Log.i("GlassStartup", "WPE onViewReady")')
s=s[:a]+'''        if (assetsReady) key(tabId, epoch) {
            AndroidView(
                factory = { context ->
                    FrameLayout(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        nativeHost = this
                    }
                },
                update = { },
                onRelease = { host ->
                    val view = (0 until host.childCount)
                        .map { host.getChildAt(it) }.filterIsInstance<WPEView>().firstOrNull()
                    if (nativeHost === host) nativeHost = null
                    if (view != null) {
                        if (engine === view) {
                            runCatching { prompt?.cancel?.invoke() }
                            prompt = null
                            engine = null
                            viewReady = false
                        }
                        runCatching { controller.releasePage(view) }.onFailure {
                            android.util.Log.e("GlassStartup", "WebKit page release failed", it)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // The renderer is never constructed during Compose's factory/measure.
        // The same native FrameLayout pattern succeeds in the bare WPE probe.
        LaunchedEffect(nativeHost, tabId, epoch) {
            val host = nativeHost ?: return@LaunchedEffect
            val deadline = android.os.SystemClock.elapsedRealtime() + 12000L
            while (nativeHost === host &&
                (!host.isAttachedToWindow || host.width <= 0 || host.height <= 0) &&
                android.os.SystemClock.elapsedRealtime() < deadline) delay(32L)
            if (nativeHost !== host) return@LaunchedEffect
            if (!host.isAttachedToWindow || host.width <= 0 || host.height <= 0) {
                android.util.Log.e("GlassStartup", "Native host not laid out: " + host.width + "x" + host.height)
                currentError(latestUrl, -1, "WebKitの表示領域を準備できませんでした")
                return@LaunchedEffect
            }
            android.util.Log.i("GlassStartup", "Native host attached: " + host.width + "x" + host.height)
            val context = host.context
            var created: WPEView? = null
            try {
'''+callbacks+'''                }
                host.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ))
                engine = view
                android.util.Log.i("GlassStartup", "WPE child added to measured native host")
            } catch (error: RuntimeException) {
                created?.let { failed -> runCatching { controller.releasePage(failed) } }
                if (engine === created) engine = null
                android.util.Log.e("GlassStartup", "WPEView initialization failed", error)
                currentError(latestUrl, -1, "WebKit初期化に失敗しました")
            } catch (error: LinkageError) {
                created?.let { failed -> runCatching { controller.releasePage(failed) } }
                if (engine === created) engine = null
                android.util.Log.e("GlassStartup", "WPE native library could not load", error)
                currentError(latestUrl, -1, "WebKitライブラリを読み込めません")
            }
        }

        // A valid, nonzero native SurfaceView is the readiness signal, not
        // just onViewReady. Use wall time so virtual animation time in Compose
        // tests cannot expire the native rendering deadline prematurely.
        LaunchedEffect(engine, url) {
            val view = engine ?: return@LaunchedEffect
            if (!url.startsWith("https://") || pending == url || view.url == url) return@LaunchedEffect
            val deadline = android.os.SystemClock.elapsedRealtime() + 15000L
            while (active(view) && !hasReadySurface(view) &&
                android.os.SystemClock.elapsedRealtime() < deadline) delay(32L)
            if (!active(view)) return@LaunchedEffect
            if (!hasReadySurface(view)) {
                android.util.Log.e("GlassStartup", "WPE surface timeout: attached=" + view.isAttachedToWindow +
                    " size=" + view.width + "x" + view.height + " children=" + view.childCount)
                currentError(url, -1, "WebKitの描画面を準備できませんでした")
                return@LaunchedEffect
            }
            viewReady = true
            pending = url
            StartupDiagnostics.mark(view.context, "WebKitページ要求")
            android.util.Log.i("GlassStartup", "WPE surface ready: " + view.width + "x" + view.height)
            try {
                view.loadUrl(url)
            } catch (error: RuntimeException) {
                android.util.Log.e("GlassStartup", "WebKit navigation failed", error)
                currentError(url, -1, "ページを読み込めませんでした")
            }
        }
'''+s[b:]
s=rep(s,"    if (view is android.view.SurfaceView) return view.isAttachedToWindow && view.holder.surface.isValid",
    "    if (view is android.view.SurfaceView) return view.isAttachedToWindow && view.width > 0 && view.height > 0 && view.holder.surface.isValid")
write("ui/components/WpeLiveContent.kt",s)
g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 15","versionCode = 16")
s=rep(s,'versionName = "4.2-webkit"','versionName = "4.3-webkit"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 4.3: measured native host before WPE surface construction.")


# 4.4: the 4.3 trace confirms that the WPE host itself is attached and measured,
# and onViewReady fires. The *nested* PageSurfaceView never gets a surface.
# WPE adds that child asynchronously after AndroidView has already measured
# its host. Reconcile the child's real layout once after onViewReady; do not
# issue a navigation until Android has created the actual Surface.
s=read("ui/components/WpeLiveContent.kt")
s=rep(s,'                                if (active(view)) android.util.Log.i("GlassStartup", "WPE onViewReady")',r'''                                if (active(view)) {
                                    android.util.Log.i("GlassStartup", "WPE onViewReady")
                                    view.post {
                                        if (active(view)) synchronizeNativeSurface(view)
                                    }
                                }''')
s=rep(s,r'''            val deadline = android.os.SystemClock.elapsedRealtime() + 15000L
            while (active(view) && !hasReadySurface(view) &&
                android.os.SystemClock.elapsedRealtime() < deadline) delay(32L)''',r'''            val start = android.os.SystemClock.elapsedRealtime()
            val deadline = start + 15000L
            var retried = false
            while (active(view) && !hasReadySurface(view) &&
                android.os.SystemClock.elapsedRealtime() < deadline) {
                if (!retried && android.os.SystemClock.elapsedRealtime() - start >= 1000L &&
                    findNativeSurface(view) != null) {
                    retried = true
                    synchronizeNativeSurface(view)
                }
                delay(32L)
            }''')
s=rep(s,r'''                android.util.Log.e("GlassStartup", "WPE surface timeout: attached=" + view.isAttachedToWindow +
                    " size=" + view.width + "x" + view.height + " children=" + view.childCount)''',r'''                android.util.Log.e("GlassStartup", "WPE surface timeout: " + describeNativeTree(view))''')
s+=r'''

/** WPE 0.3.3 adds its internal SurfaceView in a posted runnable.
 * The Compose AndroidView host may have completed its measure/layout before
 * that happens. Explicitly measure only the affected native subtree, using
 * the existing host bounds. No size/inset changes to the Compose layout.
 */
private fun synchronizeNativeSurface(view: WPEView) {
    val host = view.parent as? FrameLayout ?: return
    val surface = findNativeSurface(view) ?: return
    val width = host.width
    val height = host.height
    if (!host.isAttachedToWindow || !view.isAttachedToWindow ||
        !view.isShown || width <= 0 || height <= 0) return
    if (surface.holder.surface.isValid && surface.width > 0 && surface.height > 0) return
    android.util.Log.i("GlassStartup", "Surface before layout: " + describeNativeTree(view))
    // Use the attachment lifecycle on Android 14+ for this visible page, so a
    // transient visibility change during keyboard/chrome motion does not tear
    // down the native buffer. The surface is still released on detachment.
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        surface.setSurfaceLifecycle(android.view.SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
    }
    surface.layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    surface.forceLayout()
    view.forceLayout()
    host.forceLayout()
    val exactWidth = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val exactHeight = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    host.measure(exactWidth, exactHeight)
    host.layout(host.left, host.top, host.left + width, host.top + height)
    // Ensure the late-added child has a frame, not merely a measured size.
    if (surface.width <= 0 || surface.height <= 0) {
        view.measure(exactWidth, exactHeight)
        view.layout(0, 0, width, height)
        if (surface.width <= 0 || surface.height <= 0) {
            surface.measure(exactWidth, exactHeight)
            surface.layout(0, 0, width, height)
        }
    }
    host.requestLayout()
    host.rootView.requestLayout()
    host.rootView.postInvalidateOnAnimation()
    android.util.Log.i("GlassStartup", "Surface after layout: " + describeNativeTree(view))
}

private fun findNativeSurface(view: View): android.view.SurfaceView? {
    if (view is android.view.SurfaceView) return view
    if (view is ViewGroup) for (i in 0 until view.childCount) {
        findNativeSurface(view.getChildAt(i))?.let { return it }
    }
    return null
}

private fun describeNativeTree(view: View): String {
    val surface = findNativeSurface(view)
    fun state(v: View): String = v.javaClass.simpleName +
        "{size=" + v.width + "x" + v.height +
        ", measured=" + v.measuredWidth + "x" + v.measuredHeight +
        ", attached=" + v.isAttachedToWindow + ", shown=" + v.isShown +
        ", visibility=" + v.visibility + ", windowVisibility=" + v.windowVisibility +
        ", hardware=" + v.isHardwareAccelerated + "}"
    return state(view) + " / " + (surface?.let {
        state(it) + ", valid=" + it.holder.surface.isValid
    } ?: "no SurfaceView")
}
'''
write("ui/components/WpeLiveContent.kt",s)

g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 16","versionCode = 17")
s=rep(s,'versionName = "4.3-webkit"','versionName = "4.4-webkit"')
g.write_text(s,encoding="utf-8")
print("GlassBrowser 4.4: reconcile the late-added WPE SurfaceView layout.")
