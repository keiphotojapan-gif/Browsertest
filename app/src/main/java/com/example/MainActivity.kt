package com.example

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.BrowserViewModel
import com.example.engine.StartupDiagnostics
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.SafariBrowserScreen
import com.example.ui.theme.DarkCanvas
import com.example.ui.theme.GlassBrowserTheme
import com.example.ui.theme.LightCanvas

class MainActivity : ComponentActivity() {
    private val browserViewModel: BrowserViewModel by viewModels()
    private val uiMonitor by lazy { com.example.engine.UiResponsivenessMonitor(applicationContext) }

    override fun onStart() {
        super.onStart()
        uiMonitor.start()
    }

    override fun onStop() {
        uiMonitor.stop()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { browserViewModel.webViewController.releaseIdleSession() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        uiMonitor.start()
        // Set full-bleed cutout mode before inflating Compose to prevent frame-0 letterboxing/flash
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        super.onCreate(savedInstanceState)

        // Query the previous process exit without blocking Compose initialization.
        lifecycleScope.launch {
            val failure = withContext(Dispatchers.IO) { StartupDiagnostics.previousFailure(this@MainActivity) }
            StartupDiagnostics.mark(this@MainActivity, "ホーム表示")
            if (failure != null) {
                delay(400L)
                browserViewModel.showToast(failure)
            }
        }

        setContent {
            val state by browserViewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = state.darkThemeOverride ?: systemDark
            val rootCanvas = if (isDark) DarkCanvas else LightCanvas

            // Synchronize Window background, system bar icon contrast, and Compose root canvas
            LaunchedEffect(isDark) {
                window.setBackgroundDrawable(ColorDrawable(rootCanvas.toArgb()))
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                )
            }

            GlassBrowserTheme(darkTheme = isDark) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(rootCanvas),
                ) {
                    SafariBrowserScreen(
                        viewModel = browserViewModel,
                        isDark = isDark,
                    )
                }
            }
        }
    }
}
