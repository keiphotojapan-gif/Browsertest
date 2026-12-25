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

        fun checkRemotePage(target: String, markers: List<String>) {
            compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
            compose.onNodeWithTag("address_search_input", useUnmergedTree = true)
                .performTextReplacement(target)
            compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()
            val expected = android.net.Uri.parse(target)
            compose.waitUntil(60_000L) {
                var ready = false
                instrumentation.runOnMainSync {
                    val view = webKit(compose.activity.window.decorView)
                    val actual = android.net.Uri.parse(view?.url.orEmpty())
                    ready = view != null && surfaceReady(view) && view.progress == 100 &&
                        actual.scheme == "https" && actual.host == expected.host &&
                        actual.path == expected.path
                }
                ready
            }
            // Read actual remote DOM, including URL and readyState, not a
            // synthetic loadHtml fixture or an exact website heading.
            val deadline = android.os.SystemClock.elapsedRealtime() + 12_000L
            var last: org.json.JSONObject? = null
            var success = false
            do {
                val done = CountDownLatch(1)
                val result = java.util.concurrent.atomic.AtomicReference<String?>()
                instrumentation.runOnMainSync {
                    checkNotNull(webKit(compose.activity.window.decorView)).evaluateJavascript(
                        "({href:location.href,ready:document.readyState,title:document.title,text:(document.body?.innerText||'').slice(0,12000)})",
                        { value -> result.set(value); done.countDown() })
                }
                if (done.await(3L, TimeUnit.SECONDS)) {
                    last = runCatching { org.json.JSONObject(result.get().orEmpty()) }.getOrNull()
                    val obj = last
                    if (obj != null) {
                        val actual = android.net.Uri.parse(obj.optString("href"))
                        val body = obj.optString("text")
                        success = actual.scheme == "https" && actual.host == expected.host &&
                            actual.path == expected.path && obj.optString("ready") == "complete" &&
                            markers.all { body.contains(it, ignoreCase = true) }
                        if (success) break
                    }
                }
                Thread.sleep(350L)
            } while (android.os.SystemClock.elapsedRealtime() < deadline)
            // These are fixed, public test pages only; never log user browsing.
            android.util.Log.i("GlassTest", "HTTPS host=" + expected.host +
                " title=" + last?.optString("title") +
                " body=" + last?.optString("text")?.take(350) + " success=" + success)
            assertTrue("Real HTTPS content check failed for " + expected.host, success)
        }
        // example.com explicitly discourages relying on it for testing.
        checkRemotePage("https://www.iana.org/domains/reserved", listOf("example.com", "example.org"))
        // Verify that the Google search origin can serve real HTTPS content,
        // without interpreting an anti-bot challenge as search results.
        checkRemotePage("https://www.google.com/robots.txt", listOf("User-agent:", "Disallow:"))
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
            .performTextInput("GlassBrowser test query")
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()
        compose.waitUntil(60_000L) {
            var ready = false
            instrumentation.runOnMainSync {
                val view = webKit(compose.activity.window.decorView)
                val requested = android.net.Uri.parse(view?.originalUrl.orEmpty())
                ready = view != null && surfaceReady(view) && requested.host == "www.google.com" &&
                    requested.path == "/search" && requested.getQueryParameter("q") == "GlassBrowser test query"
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
