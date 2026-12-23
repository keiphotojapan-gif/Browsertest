"""Produce the single-engine GlassBrowser source tree from the historical base ZIP.

UI, glass shader settings, typography, icons and animation specifications stay unchanged.
"""
from pathlib import Path
import re
import subprocess
import sys

root = Path(sys.argv[1]).resolve()
scripts = Path(__file__).resolve().parent
for name, args in (
    ("upgrade_safari_31.py", []),
    ("upgrade_safari_35.py", []),
    ("upgrade_safari_36.py", ["--webkit"]),
):
    subprocess.run([sys.executable, str(scripts / name), str(root), *args], check=True)
base = root / "app/src/main/java/com/example"

def read(path):
    return (base / path).read_text(encoding="utf-8")

def write(path, content):
    (base / path).write_text(content, encoding="utf-8")
    print("Cleaned:", path)

def replace(s, a, b):
    if s.count(a) != 1:
        raise RuntimeError(f"Expected one anchor, found {s.count(a)}: {a[:120]}")
    return s.replace(a,b,1)

def remove_lines(s, predicate):
    return "".join(line for line in s.splitlines(keepends=True) if not predicate(line))

# The WPE host already replaces the original renderer at its only call site.
# Remove the unreachable Chromium AndroidView, callback plumbing and pool.
p = "ui/components/PageViewport.kt"
s = read(p)
a = s.rindex("/**", 0, s.index("@Composable\nprivate fun LiveWebViewContent("))
b = s.rindex("/**", a, s.index("@Composable\nfun PagePreviewCardContent("))
s = s[:a] + s[b:]
old_parameters = {
    "webViewPool", "bottomDockClearanceDp", "isActiveTab", "initialSnapshot", "reducedMotion",
    "onWebHistoryUpdated", "onWebIconReceived", "onHttpsUpgrade", "onBlockedConnection",
    "onRenderProcessGone", "onWebPermissionRequest", "onGeolocationPermissionRequest",
    "onWebFindResult", "onDownloadRequested", "onOpenExternalIntent",
    "onPopupWindowCreated", "onPopupWindowClosed", "onWebInputFocused",
    "onWebInputBlurred", "onDateTimePickerRequested",
}
# onOpenExternalIntent is also used by the offline fallback, so keep it.
old_parameters.remove("onOpenExternalIntent")
a = s.index("fun BrowserPageViewport(")
b = s.index("\n) {",a)
sig = s[a:b]
sig = remove_lines(sig, lambda l: l.strip().split(":",1)[0] in old_parameters)
s = s[:a]+sig+s[b:]
s = remove_lines(s,lambda l: l.strip() in {
    "import android.webkit.GeolocationPermissions","import android.webkit.PermissionRequest",
    "import android.webkit.WebView","import android.view.ViewGroup",
    "import androidx.core.view.doOnAttach","import androidx.compose.ui.viewinterop.AndroidView",
    "import com.example.data.TabWebViewPool","import com.example.data.FocusedWebInput",
    "import com.example.data.WebDateTimePickerRequest",
})
write(p,s)

p = "ui/SafariBrowserScreen.kt"
s = read(p)
a = s.index("    // Warm bounded WebView pool")
b = s.index("    var editorDialog",a)
s = s[:a]+s[b:]
a = s.index("                    BrowserPageViewport(")
b = s.index("\n                    )",a)
part = s[a:b]
a2 = part.index("                        isActiveTab = {")
b2 = part.index("                        onOpenUrl =",a2)
part = part[:a2]+part[b2:]
a2 = part.index("                        onPopupWindowCreated = {")
b2 = part.index("                        onWebInputFocused =",a2)
part = part[:a2]+part[b2:]
part = remove_lines(part,lambda l: l.strip().split(" =",1)[0] in old_parameters)
s = s[:a]+part+s[b:]
s = remove_lines(s,lambda l: l.strip() in {
    "import com.example.data.TabWebViewPool","import java.util.UUID",
    "import com.example.data.LiveBackdropSampler",
})
# Existing glass capture cadence, resolution, colors and effects are not retuned.
# Stop captures when the Activity is not resumed rather than merely started.
s = replace(s,"lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED)",
              "lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED)")
# Bitmap comparisons can scan an entire frame: keep this off the UI thread.
s = replace(s,"if (prior == null || !prior.sameAs(next)) currentSample = next",
              """val changed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            prior == null || !prior.sameAs(next)
                        }
                        if (changed) currentSample = next""")
write(p,s)

# Separate the WPE bridge from data model declarations. Preserve the existing
# app-level back/forward history and WPE JavaScript search behavior.
p = "data/BrowserModels.kt"
s = read(p)
a = s.rindex("/**",0,s.index("class WebViewController {"))
b = s.index("sealed class ResolvedNavigation",a)
s = s[:a]+s[b:]
s = remove_lines(s,lambda l: l.strip() in {
    "import android.webkit.WebView","import java.lang.ref.WeakReference",
    "import org.wpewebkit.wpeview.WPEView","import android.graphics.Bitmap",
    "import android.graphics.Canvas",
})
write(p,s)
write("data/WebViewController.kt",'''package com.example.data

import java.lang.ref.WeakReference
import org.wpewebkit.wpeview.WPEView
import org.json.JSONObject

/** The active WPE view is owned by AndroidView, never by a ViewModel. */
class WebViewController {
    private var ref: WeakReference<WPEView>? = null
    private var findQuery = ""

    fun attachWpe(view: WPEView) { ref = WeakReference(view) }
    fun detachWpe(view: WPEView) {
        if (ref?.get() === view) ref = null
    }
    fun getWpe(): WPEView? = ref?.get()
    fun reload() { getWpe()?.reload() }
    fun stopLoading() { getWpe()?.stopLoading() }
    fun scrollToTop() { getWpe()?.evaluateJavascript("window.scrollTo({top:0,behavior:'smooth'})", null) }
    fun findAllAsync(query: String) {
        findQuery = query
        if (query.isNotBlank()) {
            getWpe()?.evaluateJavascript("window.find(" + JSONObject.quote(query) + ",false,false,true)", null)
        } else clearMatches()
    }
    fun findNext(forward: Boolean) {
        if (findQuery.isNotBlank()) {
            getWpe()?.evaluateJavascript("window.find(" + JSONObject.quote(findQuery) + ",false," + (!forward) + ",true)", null)
        }
    }
    fun clearMatches() {
        findQuery = ""
        getWpe()?.evaluateJavascript("window.getSelection()?.removeAllRanges()", null)
    }
    fun moveFormFocus(delta: Int) {
        val dir = if (delta >= 0) 1 else -1
        getWpe()?.evaluateJavascript("window.__gbMoveFocus && window.__gbMoveFocus($dir);", null)
    }
    fun blurActiveFormField() {
        getWpe()?.evaluateJavascript("document.activeElement?.blur()", null)
    }
    fun insertTextIntoActiveField(text: String) {
        getWpe()?.evaluateJavascript("window.__gbInsertText && window.__gbInsertText(" + JSONObject.quote(text) + ");", null)
    }
    fun applyDateTimePickerValue(value: String) {
        getWpe()?.evaluateJavascript("window.__gbApplyPickerValue && window.__gbApplyPickerValue(" + JSONObject.quote(value) + ");", null)
    }
}
''')

p = "ui/BrowserViewModel.kt"
s = read(p)
# Chromium snapshots and native history were never available in the WPE edition.
a = s.index("    fun captureCurrentTabSnapshot() {")
b = s.index("    fun recordHttpsUpgrade()",a)
s = s[:a]+s[b:]
s = remove_lines(s,lambda l: l.strip() in {
    "captureCurrentTabSnapshot()", "if (open) captureCurrentTabSnapshot()",
    "import android.webkit.CookieManager",
    "import kotlinx.coroutines.flow.MutableSharedFlow","import kotlinx.coroutines.flow.SharedFlow",
    "import kotlinx.coroutines.flow.asSharedFlow",
} or "_evictWebViewEvents.tryEmit(" in l)
a = s.index("    /** Emits tabIds whose pooled WebView")
b = s.index("    private var toastJob",a)
s = s[:a]+s[b:]
a = s.index("        // Single-pass capture:")
b = s.index("\n        _uiState.update",a)
s = s[:a]+s[b:]
s = replace(s,"                    themeColorArgb = sampledTheme ?: tab.themeColorArgb,\n","")
a = s.index("    fun onWebHistoryUpdated(")
b = s.index("    fun onWebTitleReceived(",a)
s = s[:a]+s[b:]
for direction in ("Back","Forward"):
    a = s.index("        if (tab.renderMode == RenderMode.LiveWebView && webViewController.go"+direction+"()) {")
    b = s.index("\n        }",a)+len("\n        }")
    s = s[:a]+s[b:]
# The old CookieManager belongs to Chromium, not WPE. Never send its cookies
# or initialize that engine during downloads. The pinned WPE API has no cookie getter.
s = replace(s,'                CookieManager.getInstance().getCookie(safeUrl)?.let { addRequestHeader("Cookie", it) }\n',"")
a = s.index("        webViewController.get()?.let { wv ->")
b = s.index("        snapshotCache.clear()",a)
s = s[:a]+s[b:]
write(p,s)

# Remove only files whose call sites were deleted. The tab snapshot cache is
# retained for existing UI and future WebKit snapshots.
for path in ("data/TabWebViewPool.kt","data/LiveBackdropSampler.kt"):
    (base/path).unlink()
    print("Removed:",path)

# The former pool test targets the deleted renderer; replace it with a pure
# WebKit controller lifecycle test without native process initialization.
testdir = root/"app/src/test/java/com/example"
(testdir/"TabWebViewPoolTest.kt").unlink()
(testdir/"WebKitControllerTest.kt").write_text('''package com.example

import com.example.data.WebViewController
import org.junit.Assert.assertNull
import org.junit.Test

class WebKitControllerTest {
    @Test fun detachedControllerDoesNotCreateAnEngine() {
        val controller = WebViewController()
        controller.reload()
        controller.stopLoading()
        controller.scrollToTop()
        controller.findAllAsync("test")
        controller.findNext(true)
        controller.clearMatches()
        assertNull(controller.getWpe())
    }
}
''',encoding="utf-8")

# Eliminate overlapping asynchronous JS requests; do not change the visible
# scroll-detection cadence. Stop polling when the Activity is not in use.
p = "ui/components/WpeLiveContent.kt"
s = read(p)
s = replace(s,"import kotlinx.coroutines.delay","""import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive""")
a = s.index("        LaunchedEffect(engine, tabId, epoch) {")
b = s.index("        prompt?.let { request ->",a)
s = s[:a]+'''        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(engine, tabId, epoch, lifecycle) {
            val view = engine ?: return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var last: Int? = null
                var inFlight = false
                val pollScope = this
                while (currentCoroutineContext().isActive) {
                    if (!inFlight && active(view) && view.isAttachedToWindow && view.isShown && prompt == null) {
                        inFlight = true
                        view.evaluateJavascript("Math.round(window.scrollY)", { value ->
                            inFlight = false
                            if (pollScope.isActive && active(view)) {
                                val y = value?.trim('"')?.toIntOrNull()
                                if (y != null) {
                                    last?.let { old -> if (old != y) currentScroll(y, y - old) }
                                    last = y
                                }
                            }
                        })
                    }
                    delay(100)
                }
            }
        }
'''+s[b:]
write(p,s)

# The PixelCopy callback still runs on the main looper. Move only the bitmap
# composition to a worker; retain exactly the previous destination rectangle,
# color, resolution, and filtering.
p = "data/WpeSurfaceSampler.kt"
s = read(p)
s = replace(s,"import kotlinx.coroutines.suspendCancellableCoroutine","""import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext""")
s = replace(s,"        return try {\n            val out = Bitmap.createBitmap",
              "        return try {\n            withContext(Dispatchers.Default) {\n            val out = Bitmap.createBitmap")
s = replace(s,"            out\n        } finally { captured.recycle() }",
              "            out\n            }\n        } finally { captured.recycle() }")
write(p,s)

# One engine and one ABI per APK. The workflow can also build x86_64 on demand.
# Same app ID as the existing WebKit edition to preserve its local data.
g = root/"app/build.gradle.kts"
s = g.read_text(encoding="utf-8")
s = replace(s,"    minSdk = 31","""    minSdk = 31
    ndk {
      abiFilters += providers.gradleProperty("glassAbi").orElse("arm64-v8a").get()
    }""")
s = replace(s,"versionCode = 9","versionCode = 10")
s = replace(s,'versionName = "3.6-webkit-preview"','versionName = "3.7-webkit"')
g.write_text(s,encoding="utf-8")

# Fail early if a removed renderer is accidentally reconnected.
for f in base.rglob("*.kt"):
    content=f.read_text(encoding="utf-8")
    for bad in ("TabWebViewPool", "LiveWebViewContent(", "import android.webkit.WebView", "CookieManager.getInstance()", "LiveBackdropSampler"):
        if bad in content:
            raise RuntimeError(f"Legacy rendering reference {bad!r} in {f}")
print("GlassBrowser 3.7: WebKit-only source tree ready.")
