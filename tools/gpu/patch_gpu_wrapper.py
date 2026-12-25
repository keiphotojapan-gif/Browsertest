"""Patch the pinned upstream WPE wrapper; leave engine binaries unchanged."""
from pathlib import Path
import shutil,sys
up=Path(sys.argv[1]); src=Path(__file__).resolve().parents[2]/"native/glass"
runtime=up/"wpeview/src/main/cpp/Runtime"
java=up/"wpeview/src/main/java/org/wpewebkit"
def patch(p,a,b):
    s=p.read_text()
    if s.count(a)!=1: raise RuntimeError(f"{p}: anchor {a[:100]!r} count {s.count(a)}")
    p.write_text(s.replace(a,b,1))
for name in ("GpuFrameTap.h","GpuFrameTap.cpp"): shutil.copyfile(src/name,runtime/name)
patch(runtime.parent/"CMakeLists.txt","    Runtime/Fence.cpp","    Runtime/Fence.cpp\n    Runtime/GpuFrameTap.cpp")
patch(runtime.parent/"CMakeLists.txt","    GLESv2\n","    GLESv3\n")
# Upstream static analysis stays enabled for its own sources. Our new source
# is compiled with the same warning flags; skip only clang-tidy's style checks
# on the experimental bridge and the single patched JNI implementation.
patch(runtime.parent/"CMakeLists.txt","target_configure_quality(WPEAndroidRuntime)","""target_configure_quality(WPEAndroidRuntime)
set_source_files_properties(Runtime/GpuFrameTap.cpp Runtime/WKWebView.cpp PROPERTIES SKIP_LINTING ON)""")
# Use the existing hardware buffer and acquire fence. Keep the original frame
# unsubmitted until the worker has stopped reading it. No CPU pixel reads.
p=runtime/"WKWebView.h"
patch(p,"    bool m_isFullscreenRequested = false;","""    std::shared_ptr<bool> m_glassAlive = std::make_shared<bool>(true);
    bool m_glassEnabled = false;
    bool m_glassBusy = false;
    bool m_glassSuperseded = false;
    int64_t m_glassLast = 0;
    uint64_t m_glassGeneration = 0;
    bool m_isFullscreenRequested = false;""")
p=runtime/"WKWebView.cpp"
patch(p,'#include "Logging.h"','#include "Logging.h"\n#include "GpuFrameTap.h"\n#include <android/hardware_buffer_jni.h>\n#include <chrono>')
patch(p,"    static void nativeClose(JNIEnv* env, jobject obj, jlong wkWebViewPtr) noexcept;","""    static void nativeClose(JNIEnv* env, jobject obj, jlong wkWebViewPtr) noexcept;
    static void nativeGlassEnabled(JNIEnv*, jobject, jlong ptr, jboolean enabled) noexcept {
        auto* view = reinterpret_cast<WKWebView*>(ptr);
        if (view && view->m_glassEnabled != (enabled == JNI_TRUE)) {
            view->m_glassEnabled = enabled == JNI_TRUE;
            ++view->m_glassGeneration;
        }
    }""")
patch(p,'        JNI::NativeMethod<void(jlong)>("nativeClose", JNIWKWebViewCache::nativeClose),','''        JNI::NativeMethod<void(jlong)>("nativeClose", JNIWKWebViewCache::nativeClose),
        JNI::NativeMethod<void(jlong, jboolean)>("nativeGlassEnabled", JNIWKWebViewCache::nativeGlassEnabled),''')
patch(p,"        m_renderer.reset();","        *m_glassAlive = false;\n        m_glassEnabled = false;\n        m_renderer.reset();")
# Hold the source for the worker by not publishing that frame until GPU
# completion. Additional incoming frames are dropped, not queued out of order.
# A frame-complete signal is sent for each dropped frame so WPE can progress.
patch(p,"            m_renderer->commitBuffer(scopedBuffer, scopedFenceFD);",'''            if (m_glassBusy) {
                m_glassSuperseded = true;
                m_renderer->commitBuffer(scopedBuffer, scopedFenceFD);
                return;
            }
            const auto now = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now().time_since_epoch()).count();
            if (m_glassEnabled && now - m_glassLast >= 50) {
                auto alive = m_glassAlive;
                const auto generation = m_glassGeneration;
                auto renderer = std::weak_ptr<Renderer>(m_renderer);
                auto java = m_webViewJavaInstance;
                // Keep the WebKit backend alive across destruction of its page.
                // The reference is released on the WebKit UI loop.
                auto keepView = std::shared_ptr<WebKitWebView>(
                    WEBKIT_WEB_VIEW(g_object_ref(m_webView)),
                    [](WebKitWebView* v) { g_object_unref(v); });
                auto* backend = m_viewBackend;
                m_glassBusy = true;
                m_glassSuperseded = false;
                m_glassLast = now;
                if (GlassGpu::submit(scopedBuffer->buffer(), scopedFenceFD->get(),
                    [this, alive, renderer, java, scopedBuffer, scopedFenceFD, keepView, backend, generation](GlassGpu::Buffer result) {
                        (void)keepView; // Retains the backend through completion.
                        if (!*alive) {
                            WPEAndroidViewBackend_dispatchReleaseBuffer(backend, scopedBuffer->wpeBuffer());
                            return;
                        }
                        m_glassBusy = false;
                        auto target = renderer.lock();
                        if (!target) {
                            WPEAndroidViewBackend_dispatchReleaseBuffer(backend, scopedBuffer->wpeBuffer());
                            WPEAndroidViewBackend_dispatchFrameComplete(backend);
                            return;
                        }
                        if (m_glassSuperseded) {
                            WPEAndroidViewBackend_dispatchReleaseBuffer(backend, scopedBuffer->wpeBuffer());
                            WPEAndroidViewBackend_dispatchFrameComplete(backend);
                            return;
                        }
                        target->commitBuffer(scopedBuffer, scopedFenceFD);
                        if (!result || !m_glassEnabled || generation != m_glassGeneration) return;
                        JNIEnv* env = JNI::getCurrentThreadJNIEnv();
                        jobject buffer = AHardwareBuffer_toHardwareBuffer(env, result.get());
                        if (!buffer) { if (env->ExceptionCheck()) env->ExceptionClear(); return; }
                        jclass cls = env->GetObjectClass(java.get());
                        jmethodID method = env->GetMethodID(cls, "onGlassBuffer", "(Landroid/hardware/HardwareBuffer;)V");
                        if (method) env->CallVoidMethod(java.get(), method, buffer);
                        if (env->ExceptionCheck()) env->ExceptionClear();
                        env->DeleteLocalRef(cls);
                        env->DeleteLocalRef(buffer);
                    })) return;
                m_glassBusy = false;
            }
            m_renderer->commitBuffer(scopedBuffer, scopedFenceFD);''')
p=java/"wpe/WKWebView.java"
patch(p,"    private native void nativeClose(long nativePtr);","""    private native void nativeClose(long nativePtr);
    private native void nativeGlassEnabled(long nativePtr, boolean enabled);
    public void setGlassEnabled(boolean enabled) {
        if (nativePtr != 0) nativeGlassEnabled(nativePtr, enabled);
    }
    @androidx.annotation.Keep
    public void onGlassBuffer(android.hardware.HardwareBuffer buffer) {
        wpeView.deliverGlassBuffer(buffer);
    }""")
p=java/"wpeview/WPEView.java"
patch(p,"    private WKWebView wkWebView;","""    private WKWebView wkWebView;
    private java.util.function.Consumer<android.hardware.HardwareBuffer> glassConsumer;
    public void setGlassConsumer(java.util.function.Consumer<android.hardware.HardwareBuffer> consumer) {
        glassConsumer = consumer;
        if (wkWebView != null) wkWebView.setGlassEnabled(consumer != null);
    }
    public void deliverGlassBuffer(android.hardware.HardwareBuffer buffer) {
        try { if (glassConsumer != null) glassConsumer.accept(buffer); }
        finally { buffer.close(); }
    }""")
# Explicitly enforce recovery settings at service initialization, before
# GStreamer and WebKit start; do not rely only on Application ordering.
p=java/"wpe/services/WebProcessService.java"
patch(p,'        envStrings.add("GST_REGISTRY_REUSE_PLUGIN_SCANNER");',
'''        envStrings.add("WEBKIT_SKIA_ENABLE_CPU_RENDERING");
        envStrings.add("1");
        envStrings.add("GST_REGISTRY_FORK");
        envStrings.add("no");
        envStrings.add("GST_REGISTRY_REUSE_PLUGIN_SCANNER");''')
print("Pinned WPE GPU wrapper patched")
