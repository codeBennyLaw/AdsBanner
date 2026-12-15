package com.adsbanner.clean.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashWindowPolicyTest {
    private val app = SkipTargetPolicy.Bounds(0, 0, 1_000, 2_000)

    @Test fun compactFloatingWindowOverTheAdPageCanBeTreatedAsAnObstruction() {
        assertTrue(SplashWindowPolicy.isSmallOverlay(app, SkipTargetPolicy.Bounds(620, 120, 980, 560)))
    }

    @Test fun fullScreenAndSideBySideWindowsRemainApplicationSwitches() {
        assertFalse(SplashWindowPolicy.isSmallOverlay(app, SkipTargetPolicy.Bounds(0, 0, 1_000, 2_000)))
        assertFalse(SplashWindowPolicy.isSmallOverlay(app, SkipTargetPolicy.Bounds(0, 0, 450, 2_000)))
        assertFalse(SplashWindowPolicy.isSmallOverlay(app, SkipTargetPolicy.Bounds(500, 0, 1_000, 2_000)))
    }

    @Test fun aWindowMostlyOutsideTheAppAreaDoesNotQualify() {
        assertFalse(SplashWindowPolicy.isSmallOverlay(app, SkipTargetPolicy.Bounds(900, 100, 1_300, 500)))
    }
}
