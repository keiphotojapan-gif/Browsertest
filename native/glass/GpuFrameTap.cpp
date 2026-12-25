// GlassBrowser GPU-only backdrop transfer, WPE Android 0.3.3.
// SPDX-License-Identifier: LGPL-2.1-or-later
#include "GpuFrameTap.h"
#include "WKRuntime.h"
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cerrno>
#include <mutex>
#include <poll.h>
#include <thread>
#include <unistd.h>
#include <utility>

namespace GlassGpu {
namespace {
using Clock = std::chrono::steady_clock;
struct Job {
    Buffer input;
    int fence = -1;
    Done done;
    ~Job() { if (fence >= 0) ::close(fence); }
};

class Worker {
public:
    Worker() { std::thread([this] { run(); }).detach(); }
    bool enqueue(std::unique_ptr<Job> job) {
        std::lock_guard<std::mutex> lock(mutex);
        if (busy) return false;
        busy = true;
        pending = std::move(job);
        cv.notify_one();
        return true;
    }
private:
    std::mutex mutex;
    std::condition_variable cv;
    bool busy = false;
    std::unique_ptr<Job> pending;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface pbuffer = EGL_NO_SURFACE;
    PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC nativeClient = nullptr;
    PFNEGLCREATEIMAGEKHRPROC createImage = nullptr;
    PFNEGLDESTROYIMAGEKHRPROC destroyImage = nullptr;
    PFNGLEGLIMAGETARGETTEXTURE2DOESPROC bindImage = nullptr;
    bool attempted = false;
    bool ready = false;
    bool initialize() {
        if (attempted) return ready;
        attempted = true;
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (display == EGL_NO_DISPLAY || !eglInitialize(display, nullptr, nullptr) ||
            !eglBindAPI(EGL_OPENGL_ES_API)) return false;
        const EGLint cfg[] = {EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,
            EGL_OPENGL_ES3_BIT_KHR,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,
            EGL_ALPHA_SIZE,8,EGL_NONE};
        EGLConfig config = nullptr;
        EGLint n = 0;
        if (!eglChooseConfig(display,cfg,&config,1,&n) || n < 1) return false;
        const EGLint ctx[] = {EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        const EGLint surface[] = {EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE};
        context = eglCreateContext(display,config,EGL_NO_CONTEXT,ctx);
        pbuffer = eglCreatePbufferSurface(display,config,surface);
        if (context == EGL_NO_CONTEXT || pbuffer == EGL_NO_SURFACE ||
            !eglMakeCurrent(display,pbuffer,pbuffer,context)) return false;
        nativeClient = reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(
            eglGetProcAddress("eglGetNativeClientBufferANDROID"));
        createImage = reinterpret_cast<PFNEGLCREATEIMAGEKHRPROC>(
            eglGetProcAddress("eglCreateImageKHR"));
        destroyImage = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(
            eglGetProcAddress("eglDestroyImageKHR"));
        bindImage = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(
            eglGetProcAddress("glEGLImageTargetTexture2DOES"));
        ready = nativeClient && createImage && destroyImage && bindImage;
        return ready;
    }
    EGLImageKHR image(AHardwareBuffer* buffer) {
        const EGLint attrs[] = {EGL_IMAGE_PRESERVED_KHR,EGL_TRUE,EGL_NONE};
        auto client = nativeClient(buffer);
        return client ? createImage(display,EGL_NO_CONTEXT,EGL_NATIVE_BUFFER_ANDROID,
            client,attrs) : EGL_NO_IMAGE_KHR;
    }
    Buffer copy(Job& job) {
        // The producer fence is duplicated by submit. Never touch unready pixels.
        if (job.fence >= 0) {
            pollfd p{job.fence,POLLIN,0};
            int rc;
            do { rc = ::poll(&p,1,80); } while (rc < 0 && errno == EINTR);
            if (rc <= 0 || !(p.revents & POLLIN)) return {};
        }
        if (!initialize()) return {};
        AHardwareBuffer_Desc src{};
        AHardwareBuffer_describe(job.input.get(),&src);
        if (!src.width || !src.height || src.layers != 1 ||
            (src.usage & AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT)) return {};
        double scale = std::min({1.0,360.0/src.width,800.0/src.height});
        AHardwareBuffer_Desc desc{};
        desc.width = std::max(1u,static_cast<unsigned>(std::lround(src.width*scale)));
        desc.height = std::max(1u,static_cast<unsigned>(std::lround(src.height*scale)));
        desc.layers = 1;
        desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
            AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
        AHardwareBuffer* raw = nullptr;
        if (AHardwareBuffer_allocate(&desc,&raw) != 0 || !raw) return {};
        Buffer output(raw,AHardwareBuffer_release);
        EGLImageKHR images[] = {image(job.input.get()),image(output.get())};
        GLuint textures[2]{}, fb[2]{};
        bool valid = images[0] != EGL_NO_IMAGE_KHR && images[1] != EGL_NO_IMAGE_KHR;
        if (valid) {
            for (int i=0; i<8 && glGetError()!=GL_NO_ERROR; ++i) {}
            glGenTextures(2,textures);
            glGenFramebuffers(2,fb);
            for (int i=0;i<2;++i) {
                glBindTexture(GL_TEXTURE_2D,textures[i]);
                bindImage(GL_TEXTURE_2D,images[i]);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
                glBindFramebuffer(GL_FRAMEBUFFER,fb[i]);
                glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,
                    GL_TEXTURE_2D,textures[i],0);
                valid = valid && glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
            }
            if (glGetError()!=GL_NO_ERROR) valid=false;
            if (valid) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER,fb[0]);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fb[1]);
                glBlitFramebuffer(0,0,static_cast<GLint>(src.width),static_cast<GLint>(src.height),
                    0,0,static_cast<GLint>(desc.width),static_cast<GLint>(desc.height),
                    GL_COLOR_BUFFER_BIT,GL_LINEAR);
                // This is a GPU blit, not CPU readback or absolute zero-copy.
                // Wait on the worker, never on Android's UI thread. The caller
                // must retain the upstream frame until this completion.
                glFinish();
                valid = glGetError()==GL_NO_ERROR;
            }
        }
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glBindTexture(GL_TEXTURE_2D,0);
        glDeleteFramebuffers(2,fb);
        glDeleteTextures(2,textures);
        for (auto i:images) if (i!=EGL_NO_IMAGE_KHR) destroyImage(display,i);
        return valid ? output : Buffer{};
    }
    void run() {
        for (;;) {
            std::unique_ptr<Job> job;
            {
                std::unique_lock<std::mutex> lock(mutex);
                cv.wait(lock,[this]{return pending!=nullptr;});
                job=std::move(pending);
            }
            const auto start=Clock::now();
            Buffer result=copy(*job);
            const auto ms=std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-start).count();
            if (!result) __android_log_print(ANDROID_LOG_WARN,"GlassGpu","GPU import/blit unsupported or failed");
            else if (ms>25) __android_log_print(ANDROID_LOG_WARN,"GlassGpu","GPU transfer %lld ms",static_cast<long long>(ms));
            struct Completion { Done done; Buffer result; };
            auto* completion=new Completion{std::move(job->done),std::move(result)};
            {
                std::lock_guard<std::mutex> lock(mutex);
                busy=false;
            }
            WKRuntime::instance().invokeOnUiThread(
                +[](void* p){auto* c=static_cast<Completion*>(p);c->done(std::move(c->result));},
                +[](void* p){delete static_cast<Completion*>(p);},completion);
        }
    }
};
}
bool submit(AHardwareBuffer* source,int acquireFence,Done done) {
    if (!source || !done) return false;
    AHardwareBuffer_Desc desc{};
    AHardwareBuffer_describe(source,&desc);
    if (!desc.width || !desc.height || (desc.usage & AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT)) return false;
    auto job=std::make_unique<Job>();
    if (acquireFence>=0) {
        job->fence=::dup(acquireFence);
        if (job->fence<0) return false;
    }
    AHardwareBuffer_acquire(source);
    job->input=Buffer(source,AHardwareBuffer_release);
    job->done=std::move(done);
    // Process-lifetime worker; avoid tearing down a shared EGL display.
    static auto* worker=new Worker();
    return worker->enqueue(std::move(job));
}
}
