package com.example

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.diagnostics.WebKitProbeActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BareWebKitSmokeTest {
    @Test fun localHtmlAndJavascript() {
        ActivityScenario.launch(WebKitProbeActivity::class.java).use { scenario ->
            lateinit var probe: WebKitProbeActivity
            scenario.onActivity { probe = it }
            val deadline = android.os.SystemClock.elapsedRealtime() + 60_000L
            while (probe.probeResult in setOf("PREPARING", "LOADING", "VERIFYING") &&
                android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(200)
            }
            assertEquals("Bare WPE did not finish", "OK", probe.probeResult)
        }
    }
}
