package com.example.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class UiResponsivenessMonitor(private val context: android.content.Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val postedAt = AtomicLong(0L)
    private var executor: ScheduledExecutorService? = null
    private val ack = Runnable { postedAt.set(0L) }

    fun start() {
        if (executor != null) return
        val worker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "GlassUiMonitor").apply { isDaemon = true }
        }
        executor = worker
        var reported = false
        worker.scheduleAtFixedRate({
            val now = SystemClock.elapsedRealtime()
            val sent = postedAt.get()
            if (sent == 0L) {
                reported = false
                if (postedAt.compareAndSet(0L, now)) handler.post(ack)
            } else if (!reported && now - sent > 2500L) {
                reported = true
                val stack = Looper.getMainLooper().thread.stackTrace.take(40).joinToString("\n")
                val report = "Time: " + java.util.Date() + "\nMain loop stalled for " +
                    (now - sent) + " ms\n" + stack
                Log.w("GlassWatchdog", report)
                runCatching {
                    val file = android.util.AtomicFile(java.io.File(context.noBackupFilesDir, "glass-ui-stall.txt"))
                    val stream = file.startWrite()
                    try {
                        stream.write(report.toByteArray(Charsets.UTF_8))
                        file.finishWrite(stream)
                    } catch (e: Exception) {
                        file.failWrite(stream)
                    }
                }
            }
        }, 0L, 1000L, TimeUnit.MILLISECONDS)
    }

    fun stop() {
        executor?.shutdownNow()
        executor = null
        handler.removeCallbacks(ack)
        postedAt.set(0L)
    }
}
