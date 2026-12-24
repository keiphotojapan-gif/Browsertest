package com.example.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import android.view.View
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

@Immutable
data class TabSnapshot(
    val url: String,
    val capturedAtMs: Long,
    val bitmap: Bitmap,
)

/**
 * Memory-bounded LRU cache holding authentic per-tab WebView drawing snapshots.
 * Uses RGB_565 downscaled bitmaps so thumbnails stay sharp while keeping GPU/heap low.
 * Strictly binds every snapshot to (tabId, url) and invalidates on URL change or tab close.
 */
class TabSnapshotCache(
    maxBytes: Int = 12 * 1024 * 1024,
    private val maxWidthPx: Int = 520,
    private val maxHeightPx: Int = 900,
) {
    private val cache = object : LruCache<String, TabSnapshot>(maxBytes) {
        override fun sizeOf(key: String, value: TabSnapshot): Int = value.bitmap.byteCount
    }

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    @Synchronized
    fun getFor(tabId: String, currentUrl: String): TabSnapshot? {
        val entry = cache.get(tabId) ?: return null
        return if (entry.url == currentUrl && !entry.bitmap.isRecycled) entry else null
    }

    @Synchronized
    fun captureFromView(tabId: String, url: String, view: View): TabSnapshot? {
        if (url == START_PAGE_URL) return null
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null

        val scale = minOf(1f, maxWidthPx.toFloat() / w.toFloat(), maxHeightPx.toFloat() / h.toFloat())
        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)

        return runCatching {
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            view.draw(canvas)
            val snapshot = TabSnapshot(
                url = url,
                capturedAtMs = System.currentTimeMillis(),
                bitmap = bitmap,
            )
            cache.put(tabId, snapshot)
            _revision.value = _revision.value + 1L
            snapshot
        }.getOrNull()
    }

    @Synchronized
    fun invalidateIfUrlChanged(tabId: String, newUrl: String) {
        val existing = cache.get(tabId) ?: return
        if (existing.url != newUrl) {
            cache.remove(tabId)
            _revision.value = _revision.value + 1L
        }
    }

    @Synchronized
    fun evict(tabId: String) {
        if (cache.remove(tabId) != null) {
            _revision.value = _revision.value + 1L
        }
    }

    @Synchronized
    fun clear() {
        cache.evictAll()
        _revision.value = _revision.value + 1L
    }
}
