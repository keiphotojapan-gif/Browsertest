package com.example.diagnostics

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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.wpewebkit.wpeview.WPEView
import org.wpewebkit.wpeview.WPEViewClient

class WebKitProbeActivity : ComponentActivity() {
    @Volatile var probeResult = "PREPARING"
        private set
    private var page: WPEView? = null
    private var requested = false
    private var finished = false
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

    private fun surfaceReady(view: android.view.View): Boolean {
        if (view is android.view.SurfaceView) return view.isAttachedToWindow &&
            view.width > 0 && view.height > 0 && view.holder.surface.isValid
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            if (surfaceReady(view.getChildAt(i))) return true
        }
        return false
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
