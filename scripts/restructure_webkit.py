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
