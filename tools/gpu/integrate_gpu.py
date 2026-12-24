"""Install the GPU backdrop consumer, retaining all existing chrome styling."""
from pathlib import Path
import sys
root=Path(sys.argv[1])
base=root/"app/src/main/java/com/example"
p=base/"ui/SafariBrowserScreen.kt"
s=p.read_text()
a=s.index("    var currentSample by remember",s.index("private fun LivePageGlassBackdrop("))
s=s[:a]+'''    var sample by remember(tabId, url, epoch) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }
    var bounds by remember(tabId, url, epoch) {
        mutableStateOf<android.graphics.Rect?>(null)
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(tabId, url, epoch, captureEnabled, capturePaused, lifecycle) {
        if (!captureEnabled) {
            sample = null
            return@LaunchedEffect
        }
        if (capturePaused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            var attached: org.wpewebkit.wpeview.WPEView? = null
            try {
                while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    val view = viewModel.webViewController.getWpe()
                    if (view !== attached) {
                        attached?.setGlassConsumer(null)
                        attached = view
                        view?.setGlassConsumer { buffer ->
                            val state = viewModel.uiState.value
                            if (state.activeTab.id == tabId && state.activeTab.currentUrl == url &&
                                state.webViewEpoch == epoch && !state.isLoading &&
                                viewModel.webViewController.getWpe() === view) {
                                val image = android.graphics.Bitmap.wrapHardwareBuffer(buffer, null)
                                if (image != null) {
                                    val location = IntArray(2)
                                    view.getLocationInWindow(location)
                                    bounds = android.graphics.Rect(location[0], location[1],
                                        location[0] + view.width, location[1] + view.height)
                                    sample = image
                                    com.example.engine.GpuMetrics.frames.incrementAndGet()
                                }
                            }
                        }
                    }
                    // Only lifecycle/attachment monitoring; no pixel or JS reads.
                    kotlinx.coroutines.delay(200L)
                }
            } finally {
                attached?.setGlassConsumer(null)
            }
        }
    }
    val bitmap = sample
    val rect = bounds
    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(themeTint)) {
        if (bitmap != null && rect != null && rect.width() > 0 && rect.height() > 0) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            Image(
                bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.offset(
                    x = with(density) { rect.left.toDp() },
                    y = with(density) { rect.top.toDp() },
                ).size(
                    width = with(density) { rect.width().toDp() },
                    height = with(density) { rect.height().toDp() },
                ),
            )
        }
    }
}
'''
for imp in ("androidx.compose.foundation.layout.offset","androidx.compose.foundation.layout.size"):
    if "import "+imp+"\n" not in s: s=s.replace("\nimport ","\nimport "+imp+"\nimport ",1)
s=s.replace("import com.example.engine.WpeSurfaceSampler\n","")
p.write_text(s)
# No PixelCopy in the live glass path.
(base/"engine/GpuMetrics.kt").write_text('''package com.example.engine
object GpuMetrics {
    val frames = java.util.concurrent.atomic.AtomicLong()
}
''')
# Ensure release unregisters the native callback before destroying its owner.
p=base/"engine/WebKitSession.kt"
s=p.read_text()
a="            view.setWPEChromeClient(null)"
assert s.count(a)==1
p.write_text(s.replace(a,"            view.setGlassConsumer(null)\n"+a))
g=root/"app/build.gradle.kts"
s=g.read_text()
assert s.count('versionName = "4.4-webkit"')==1
s=s.replace('versionName = "4.4-webkit"','versionName = "5.0-gpu-preview"').replace("versionCode = 17","versionCode = 18")
g.write_text(s)
# Measure actual hardware-buffer delivery and window frame timings using the
# existing full browser smoke test; do not waive its DOM validation.
p=root/"app/src/androidTest/java/com/example/WebKitStartupSmokeTest.kt"
s=p.read_text()
a='        assertTrue("Native WebKit DOM verification failed", ok.get())'
assert s.count(a)==1
s=s.replace(a,a+'''
        val durations = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val worker = android.os.HandlerThread("FrameMetrics").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            durations.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION))
        }
        val initial = com.example.engine.GpuMetrics.frames.get()
        try {
            instrumentation.runOnMainSync {
                compose.activity.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(worker.looper))
                checkNotNull(webKit(compose.activity.window.decorView)).evaluateJavascript(
                    "let n=0; let t=setInterval(()=>{document.body.style.backgroundColor=n++%2?'red':'blue';if(n>80)clearInterval(t)},50)", null)
            }
            compose.waitUntil(20_000L) { com.example.engine.GpuMetrics.frames.get() > initial }
            Thread.sleep(4500L)
            val ordered = durations.filter { it > 0 }.sorted()
            val p95 = if (ordered.isEmpty()) -1.0 else ordered[((ordered.size-1)*0.95).toInt()]/1e6
            android.util.Log.i("GlassPerf", "windowFrames=" + ordered.size + " p95ms=" + p95 +
                " gpuFrames=" + (com.example.engine.GpuMetrics.frames.get()-initial))
            assertTrue("No window metrics", ordered.isNotEmpty())
        } finally {
            instrumentation.runOnMainSync { compose.activity.window.removeOnFrameMetricsAvailableListener(listener) }
            worker.quitSafely()
        }
''')
p.write_text(s)
print("5.0 hardware-buffer backdrop and performance probe installed")
