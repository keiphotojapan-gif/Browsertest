"""3.6: shared custom dialogs and true WPE surface experiment."""
from pathlib import Path
import sys

root=Path(sys.argv[1])
base=root/"app/src/main/java/com/example"
webkit="--webkit" in sys.argv[2:]

def load(path): return (base/path).read_text(encoding="utf-8")
def save(path,s):
    p=base/path
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text(s,encoding="utf-8")
    print("Updated",path)
def rep(s,a,b):
    if s.count(a)!=1: raise RuntimeError(f"Expected one anchor ({s.count(a)}): {a[:100]}")
    return s.replace(a,b,1)
def imp(s,name):
    if "import "+name+"\n" not in s: s=s.replace("\nimport ","\nimport "+name+"\nimport ",1)
    return s

# Both builds: remove Material alert UI. Use a custom dialog window for keyboard focus,
# accessibility and back handling; the surface intentionally uses the regular alert material.
s=load("ui/components/BrowserSheets.kt")
a=s.index("@Composable\nfun LinkEditorDialog(")
s=s[:a]+'''@Composable
fun LinkEditorDialog(
    dialogTitle: String,
    initialTitle: String,
    initialUrl: String,
    onSave: (title: String, url: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    SafariPrompt(
        title = dialogTitle,
        onDismiss = onDismiss,
        confirmLabel = "保存",
        confirmEnabled = url.trim().let { it.isNotEmpty() && it != "https://" && it != "http://" },
        onConfirm = { onSave(title, url) },
    ) {
        SafariPromptField("タイトル", title, { title = it }, tag = "link_editor_title")
        SafariPromptField("URL", url, { url = it }, KeyboardType.Uri, "link_editor_url")
    }
}

@Composable
fun SitePermissionDialog(
    permission: PendingSitePermission,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val (origin, detail) = when (permission) {
        is PendingSitePermission.WebMedia -> {
            val labels = permission.resources.mapNotNull {
                when {
                    it.contains("VIDEO", true) -> "カメラ"
                    it.contains("AUDIO", true) -> "マイク"
                    else -> null
                }
            }.distinct().ifEmpty { listOf("メディアデバイス") }
            permission.origin to "「${labels.joinToString("・")}」へのアクセスを求めています。"
        }
        is PendingSitePermission.Geolocation -> permission.origin to "現在地情報へのアクセスを求めています。"
    }
    SafariPrompt(title = origin, message = detail, confirmLabel = "許可",
        cancelLabel = "許可しない", onConfirm = onAllow, onDismiss = onDeny)
}
'''
s=s.replace("import androidx.compose.material3.AlertDialog\n","")
save("ui/components/BrowserSheets.kt",s)

save("ui/components/SafariPrompt.kt",'''package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.motion.rememberSystemReducedMotion
import com.example.ui.theme.LocalSafariTokens

@Composable
fun SafariPrompt(
    title: String,
    message: String? = null,
    confirmLabel: String = "OK",
    cancelLabel: String? = "キャンセル",
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val tokens = LocalSafariTokens.current
    val reduced = rememberSystemReducedMotion()
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val motion by animateFloatAsState(
        if (appeared || reduced) 1f else 0f,
        spring(dampingRatio = 0.92f, stiffness = 550f),
        label = "safari_alert"
    )
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.padding(horizontal = 24.dp).widthIn(max = 330.dp).fillMaxWidth()
                .graphicsLayer {
                    val p = motion.coerceIn(0f, 1f)
                    alpha = p
                    scaleX = 0.94f + 0.06f * p
                    scaleY = scaleX
                    translationY = (1f - p) * 8.dp.toPx()
                }.clip(shape)
                .background(if (tokens.isDark) Color(0xFF262629) else Color(0xFFF6F6F8)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = tokens.inkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center)
                if (!message.isNullOrBlank()) Text(message, color = tokens.inkSecondary,
                    fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                content()
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(tokens.divider))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (cancelLabel != null) {
                    SafariPromptAction(cancelLabel, tokens.accent, Modifier.weight(1f), true, onDismiss)
                    Box(Modifier.width(0.5.dp).height(48.dp).background(tokens.divider))
                }
                SafariPromptAction(confirmLabel,
                    if (destructive) tokens.destructive else tokens.accent,
                    Modifier.weight(1f), confirmEnabled, onConfirm, strong = true)
            }
        }
    }
}

@Composable
private fun SafariPromptAction(label: String, color: Color, modifier: Modifier, enabled: Boolean,
    action: () -> Unit, strong: Boolean = false) {
    Box(modifier.heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button,
        onClick = action).padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = color.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = 17.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center)
    }
}

@Composable
fun SafariPromptField(label: String, value: String, onValueChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text, tag: String = "") {
    val tokens = LocalSafariTokens.current
    BasicTextField(value = value, onValueChange = onValueChange, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        textStyle = TextStyle(color = tokens.inkPrimary, fontSize = 16.sp),
        cursorBrush = SolidColor(tokens.accent),
        modifier = Modifier.fillMaxWidth().testTag(tag).clip(RoundedCornerShape(12.dp))
            .background(tokens.surfaceSecondary).heightIn(min = 44.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(label, color = tokens.inkSecondary, fontSize = 16.sp)
                inner()
            }
        })
}
''')

s=load("ui/SafariBrowserScreen.kt")
# A real, separately painted status safe zone. Never show extrapolated page pixels there.
s=rep(s,"            // Status bar tap zone",'''            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(statusBarTop).background(rootCanvas)
            )
            // Status bar tap zone''')
# Exclude overlays while capturing. Retain last successful sample.
s=rep(s,"                    topGuardPx = with(density) { (statusBarTop + if (barMode == BarLayoutMode.Top) 76.dp else 24.dp).roundToPx() },",
        "                    topGuardPx = with(density) { topContentClearance.roundToPx() },")
save("ui/SafariBrowserScreen.kt",s)

# Add native JS custom dialogs to the original Chromium edition, too.
# A custom platform Dialog owns focus; WebView JavaScript result always resolves on dismissal.
s=load("data/TabWebViewPool.kt")
# WebChromeClient's default dialogs are handled in the experimental WPE host below.
# Do not intercept unverified callbacks in the stable engine.
# Keep stable source and app ID separate from experimental WebKit.
if webkit:
    # The pinned artifact's actual API is WPEView (not the newer main-branch WebView).
    s=load("data/BrowserModels.kt")
    s=imp(s,"org.wpewebkit.wpeview.WPEView")
    s=rep(s,"    private var ref: WeakReference<WebView>? = null",'''    private var ref: WeakReference<WebView>? = null
    private var wpeRef: WeakReference<WPEView>? = null
    fun attachWpe(view: WPEView) { wpeRef = WeakReference(view) }
    fun detachWpe(view: WPEView) { if (wpeRef?.get() === view) wpeRef = null }
    fun getWpe(): WPEView? = wpeRef?.get()
''')
    s=rep(s,"        ref?.get()?.reload()","        getWpe()?.reload() ?: ref?.get()?.reload()")
    s=rep(s,"        ref?.get()?.stopLoading()","        getWpe()?.stopLoading() ?: ref?.get()?.stopLoading()")
    s=rep(s,"        ref?.get()?.scrollTo(0, 0)","        getWpe()?.evaluateJavascript(\"window.scrollTo({top:0,behavior:'smooth'})\", null) ?: ref?.get()?.scrollTo(0, 0)")
    s=rep(s,"    fun findAllAsync(query: String) {\n        val wv",'''    fun findAllAsync(query: String) {
        getWpe()?.let { view ->
            if (query.isNotBlank()) view.evaluateJavascript(
                "window.find(" + org.json.JSONObject.quote(query) + ",false,false,true)", null)
            return
        }
        val wv''')
    s=rep(s,"    fun clearMatches() {\n        ref?.get()?.clearMatches()","""    fun clearMatches() {
        getWpe()?.evaluateJavascript("window.getSelection()?.removeAllRanges()", null)
        ref?.get()?.clearMatches()""")
    save("data/BrowserModels.kt",s)

    s=load("ui/components/PageViewport.kt")
    # Only replace the live call, not the Chromium implementation. Same surrounding
    # start page, tab overview, browser chrome, bookmark and history stores.
    a=s.index("            LiveWebViewContent(")
    b=s.index("\n        }\n        else ->",a)
    s=s[:a]+'''            if (isPrivate) {
                Box(modifier.fillMaxSize().background(LocalSafariTokens.current.privateCanvas).padding(top = topPadding, bottom = bottomPadding),
                    contentAlignment = Alignment.Center) {
                    Text("WebKitプレビューではプライベートブラウズを使用できません。", color = Color.White,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                }
            } else {
                WpeLiveContent(
                    tabId = tabId, url = url, epoch = webViewEpoch, controller = webViewController,
                    onStarted = onWebPageStarted, onFinished = onWebPageFinished,
                    onProgress = onExternalProgress, onTitle = onWebTitleReceived,
                    onError = onWebError, onScroll = onWebScrollChanged,
                    modifier = modifier.padding(top = topPadding),
                )
            }'''+s[b:]
    save("ui/components/PageViewport.kt",s)

    # Use a direct SurfaceView copy, excluding all Compose and system chrome. Coordinates
    # are the real surface's window rectangle, with no mirroring or invented edge pixels.
    s=load("ui/SafariBrowserScreen.kt")
    s=rep(s,"val webView = viewModel.webViewController.get() ?: continue",
             "val webView = viewModel.webViewController.getWpe() ?: continue")
    s=rep(s,"val next = LiveBackdropSampler.capture(webView, topGuardPx, bottomGuardPx)",
             "val next = WpeSurfaceSampler.capture(webView, themeTint.toArgb())")
    s=rep(s,"viewModel.webViewController.get() === webView",
             "viewModel.webViewController.getWpe() === webView")
    s=imp(s,"com.example.data.WpeSurfaceSampler")
    # Don't display a Chromium screenshot in the WPE backdrop.
    s=rep(s,"val sample = currentSample ?: initialSnapshot?.bitmap?.takeUnless { it.isRecycled }","val sample = currentSample")
    save("ui/SafariBrowserScreen.kt",s)

    save("data/WpeSurfaceSampler.kt",'''package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

object WpeSurfaceSampler {
    private fun findSurface(view: View): SurfaceView? {
        if (view is SurfaceView && view.holder.surface.isValid) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            findSurface(view.getChildAt(i))?.let { return it }
        return null
    }
    private fun activity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) return null
            current = next
        }
        return current as? Activity
    }
    suspend fun capture(view: View, canvasColor: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 26 || !view.isAttachedToWindow) return null
        val surface = findSurface(view) ?: return null
        val decor = activity(view.context)?.window?.decorView ?: return null
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0 || surface.width <= 0 || surface.height <= 0) return null
        val scale = minOf(1f, 450f / w, 960f / h)
        val sw = (surface.width * scale).roundToInt().coerceAtLeast(1)
        val sh = (surface.height * scale).roundToInt().coerceAtLeast(1)
        val location = IntArray(2)
        surface.getLocationInWindow(location)
        val captured = suspendCancellableCoroutine<Bitmap?> { cont ->
            val bitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(surface, bitmap, { status ->
                    if (status == PixelCopy.SUCCESS && cont.isActive) cont.resume(bitmap)
                    else {
                        bitmap.recycle()
                        if (cont.isActive) cont.resume(null)
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (_: RuntimeException) {
                bitmap.recycle()
                if (cont.isActive) cont.resume(null)
            }
        } ?: return null
        return try {
            val out = Bitmap.createBitmap((w*scale).roundToInt().coerceAtLeast(1),
                (h*scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(canvasColor)
            val left = (location[0]*scale).roundToInt()
            val top = (location[1]*scale).roundToInt()
            canvas.drawBitmap(captured, null, Rect(left, top, left+sw, top+sh),
                Paint(Paint.FILTER_BITMAP_FLAG))
            out
        } finally { captured.recycle() }
    }
}
''')

    save("ui/components/WpeLiveContent.kt",'''package com.example.ui.components

import android.net.http.SslError
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.WebViewController
import kotlinx.coroutines.delay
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
    tabId: String, url: String, epoch: Int, controller: WebViewController,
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
    fun active(view: WPEView): Boolean = controller.getWpe() === view
    Box(modifier.fillMaxSize()) {
        key(tabId, epoch) {
            AndroidView(
                factory = { context ->
                    WPEView(context).apply {
                        controller.attachWpe(this)
                        engine = this
                        settings.setAllowFileAccessFromFileURLs(false)
                        settings.setAllowUniversalAccessFromFileURLs(false)
                        settings.setDisableWebSecurity(false)
                        settings.setMediaPlaybackRequiresUserGesture(true)
                        setWPEViewClient(object : WPEViewClient() {
                            override fun onPageStarted(view: WPEView, pageUrl: String) {
                                if (!active(view)) return
                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) currentStarted(pageUrl)
                            }
                            override fun onPageFinished(view: WPEView, pageUrl: String) {
                                if (!active(view)) return
                                pending = pageUrl
                                if (pageUrl.startsWith("https://")) {
                                    // App-level history controls navigation until native history
                                    // can be reconciled without duplicating entries.
                                    currentStarted(pageUrl)
                                    currentFinished(pageUrl, false, false)
                                }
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
                        if (url.startsWith("https://")) { pending = url; loadUrl(url) }
                    }
                },
                update = { view ->
                    if (url.startsWith("https://") && view.url != url && pending != url) {
                        pending = url
                        view.loadUrl(url)
                    }
                },
                onRelease = { view ->
                    prompt?.cancel?.invoke()
                    prompt = null
                    controller.detachWpe(view)
                    engine = null
                    view.stopLoading()
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        LaunchedEffect(engine, tabId, epoch) {
            val view = engine ?: return@LaunchedEffect
            var last: Int? = null
            while (true) {
                if (active(view) && view.isAttachedToWindow && view.isShown) {
                    view.evaluateJavascript("Math.round(window.scrollY)", { value ->
                        if (active(view)) {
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
''')

    # Explicitly distinguish the engine in the experimental APK and keep app data separate.
    g=root/"app/build.gradle.kts"
    s=g.read_text(encoding="utf-8")
    s=rep(s,'applicationId = "com.aistudio.glassbrowser.kxmpzq"','applicationId = "com.aistudio.glassbrowser.kxmpzq.webkit"')
    s=rep(s,"minSdk = 24","minSdk = 31")
    s=rep(s,"  compileOptions {","  packaging {\n    jniLibs { useLegacyPackaging = true }\n  }\n  compileOptions {")
    s=rep(s,"dependencies {\n", 'dependencies {\n  implementation("org.wpewebkit.wpeview:wpeview:0.3.3")\n')
    g.write_text(s,encoding="utf-8")
    manifest=root/"app/src/main/AndroidManifest.xml"
    s=manifest.read_text(encoding="utf-8")
    s=rep(s,"    <application\n","    <application\n        android:name=\"org.wpewebkit.WPEApplication\"\n")
    manifest.write_text(s,encoding="utf-8")
    # Robolectric host tests exercise resources and the legacy WebView pool, not
    # WPE native runtime. The production manifest still initializes WPEApplication.
    # Preserve every existing test and assertion.
    for test_name in ("ExampleRobolectricTest.kt", "TabWebViewPoolTest.kt"):
        test=root/"app/src/test/java/com/example"/test_name
        code=test.read_text(encoding="utf-8")
        code=rep(code,"@Config(sdk = [36])","@Config(sdk = [36], application = android.app.Application::class)")
        test.write_text(code,encoding="utf-8")
    strings=root/"app/src/main/res/values/strings.xml"
    s=strings.read_text(encoding="utf-8")
    import re
    s=re.sub(r'(<string name="app_name">).*?(</string>)',r'\g<1>GlassBrowser WebKit Preview\g<2>',s,count=1)
    strings.write_text(s,encoding="utf-8")
    # Keep private browsing unavailable rather than misrepresent persistent storage.
    s=load("ui/BrowserViewModel.kt")
    s=rep(s,"    fun navigateTo(rawInput: String) {","""    fun navigateTo(rawInput: String) {
        if (_uiState.value.activeTab.group.isPrivate && rawInput != START_PAGE_URL) {
            showToast("WebKitプレビューではプライベートブラウズは未対応です")
            return
        }""")
    save("ui/BrowserViewModel.kt",s)

g=root/"app/build.gradle.kts"
s=g.read_text(encoding="utf-8")
s=rep(s,"versionCode = 8","versionCode = 9")
s=rep(s,'versionName = "3.5-safari"', 'versionName = "3.6-webkit-preview"' if webkit else 'versionName = "3.6-safari"')
g.write_text(s,encoding="utf-8")
print("3.6 migration complete; webkit =",webkit)
