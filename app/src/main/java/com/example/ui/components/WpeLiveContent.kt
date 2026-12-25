package com.example.ui.components

import android.net.http.SslError
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.LocalContext
import com.example.engine.EngineRuntime
import com.example.engine.StartupDiagnostics
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.WebKitPageController
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import org.wpewebkit.wpeview.WPEView
import org.wpewebkit.wpeview.WPEViewClient
import org.wpewebkit.wpeview.WPEChromeClient
import org.wpewebkit.wpeview.WPEJsResult
import org.wpewebkit.wpeview.WPEJsPromptResult

private data class WebPrompt(
    val origin: String, val message: String, val initial: String? = null,
    val confirm: (String) -> Unit, val cancel: () -> Unit, val alert: Boolean = false,
)

@Composable
fun WpeLiveContent(
    tabId: String, url: String, epoch: Int, controller: WebKitPageController,
    onStarted: (String) -> Unit,
    onFinished: (String, Boolean, Boolean) -> Unit,
    onProgress: (Int) -> Unit,
    onTitle: (String?, String?) -> Unit,
    onError: (String, Int, String) -> Unit,
    onScroll: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentStarted by rememberUpdatedState(onStarted)
    val currentFinished by rememberUpdatedState(onFinished)
    val currentProgress by rememberUpdatedState(onProgress)
    val currentTitle by rememberUpdatedState(onTitle)
    val currentError by rememberUpdatedState(onError)
    val currentScroll by rememberUpdatedState(onScroll)
    var prompt by remember(tabId, epoch) { mutableStateOf<WebPrompt?>(null) }
    var engine by remember(tabId, epoch) { mutableStateOf<WPEView?>(null) }
    var pending by remember(tabId, epoch) { mutableStateOf("") }
    val hostContext = LocalContext.current
    var assetsReady by remember(tabId, epoch) { mutableStateOf(false) }
    var viewReady by remember(tabId, epoch) { mutableStateOf(false) }
    var nativeHost by remember(tabId, epoch) { mutableStateOf<FrameLayout?>(null) }
    val latestUrl by rememberUpdatedState(url)
    LaunchedEffect(tabId, epoch) {
        // Give search dismissal/keyboard motion time to finish before native startup.
        androidx.compose.runtime.withFrameNanos { }
        delay(240L)
        try {
            StartupDiagnostics.mark(hostContext, "WebKit素材準備")
            EngineRuntime.prepare(hostContext)
            assetsReady = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            android.util.Log.e("GlassStartup", "WebKit preparation failed", error)
            currentError(latestUrl, -1, "WebKitの準備に失敗しました")
        } catch (error: LinkageError) {
            android.util.Log.e("GlassStartup", "WebKit native loader failed", error)
            currentError(latestUrl, -1, "WebKitライブラリを読み込めません")
        }
    }
    fun active(view: WPEView): Boolean = controller.getWpe() === view
    Box(modifier.fillMaxSize()) {
        if (assetsReady) key(tabId, epoch) {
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
                val view = controller.createPage(context).apply {
                        created = this
                        controller.attachWpe(this)
                        settings.setAllowFileAccessFromFileURLs(false)
                        settings.setAllowUniversalAccessFromFileURLs(false)
                        settings.setDisableWebSecurity(false)
                        settings.setMediaPlaybackRequiresUserGesture(true)
                        setWPEViewClient(object : WPEViewClient() {
                            override fun onViewReady(view: WPEView) {
                                if (active(view)) {
                                    android.util.Log.i("GlassStartup", "WPE onViewReady")
                                    view.post {
                                        if (active(view)) synchronizeNativeSurface(view)
                                    }
                                }
                            }
                            override fun onPageStarted(view: WPEView, pageUrl: String) {
                                if (!active(view)) return
                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) currentStarted(pageUrl)
                            }
                            override fun onPageFinished(view: WPEView, pageUrl: String) {
                                if (!active(view)) return
                                val priorUrl = pending
                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) {
                                    if (priorUrl != pageUrl) currentStarted(pageUrl)
                                    currentFinished(pageUrl, false, false)
                                    StartupDiagnostics.mark(view.context, "ページ表示済み")
                                }
                            }
                            override fun onNavigationFailure(view: WPEView, failedUrl: String,
                                code: Int, processTerminated: Boolean) {
                                if (!active(view)) return
                                // A canceled or superseded navigation must not
                                // overwrite the active tab. The callback is
                                // posted by the wrapper after native unwinding.
                                if (!processTerminated && failedUrl.isNotBlank() &&
                                    failedUrl.trimEnd('/') != pending.trimEnd('/') &&
                                    failedUrl.trimEnd('/') != latestUrl.trimEnd('/')) return
                                viewReady = false
                                StartupDiagnostics.mark(view.context, if (processTerminated)
                                    "WebKit content process terminated" else "WebKit navigation failed")
                                currentError(latestUrl, code, if (processTerminated)
                                    "WebKitの表示プロセスが停止しました。再読み込みしてください。"
                                else "ページの読み込みに失敗しました。通信状態を確認してください。")
                            }
                            override fun onReceivedSslError(view: WPEView,
                                handler: WPEViewClient.SslErrorHandler, error: SslError) {
                                handler.cancel()
                                if (active(view)) currentError(error.url.orEmpty(), -11, "TLS証明書を検証できませんでした")
                            }
                        })
                        setWPEChromeClient(object : WPEChromeClient {
                            override fun onProgressChanged(view: WPEView, progress: Int) {
                                if (active(view)) currentProgress(progress)
                            }
                            override fun onReceivedTitle(view: WPEView, title: String) {
                                if (active(view)) currentTitle(view.url, title)
                            }
                            override fun onJsAlert(view: WPEView, pageUrl: String, message: String, result: WPEJsResult): Boolean {
                                if (!active(view)) { result.confirm(); return true }
                                prompt?.cancel?.invoke()
                                prompt = WebPrompt(pageUrl, message, confirm = { result.confirm() },
                                    cancel = { result.confirm() }, alert = true)
                                return true
                            }
                            override fun onJsConfirm(view: WPEView, pageUrl: String, message: String, result: WPEJsResult): Boolean {
                                if (!active(view)) { result.cancel(); return true }
                                prompt?.cancel?.invoke()
                                prompt = WebPrompt(pageUrl, message, confirm = { result.confirm() }, cancel = { result.cancel() })
                                return true
                            }
                            override fun onJsPrompt(view: WPEView, pageUrl: String, message: String, defaultValue: String, result: WPEJsPromptResult): Boolean {
                                if (!active(view)) { result.cancel(); return true }
                                prompt?.cancel?.invoke()
                                prompt = WebPrompt(pageUrl, message, defaultValue, { result.confirm(it) }, { result.cancel() })
                                return true
                            }
                            override fun onJsBeforeUnload(view: WPEView, pageUrl: String, message: String, result: WPEJsResult): Boolean =
                                onJsConfirm(view, pageUrl, message, result)
                        })
                }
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
            val start = android.os.SystemClock.elapsedRealtime()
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
            }
            if (!active(view)) return@LaunchedEffect
            if (!hasReadySurface(view)) {
                android.util.Log.e("GlassStartup", "WPE surface timeout: " + describeNativeTree(view))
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
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(engine, tabId, epoch, lifecycle) {
            val view = engine ?: return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var last: Int? = null
                var inFlight = false
                var movingUntil = 0L
                val pollScope = this
                while (currentCoroutineContext().isActive) {
                    if (!inFlight && viewReady && pending.isNotEmpty() && active(view) && view.isAttachedToWindow && view.isShown && view.progress >= 100 && prompt == null) {
                        inFlight = true
                        view.evaluateJavascript("Math.round(window.scrollY)", { value ->
                            inFlight = false
                            if (pollScope.isActive && active(view)) {
                                val y = value?.trim('"')?.toIntOrNull()
                                if (y != null) {
                                    last?.let { old ->
                                        if (old != y) {
                                            movingUntil = android.os.SystemClock.elapsedRealtime() + 600L
                                            currentScroll(y, y - old)
                                        }
                                    }
                                    last = y
                                }
                            }
                        })
                    }
                    delay(if (android.os.SystemClock.elapsedRealtime() < movingUntil) 100L else 250L)
                }
            }
        }
        prompt?.let { request ->
            var value by remember(request) { mutableStateOf(request.initial.orEmpty()) }
            SafariPrompt(title = com.example.data.extractHost(request.origin), message = request.message,
                cancelLabel = if (request.alert) null else "キャンセル",
                onConfirm = { prompt = null; request.confirm(value) },
                onDismiss = { prompt = null; request.cancel() }) {
                if (request.initial != null) SafariPromptField("入力", value, { value = it })
            }
        }
    }
}

private fun hasReadySurface(view: View): Boolean {
    if (view is android.view.SurfaceView) return view.isAttachedToWindow && view.width > 0 && view.height > 0 && view.holder.surface.isValid
    if (view is ViewGroup) for (i in 0 until view.childCount) {
        if (hasReadySurface(view.getChildAt(i))) return true
    }
    return false
}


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
