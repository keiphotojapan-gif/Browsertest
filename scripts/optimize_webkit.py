"""3.9: reduce app-side CPU copies and publish an optimized APK.
The pinned WPE native AAR remains unchanged. No pretend zero-copy.
"""
from pathlib import Path
import sys

root = Path(sys.argv[1]).resolve()
base = root / "app/src/main/java/com/example"
def edit(path, changes):
    p = base / path
    s = p.read_text(encoding="utf-8")
    for a,b in changes:
        if s.count(a) != 1:
            raise RuntimeError(f"{path}: expected one anchor, got {s.count(a)}: {a[:120]!r}")
        s = s.replace(a,b,1)
    p.write_text(s,encoding="utf-8")
    print("Optimized:",path)

# WPEView is a FrameLayout. Its Android scrollY is not the document's scrollY.
# Consume the existing JS scroll callback's conflated refresh events instead.
# Idle capture is slow; a short burst after motion catches the final frame.
p=base/"ui/SafariBrowserScreen.kt"
s=p.read_text(encoding="utf-8")
a=s.index("            var lastCapture = 0L",s.index("private fun LivePageGlassBackdrop("))
b=s.index("        }\n    }\n    val sample = currentSample",a)
s=s[:a]+'''            var fastUntil = 0L
            var backoffMs = 0L
            val events = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
            val collector = launch {
                refresh.collect { events.trySend(Unit) }
            }
            try {
                // No per-vsync polling while the page is idle. At most one copy
                // is outstanding, and scroll updates do not queue bitmap jobs.
                while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    val latest = viewModel.uiState.value
                    val webView = viewModel.webViewController.getWpe()
                    val eligible = latest.activeTab.id == tabId &&
                        latest.activeTab.currentUrl == url && latest.webViewEpoch == epoch &&
                        !latest.isLoading && !latest.isTabSwitcherOpen &&
                        !latest.isAddressBarExpanded && !latest.isShareSheetOpen &&
                        !latest.isBookmarksSheetOpen && !latest.isFindBarOpen &&
                        webView != null && webView.isAttachedToWindow && webView.isShown &&
                        webView.windowVisibility == android.view.View.VISIBLE &&
                        webView.url?.trimEnd('/') == url.trimEnd('/')
                    if (!eligible || webView == null) {
                        kotlinx.coroutines.delay(200L)
                        continue
                    }
                    val start = SystemClock.elapsedRealtime()
                    if (events.tryReceive().isSuccess) fastUntil = start + 400L
                    val next = WpeSurfaceSampler.capture(webView, themeTint.toArgb())
                    if (next != null) {
                        val now = viewModel.uiState.value
                        if (now.activeTab.id == tabId && now.activeTab.currentUrl == url &&
                            now.webViewEpoch == epoch && !now.isLoading &&
                            !now.isAddressBarExpanded && !now.isTabSwitcherOpen &&
                            !now.isShareSheetOpen && !now.isBookmarksSheetOpen &&
                            !now.isFindBarOpen && viewModel.webViewController.getWpe() === webView) {
                            val prior = currentSample
                            val changed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                prior == null || !prior.sameAs(next)
                            }
                            if (changed) currentSample = next else next.recycle()
                        } else next.recycle()
                    }
                    val cost = SystemClock.elapsedRealtime() - start
                    backoffMs = when {
                        next == null -> 400L
                        cost > 50L -> 200L
                        cost > 25L -> 100L
                        else -> 0L
                    }
                    val activeInterval = if (powerSave) 125L else 50L
                    val nowMs = SystemClock.elapsedRealtime()
                    if (nowMs < fastUntil) {
                        kotlinx.coroutines.delay((maxOf(activeInterval, backoffMs) - cost).coerceAtLeast(8L))
                    } else {
                        // Dynamic pages/video still refresh at 1 Hz when idle.
                        // A scroll event wakes the sampler early.
                        val event = kotlinx.coroutines.withTimeoutOrNull(maxOf(1000L, backoffMs)) {
                            events.receive()
                        }
                        if (event != null) fastUntil = SystemClock.elapsedRealtime() + 400L
                        if (backoffMs > 0) kotlinx.coroutines.delay(backoffMs)
                    }
                }
            } finally {
                collector.cancel()
                events.close()
            }
'''+s[b:]
# launch is normally already imported for browser gestures; add only if absent.
if "import kotlinx.coroutines.launch\n" not in s:
    s=s.replace("\nimport ","\nimport kotlinx.coroutines.launch\nimport ",1)
p.write_text(s,encoding="utf-8")

# Only one JS query in flight (existing 3.7 guard). Slow idle polling; promptly
# resume 100 ms polling for a brief period after real document motion.
p=base/"ui/components/WpeLiveContent.kt"
s=p.read_text(encoding="utf-8")
s=s.replace("                var inFlight = false\n                val pollScope", "                var inFlight = false\n                var movingUntil = 0L\n                val pollScope",1)
if "var movingUntil = 0L" not in s: raise RuntimeError("JS polling anchor not found")
s=s.replace("last?.let { old -> if (old != y) currentScroll(y, y - old) }",'''last?.let { old ->
                                        if (old != y) {
                                            movingUntil = android.os.SystemClock.elapsedRealtime() + 600L
                                            currentScroll(y, y - old)
                                        }
                                    }''',1)
s=s.replace("                    delay(100)\n","                    delay(if (android.os.SystemClock.elapsedRealtime() < movingUntil) 100L else 250L)\n",1)
p.write_text(s,encoding="utf-8")

# Keep release JNI entry points and resource identifiers intact. R8 is an
# application-level optimization, not a rebuild of libWPEWebKit.
g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
def replace(a,b):
    global s
    if s.count(a)!=1: raise RuntimeError("Gradle anchor: "+a)
    s=s.replace(a,b,1)
replace("versionCode = 11","versionCode = 12")
replace('versionName = "3.8-webkit"','versionName = "3.9-webkit"')
replace("      isMinifyEnabled = false","      isMinifyEnabled = true")
replace('      signingConfig = signingConfigs.getByName("release")','''      signingConfig = if (providers.gradleProperty("glassPreviewSigning").orNull == "true") {
        if (rootProject.file("debug.keystore").isFile) signingConfigs.getByName("debugConfig")
        else signingConfigs.getByName("debug")
      } else signingConfigs.getByName("release")''')
# A separately built, API-compatible WPE AAR can be supplied for experiments.
# Never silently change native versions or download unpinned preview binaries.
replace('  implementation("org.wpewebkit.wpeview:wpeview:0.3.3")','''  val localWpeAar = providers.gradleProperty("glassWpeAar").orNull
  if (localWpeAar != null) {
    require(file(localWpeAar).isFile) { "Missing custom WPE AAR" }
    implementation(files(localWpeAar))
    implementation("androidx.annotation:annotation:1.9.1")
  } else {
    implementation("org.wpewebkit.wpeview:wpeview:0.3.3")
  }''')
g.write_text(s,encoding="utf-8")
rules=root/"app/proguard-rules.pro"
with rules.open("a",encoding="utf-8") as f:
    f.write("""
# WPE callbacks, AIDL services, JNI and reflectively loaded process classes.
-keep class org.wpewebkit.** { *; }
-keep class org.freedesktop.gstreamer.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-keepattributes SourceFile,LineNumberTable
""")
print("GlassBrowser 3.9: app-side optimization prepared; native WPE version unchanged.")
