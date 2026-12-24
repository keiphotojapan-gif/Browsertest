package com.example.engine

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
        val scale = minOf(1f, 320f / w, 720f / h)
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
            withContext(Dispatchers.Default) {
            val out = Bitmap.createBitmap((w*scale).roundToInt().coerceAtLeast(1),
                (h*scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(canvasColor)
            val left = (location[0]*scale).roundToInt()
            val top = (location[1]*scale).roundToInt()
            canvas.drawBitmap(captured, null, Rect(left, top, left+sw, top+sh),
                Paint(Paint.FILTER_BITMAP_FLAG))
            out
            }
        } finally { captured.recycle() }
    }
}
