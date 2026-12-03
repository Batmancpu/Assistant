package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class ActivationGeometryTest {
    @Test fun fallsBackToSafeCenterWithoutCutout() {
        assertEquals(540, ActivationGeometry.center(1080, 2400, 0, 0, null, 144))
        assertEquals(972, ActivationGeometry.center(1080, 2400, 900, 0, null, 144))
        assertEquals(1200, ActivationGeometry.center(2400, 1080, 120, 0, null, 144))
    }
    @Test fun usesCenteredPortraitCutoutAndRejectsSideOrLandscapeCutouts() {
        assertEquals(600, ActivationGeometry.center(1080, 2400, 0, 0, 600, 144))
        assertEquals(540, ActivationGeometry.center(1080, 2400, 0, 0, 100, 144))
        assertEquals(1200, ActivationGeometry.center(2400, 1080, 0, 0, 1300, 144))
    }
    @Test fun acceptsSmallMotionAndRejectsSwipes() {
        assertTrue(ActivationGeometry.isTap(3f, 4f, 5))
        assertFalse(ActivationGeometry.isTap(12f, 20f, 8))
        assertFalse(ActivationGeometry.isTap(20f, 0f, 8))
    }
}
