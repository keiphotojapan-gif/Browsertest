package com.example.engine

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import java.util.Collections
import java.util.IdentityHashMap
import org.wpewebkit.wpeview.WPEView
import org.wpewebkit.wpeview.WPEViewClient

internal class WebKitSession {
    private val pages = Collections.newSetFromMap(IdentityHashMap<WPEView, Boolean>())
    private var closing = false

    fun createPage(uiContext: Context): WPEView {
        EngineRuntime.requireUiThread()
        check(EngineRuntime.nativeReady)
        check(!closing)
        StartupDiagnostics.mark(uiContext, "WebKitページ生成")
        val started = SystemClock.elapsedRealtime()
        return WPEView(uiContext).also {
            pages.add(it)
            Log.i("GlassStartup", "WebKit page ms=" + (SystemClock.elapsedRealtime() - started))
        }
    }

    fun releasePage(view: WPEView) {
        EngineRuntime.requireUiThread()
        if (!pages.remove(view)) return
        // Never deliver stale callbacks to another selected tab.
        try {
            view.setGlassConsumer(null)
            view.setWPEChromeClient(null)
            view.setWPEViewClient(WPEViewClient())
            view.stopLoading()
            (view.parent as? ViewGroup)?.removeView(view)
        } finally {
            try { view.destroy() } finally {
                if (closing) releaseIdle()
            }
        }
    }

    fun releaseIdle() {
        EngineRuntime.requireUiThread()
        if (pages.isNotEmpty()) return
        // Each current page owns its WPEContext; there is no idle native context.
    }

    fun close() {
        EngineRuntime.requireUiThread()
        closing = true
        releaseIdle()
    }
}
