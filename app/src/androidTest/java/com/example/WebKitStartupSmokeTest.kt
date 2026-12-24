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
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).assertExists()
    }
}
