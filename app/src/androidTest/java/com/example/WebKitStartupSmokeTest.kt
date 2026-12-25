package com.example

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

    @Test fun liveHttpsNavigationWithoutSyntheticHtml() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitUntil(30_000L) {
            compose.onAllNodesWithTag("address_bar_pill", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true)
            .performTextInput("https://example.com/")
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()
        // Unlike the offline fixture test, do not stop or replace this HTTPS load.
        compose.waitUntil(60_000L) {
            var ready = false
            instrumentation.runOnMainSync {
                val view = webKit(compose.activity.window.decorView)
                ready = view != null && surfaceReady(view) && view.progress == 100 &&
                    view.title?.contains("Example Domain", ignoreCase = true) == true
            }
            ready
        }
        // Load completion/title may precede DOM availability. Check actual
        // remote text in a bounded retry loop, never substitute loadHtml.
        val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
        var body: String? = null
        do {
            val done = CountDownLatch(1)
            val result = java.util.concurrent.atomic.AtomicReference<String?>()
            instrumentation.runOnMainSync {
                checkNotNull(webKit(compose.activity.window.decorView)).evaluateJavascript(
                    "(function(){return document.body ? document.body.textContent : null;})()", { value ->
                        result.set(value)
                        done.countDown()
                    })
            }
            if (done.await(3L, TimeUnit.SECONDS)) body = result.get()
            if (body?.contains("Example Domain", ignoreCase = true) == true) break
            Thread.sleep(250L)
        } while (android.os.SystemClock.elapsedRealtime() < deadline)
        android.util.Log.i("GlassTest", "HTTPS DOM result length=" + (body?.length ?: -1))
        assertTrue("Live HTTPS page did not render real content", body?.contains("Example Domain", ignoreCase = true) == true)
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
                loaded = webKit(compose.activity.window.decorView)?.progress == 100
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
        assertTrue("Native WebKit DOM verification failed", ok.get())

        if (BuildConfig.GLASS_GPU_EXPERIMENTAL) {
        // Prove that the actual browser backdrop consumes GPU-backed frames.
        // The page animation creates new native frames without network access.
        val initial = com.example.engine.GpuBackdropMetrics.frames.get()
        val durations = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val worker = android.os.HandlerThread("GlassFrameMetrics").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            durations.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION))
        }
        try {
            instrumentation.runOnMainSync {
                compose.activity.window.addOnFrameMetricsAvailableListener(
                    listener, android.os.Handler(worker.looper))
                checkNotNull(webKit(compose.activity.window.decorView)).evaluateJavascript(
                    "let n=0; let t=setInterval(()=>{document.body.style.backgroundColor=n++%2?'red':'blue';if(n>280)clearInterval(t)},50)", null)
            }
            compose.waitUntil(25_000L) {
                com.example.engine.GpuBackdropMetrics.frames.get() >= initial + 3 &&
                    com.example.engine.GpuBackdropMetrics.drawnSequence.get() > initial
            }
            val ordered = durations.filter { it > 0 }.sorted()
            val p95 = if (ordered.isEmpty()) -1.0 else
                ordered[((ordered.size - 1) * 0.95).toInt()] / 1e6
            android.util.Log.i("GlassPerf", "windowFrames=" + ordered.size +
                " p95ms=" + p95 + " gpuFrames=" +
                (com.example.engine.GpuBackdropMetrics.frames.get() - initial))
            assertTrue("No window frame metrics", ordered.isNotEmpty())
        } finally {
            instrumentation.runOnMainSync {
                compose.activity.window.removeOnFrameMetricsAvailableListener(listener)
            }
            worker.quitSafely()
        }
        } else {
            assertEquals("Recovery must not use experimental GPU frame tap", 0L, com.example.engine.GpuBackdropMetrics.frames.get())
        }
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).assertExists()
    }
}
