package com.example

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.wpewebkit.wpeview.WPEView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Run against the minified release variant. Do not replace navigation with local HTML. */
@RunWith(AndroidJUnit4::class)
class LiveSearchReleaseSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun webKit(view: View): WPEView? {
        if (view is WPEView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            webKit(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun readySurface(view: View): Boolean {
        if (view is SurfaceView) return view.isAttachedToWindow && view.width > 0 &&
            view.height > 0 && view.holder.surface.isValid
        if (view is ViewGroup) for (i in 0 until view.childCount)
            if (readySurface(view.getChildAt(i))) return true
        return false
    }

    @Test fun actualGoogleSearchCompletesAndUiRemainsResponsive() {
        val main = Handler(Looper.getMainLooper())
        val query = "IANA reserved domains"
        compose.waitUntil(30_000L) {
            compose.onAllNodesWithTag("address_bar_pill", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        val activity = compose.activity
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true)
            .performTextInput(query)
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).performImeAction()

        val deadline = SystemClock.elapsedRealtime() + 60_000L
        var last = "No native page yet"
        var loaded = false
        while (SystemClock.elapsedRealtime() < deadline) {
            val pulse = CountDownLatch(1)
            val result = CountDownLatch(1)
            val state = AtomicReference<String>()
            val dom = AtomicReference<String?>()
            main.post {
                try {
                    val view = webKit(activity.window.decorView)
                    if (view == null) {
                        state.set("No native page")
                        result.countDown()
                    } else {
                        val current = Uri.parse(view.url.orEmpty())
                        state.set("host=" + current.host + " path=" + current.path +
                            " progress=" + view.progress + " surface=" + readySurface(view))
                        if (view.progress >= 100 && readySurface(view)) {
                            view.evaluateJavascript(
                                "({href:location.href,ready:document.readyState,title:document.title,text:(document.body?.innerText||'').slice(0,24000),iana:Array.from(document.links).some(a=>a.href.includes('iana.org'))})",
                                { value -> dom.set(value); result.countDown() })
                        } else result.countDown()
                    }
                } catch (e: Exception) {
                    state.set("Native call failed: " + e.javaClass.simpleName)
                    result.countDown()
                } finally { pulse.countDown() }
            }
            assertTrue("Browser UI thread unresponsive during actual search: " + last,
                pulse.await(5L, TimeUnit.SECONDS))
            result.await(3L, TimeUnit.SECONDS)
            last = state.get() ?: last
            android.util.Log.i("GlassSearch", last)
            val json = runCatching { JSONObject(dom.get().orEmpty()) }.getOrNull()
            if (json != null) {
                val actual = Uri.parse(json.optString("href"))
                val body = json.optString("text")
                val challenge = actual.path?.startsWith("/sorry") == true ||
                    actual.host?.startsWith("consent.") == true ||
                    body.contains("unusual traffic", ignoreCase = true) ||
                    body.contains("verify you are human", ignoreCase = true)
                assertFalse("Google returned an anti-bot/consent challenge: CI cannot verify real search results", challenge)
                loaded = actual.scheme == "https" &&
                    actual.host?.endsWith(".google.com") == true &&
                    actual.path == "/search" &&
                    actual.getQueryParameter("q") == query &&
                    json.optString("ready") == "complete" &&
                    body.contains("IANA", ignoreCase = true) &&
                    body.contains("reserved", ignoreCase = true) &&
                    json.optBoolean("iana")
                if (loaded) break
            }
            Thread.sleep(750L)
        }
        assertTrue("Real Google search did not complete: " + last, loaded)
        // Exercise chrome again after real search; page completion alone does
        // not prove that the activity still responds.
        compose.onNodeWithTag("address_bar_pill", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("address_search_input", useUnmergedTree = true).assertExists()
    }
}
