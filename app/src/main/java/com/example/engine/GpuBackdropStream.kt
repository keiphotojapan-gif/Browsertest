package com.example.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.wpewebkit.wpeview.WPEView
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong

data class GpuBackdropFrame(
    val image: ImageBitmap,
    val url: String,
    val bounds: Rect,
    val sequence: Long,
)

object GpuBackdropMetrics {
    val frames = AtomicLong()
    val drawnSequence = AtomicLong()
}

/** Main-thread-owned callback and immutable frame publication. No CPU readback. */
internal class GpuBackdropStream {
    private val latest = MutableStateFlow<GpuBackdropFrame?>(null)
    val frame = latest.asStateFlow()
    private var active: WeakReference<WPEView>? = null
    private var enabled = false
    private var powerSave = false
    private var lastAccepted = 0L
    private var subscription = 0L

    fun attach(view: WPEView) {
        if (active?.get() === view) return
        active?.get()?.setGlassConsumer(null)
        active = WeakReference(view)
        latest.value = null
        install()
    }

    fun detach(view: WPEView) {
        if (active?.get() !== view) return
        ++subscription
        view.setGlassConsumer(null)
        active = null
        latest.value = null
    }

    fun configure(capture: Boolean, save: Boolean) {
        val allowed = capture && com.example.BuildConfig.GLASS_GPU_EXPERIMENTAL
        if (allowed == enabled && save == powerSave) return
        enabled = allowed
        powerSave = save
        install()
    }

    private fun install() {
        val ticket = ++subscription
        lastAccepted = 0L
        val view = active?.get() ?: return
        if (!enabled) {
            view.setGlassConsumer(null)
            return
        }
        view.setGlassConsumer { buffer ->
            if (ticket != subscription || !enabled || active?.get() !== view ||
                !view.isAttachedToWindow || !view.isShown ||
                view.windowVisibility != View.VISIBLE) return@setGlassConsumer
            val now = SystemClock.elapsedRealtime()
            if (powerSave && now - lastAccepted < 125L) return@setGlassConsumer
            val url = view.url ?: return@setGlassConsumer
            val surface = findSurface(view) ?: return@setGlassConsumer
            if (surface.width <= 0 || surface.height <= 0) return@setGlassConsumer
            val bitmap = try {
                Bitmap.wrapHardwareBuffer(buffer, null)
            } catch (_: RuntimeException) { null } ?: return@setGlassConsumer
            if (bitmap.config != Bitmap.Config.HARDWARE) return@setGlassConsumer
            val location = IntArray(2)
            surface.getLocationInWindow(location)
            lastAccepted = now
            val sequence = GpuBackdropMetrics.frames.incrementAndGet()
            // wrapHardwareBuffer retains its own reference. The WPE wrapper
            // closes the Java handle after this callback. Let HWUI/GC manage
            // the bitmap; recycling it here can invalidate a recorded layer.
            latest.value = GpuBackdropFrame(
                bitmap.asImageBitmap(), url,
                Rect(location[0], location[1], location[0] + surface.width,
                    location[1] + surface.height), sequence,
            )
        }
    }

    private fun findSurface(view: View): SurfaceView? {
        if (view is SurfaceView && view.holder.surface.isValid) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            findSurface(view.getChildAt(i))?.let { return it }
        return null
    }
}
