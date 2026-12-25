package com.example.engine

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.wpewebkit.wpe.WKActivityObserver
import org.wpewebkit.wpe.WKVersions

/**
 * Application-facing runtime boundary for WPE Android 0.3.3.
 * Loading the JNI libraries is distinct from constructing the UI-bound WebKit
 * context. Upstream JNI_OnLoad registers mappings and versions; its native
 * GLib message pump is created later by WKRuntime.initialize().
 *
 * Do not use this pinned adapter with another WPE ABI without revalidation.
 */
object EngineRuntime {
    private val mutex = Mutex()
    @Volatile var nativeReady: Boolean = false
        private set
    private var activityObserver: WKActivityObserver? = null

    private fun loadUpstreamLibraries(context: Context) {
        Class.forName("org.wpewebkit.WPEApplication", true, context.classLoader)
    }

    fun initializeAuxiliaryProcess(context: Context) {
        val name = Application.getProcessName().substringAfter(':', "")
        if (name.matches(Regex("WPE(Web|Network|WebDriver)Process[0-9]*"))) {
            if (name.startsWith("WPEWebProcess")) {
                runCatching {
                    android.system.Os.setenv("GST_REGISTRY_FORK", "no", true)
                    // WebKit's own SkiaGPUWorker crashed even with the glass tap off.
                    // Use CPU tile rasterization; Android composition remains hardware accelerated.
                    android.system.Os.setenv("WEBKIT_SKIA_ENABLE_CPU_RENDERING", "1", true)
                    Log.i("GlassStartup", "Web process: Skia CPU rasterization enabled")
                }.onFailure { Log.w("GlassStartup", "Cannot configure GStreamer registry scanning", it) }
            }
            loadUpstreamLibraries(context)
        }
    }

    suspend fun prepare(context: Context) {
        val app = context.applicationContext as Application
        check(Application.getProcessName() == app.packageName)
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!nativeReady) {
                    StartupDiagnostics.mark(app, "WebKit JNIロード")
                    val started = SystemClock.elapsedRealtime()
                    loadUpstreamLibraries(app)
                    check(WKVersions.WEBKIT.isNotBlank()) { "WPE JNI versions were not initialized" }
                    nativeReady = true
                    Log.i("GlassStartup", "Native library load ms=" + (SystemClock.elapsedRealtime() - started))
                }
                StartupDiagnostics.mark(app, "WebKit素材準備")
                WpeStartupAssets.prepare(app)
            }
        }
        withContext(Dispatchers.Main.immediate) {
            // The upstream Application constructor normally registers this
            // observer. Our lazy application adapter must do that explicitly.
            if (activityObserver == null) {
                val observer = WKActivityObserver()
                app.registerActivityLifecycleCallbacks(observer)
                activityObserver = observer
                val activity = findActivity(context)
                if (activity is LifecycleOwner &&
                    activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    observer.onActivityStarted(activity)
                }
            }
        }
    }

    private fun findActivity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        return current as? Activity
    }

    fun requireUiThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "WebKit UI objects require the main looper" }
    }
}
