package com.example.engine

import java.lang.ref.WeakReference
import org.wpewebkit.wpeview.WPEView
import org.json.JSONObject

/** The active WPE view is owned by AndroidView, never by a ViewModel. */
class WebKitPageController {
    private var ref: WeakReference<WPEView>? = null
    private var findQuery = ""
    private val session = WebKitSession()
    private val gpuBackdrop = GpuBackdropStream()
    val glassFrame = gpuBackdrop.frame
    fun setGlassCaptureEnabled(enabled: Boolean, powerSave: Boolean = false) =
        gpuBackdrop.configure(enabled, powerSave)

    fun createPage(context: android.content.Context): WPEView = session.createPage(context)
    fun releasePage(view: WPEView) {
        detachWpe(view)
        session.releasePage(view)
    }
    fun releaseIdleSession() = session.releaseIdle()
    fun close() = session.close()

    fun attachWpe(view: WPEView) {
        ref = WeakReference(view)
        gpuBackdrop.attach(view)
    }
    fun detachWpe(view: WPEView) {
        gpuBackdrop.detach(view)
        if (ref?.get() === view) ref = null
    }
    fun getWpe(): WPEView? = ref?.get()
    fun reload() { getWpe()?.reload() }
    fun stopLoading() { getWpe()?.stopLoading() }
    fun scrollToTop() { getWpe()?.evaluateJavascript("window.scrollTo({top:0,behavior:'smooth'})", null) }
    fun findAllAsync(query: String) {
        findQuery = query
        if (query.isNotBlank()) {
            getWpe()?.evaluateJavascript("window.find(" + JSONObject.quote(query) + ",false,false,true)", null)
        } else clearMatches()
    }
    fun findNext(forward: Boolean) {
        if (findQuery.isNotBlank()) {
            getWpe()?.evaluateJavascript("window.find(" + JSONObject.quote(findQuery) + ",false," + (!forward) + ",true)", null)
        }
    }
    fun clearMatches() {
        findQuery = ""
        getWpe()?.evaluateJavascript("window.getSelection()?.removeAllRanges()", null)
    }
    fun moveFormFocus(delta: Int) {
        val dir = if (delta >= 0) 1 else -1
        getWpe()?.evaluateJavascript("window.__gbMoveFocus && window.__gbMoveFocus($dir);", null)
    }
    fun blurActiveFormField() {
        getWpe()?.evaluateJavascript("document.activeElement?.blur()", null)
    }
    fun insertTextIntoActiveField(text: String) {
        getWpe()?.evaluateJavascript("window.__gbInsertText && window.__gbInsertText(" + JSONObject.quote(text) + ");", null)
    }
    fun applyDateTimePickerValue(value: String) {
        getWpe()?.evaluateJavascript("window.__gbApplyPickerValue && window.__gbApplyPickerValue(" + JSONObject.quote(value) + ");", null)
    }
}
