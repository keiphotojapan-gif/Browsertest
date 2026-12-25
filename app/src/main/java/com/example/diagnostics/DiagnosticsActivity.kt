package com.example.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DiagnosticsActivity : ComponentActivity() {
    private var report = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val body = TextView(this).apply {
            text = "診断情報を読み込んでいます"
            textSize = 13f
            setTextIsSelectable(true)
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        val copy = button("診断情報をコピー") {
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("GlassBrowser diagnostic", report))
        }.apply { isEnabled = false }
        val share = button("診断情報を共有") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, report)
            }, "診断情報を共有"))
        }.apply { isEnabled = false }
        val refresh = button("再読み込み") {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { collectReport() }
                report = result
                body.text = result
                copy.isEnabled = true
                share.isEnabled = true
            }
        }
        content.addView(TextView(this).apply {
            text = "GlassBrowser 応答停止診断"
            textSize = 20f
        })
        content.addView(TextView(this).apply {
            text = "端末内の診断情報です。共有前に内容を確認してください。"
            textSize = 13f
        })
        content.addView(copy)
        content.addView(share)
        content.addView(refresh)
        content.addView(button("WebKit単体テスト（ガラスなし）") {
            startActivity(Intent(this, WebKitProbeActivity::class.java))
        })
        content.addView(ScrollView(this).apply { addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(content)
        refresh.performClick()
    }

    private fun collectReport(): String = buildString {
        append("GlassBrowser ").append(com.example.BuildConfig.VERSION_NAME).append(" diagnostic\n")
        append("Experimental GPU: ").append(com.example.BuildConfig.GLASS_GPU_EXPERIMENTAL).append('\n')
        append("Last stage: ").append(getSharedPreferences("engine_diagnostics", MODE_PRIVATE).getString("stage", "unknown")).append('\n')
        append("Android API ").append(android.os.Build.VERSION.SDK_INT)
            .append(" / ").append(android.os.Build.MANUFACTURER).append(" ")
            .append(android.os.Build.MODEL).append('\n')
        val stall = File(noBackupFilesDir, "glass-ui-stall.txt")
        if (stall.isFile) {
            append("\n--- Last main-loop stall ---\n")
            append(runCatching { stall.readText().take(24000) }.getOrElse { it.javaClass.simpleName })
            append('\n')
        }
        val manager = getSystemService(ActivityManager::class.java)
        val failures = runCatching {
            manager?.getHistoricalProcessExitReasons(null, 0, 16).orEmpty()
        }.getOrDefault(emptyList()).filter {
            it.reason in setOf(ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
        }.take(4)
        if (failures.isEmpty() && !stall.isFile) append("\n応答停止・異常終了の記録はありません。")
        for ((index, entry) in failures.withIndex()) {
            append("\n--- Exit ---\n")
            append(java.util.Date(entry.timestamp)).append('\n')
            append("process=").append(entry.processName)
            append(" reason=").append(entry.reason).append(" status=").append(entry.status)
            append(" pss=").append(entry.pss).append(" KB\n")
            if (index == 0) {
                runCatching {
                    entry.traceInputStream?.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0
                        while (total < buffer.size) {
                            val n = input.read(buffer, total, buffer.size - total)
                            if (n <= 0) break
                            total += n
                        }
                        append(String(buffer, 0, total, Charsets.UTF_8))
                        if (total == buffer.size) append("\n[trace truncated]")
                    }
                }
            }
            append('\n')
        }
    }
}
