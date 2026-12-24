package com.example

import com.example.motion.SafariPhysics
import org.junit.Assert.assertEquals
import org.junit.Test

class SafariCornerSafetyTest {
    @Test fun negativeSpringOvershootClampsToZero() {
        assertEquals(0f, SafariPhysics.safeCornerRadius(-0.037016988f), 0f)
    }
    @Test fun validAndUpperBounds() {
        assertEquals(14f, SafariPhysics.safeCornerRadius(14f), 0f)
        assertEquals(28f, SafariPhysics.safeCornerRadius(31f), 0f)
    }
    @Test fun invalidValuesDoNotReachShape() {
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.NaN), 0f)
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, SafariPhysics.safeCornerRadius(Float.POSITIVE_INFINITY), 0f)
    }
}
