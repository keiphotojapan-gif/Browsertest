package com.example.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log

object StartupDiagnostics {
    private const val TAG = "GlassStartup"
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("engine_diagnostics", Context.MODE_PRIVATE)

    fun mark(context: Context, stage: String) {
        Log.i(TAG, stage)
        prefs(context).edit().putString("stage", stage).apply()
    }

    fun previousFailure(context: Context): String? = runCatching {
        val p = prefs(context)
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val seen = p.getLong("reported_exit", 0)
        val failure = manager.getHistoricalProcessExitReasons(null, 0, 16)
            .firstOrNull { it.timestamp > seen && it.processName == context.packageName &&
                it.reason in setOf(
                    ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE,
                    ApplicationExitInfo.REASON_ANR,
                    ApplicationExitInfo.REASON_LOW_MEMORY,
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                ) } ?: return null
        val reason = when (failure.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "ネイティブクラッシュ"
            ApplicationExitInfo.REASON_CRASH -> "アプリ例外"
            ApplicationExitInfo.REASON_ANR -> "応答停止"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "メモリ不足"
            else -> "初期化エラー"
        }
        val stage = p.getString("stage", "起動前") ?: "起動前"
        p.edit().putLong("reported_exit", failure.timestamp).apply()
        Log.w(TAG, "Previous exit: $reason; stage=$stage; status=${failure.status}; pss=${failure.pss}KB")
        "前回終了: $reason ($stage)"
    }.getOrNull()
}
