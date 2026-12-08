package com.adsbanner.clean.core

import org.junit.Assert.*
import org.junit.Test

class SplashScanSessionTest {
    @Test fun layoutScrollRetainsOnlyTheOriginalWindowForTheRestOfTheEarlyLaunch() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        assertTrue(session.retainAfterLayoutScroll(1_600, 7))
        assertEquals(7, session.layoutScrollWindowId)
        assertFalse(session.allowWeak(1_650))
        assertFalse(session.allowAdClose(1_650, 10_000))
        assertFalse(session.retainAfterLayoutScroll(1_700, 8))
        assertTrue(session.retainAfterLayoutScroll(2_900, 7))
        assertFalse(session.pending(3_001, 10_000))
        session.start("app", 4_000, resumed = true)
        assertFalse(session.retainAfterLayoutScroll(4_100, 7))
    }

    @Test fun aFeedScrollKeepsOnlyKnownControlQueriesWithinTheOriginalDeadline() {
        val session = SplashScanSession()
        session.start("tv.danmaku.bili", 1000)
        session.restrictToKnownControls()
        assertTrue(session.knownControlsOnly)
        assertTrue(session.pending(1500, 10_000))
        assertFalse(session.allowWeak(1500))
        assertFalse(session.allowAdClose(1500, 10_000))
        assertFalse(session.pending(11_001, 10_000))
        session.onUserInteraction()
        assertFalse(session.pending(1500, 10_000))
    }

    @Test fun aKnownOnlyMainReturnNeverEnablesGenericCloseOrExtendsItsWindow() {
        val session = SplashScanSession()
        session.start("tv.danmaku.bili", 1000, resumed = true, knownControlsOnly = true)
        assertTrue(session.pending(1500, 10_000))
        assertTrue(session.knownControlsOnly)
        assertFalse(session.allowWeak(1500))
        assertFalse(session.pending(11_001, 10_000))
        session.clear()
        assertFalse(session.knownControlsOnly)
    }

    @Test fun userNavigationEndsAllSplashActionsUntilANewLaunch() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        assertTrue(session.allowAdClose(1_100, 10_000))
        session.onUserInteraction()
        assertFalse(session.allowAdClose(1_200, 10_000))
        assertFalse(session.pending(1_200, 10_000))
        assertFalse(session.allowWeak(1_200))
        session.start("other", 2_000)
        assertTrue(session.allowAdClose(2_100, 10_000))
    }

    @Test fun independentlyConfirmedCrossCanArriveLateButCannotRearmNormalPages() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        assertFalse(session.allowWeak(5_000))
        assertTrue(session.allowAdClose(5_000, 10_000))
        assertFalse(session.allowAdClose(11_001, 10_000))
        session.updateCoverage(5_000, true)
        assertFalse(session.allowAdClose(5_100, 10_000))
        session.start("app", 12_000, resumed = true)
        assertFalse(session.allowAdClose(12_100, 10_000))
        session.clear()
        assertFalse(session.allowAdClose(12_100, 10_000))
    }

    @Test fun userNavigationWhileCoveredCannotResumeClicksAfterTheShadeCloses() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        session.updateCoverage(1_100, true)
        session.onUserInteraction()
        session.updateCoverage(1_200, false)
        assertFalse(session.pending(1_300, 10_000))
        assertFalse(session.allowWeak(1_300))
        assertFalse(session.allowAdClose(1_300, 10_000))
    }
    @Test fun userInteractionAlsoEndsAResumedScan() {
        val session = SplashScanSession()
        session.start("app", 1_000, resumed = true)
        assertTrue(session.pending(1_100, 10_000))
        session.onUserInteraction()
        assertFalse(session.pending(1_200, 10_000))
        session.clear()
        assertFalse(session.pending(1_300, 10_000))
    }

    @Test fun notificationShadeDoesNotConsumeTheSplashWindow() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        session.updateCoverage(1_500, true)
        assertEquals(500L, session.age(15_000))
        assertTrue(session.pending(15_000, 10_000))
        session.updateCoverage(15_000, false)
        assertEquals(600L, session.age(15_100))
        assertTrue(session.pending(15_100, 10_000))
    }

    @Test fun repeatedSystemEventsDoNotExtendThePauseTwice() {
        val session = SplashScanSession()
        session.start("app", 0)
        session.updateCoverage(500, true)
        session.updateCoverage(1_500, true)
        session.updateCoverage(2_500, true)
        session.updateCoverage(3_000, false)
        session.updateCoverage(3_200, false)
        assertEquals(700L, session.age(3_200))
    }

    @Test fun repeatedPullDownAndCollapseAccumulateOnlyCoveredTime() {
        val session = SplashScanSession()
        session.start("app", 0)
        session.updateCoverage(500, true)
        session.updateCoverage(2_000, false)
        session.updateCoverage(2_500, true)
        session.updateCoverage(4_000, false)
        assertEquals(1_500L, session.age(4_500))
    }

    @Test fun normalSplashDetectionStillExpires() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        assertTrue(session.pending(11_000, 10_000))
        assertFalse(session.pending(11_001, 10_000))
    }

    @Test fun longShadeSessionCannotKeepPollingForever() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        session.updateCoverage(1_100, true)
        assertTrue(session.pending(41_000, 10_000))
        assertFalse(session.pending(41_001, 10_000))
    }

    @Test fun switchingAppsDropsTheOldLaunchAndPause() {
        val session = SplashScanSession()
        session.start("first", 0)
        session.updateCoverage(500, true)
        session.start("second", 2_000)
        assertEquals("second", session.packageName)
        assertFalse(session.covered)
        assertEquals(300L, session.age(2_300))
        session.clear()
        assertNull(session.packageName)
        assertFalse(session.pending(3_000, 10_000))
    }

    @Test fun weakCloseMatchingIsNotExtendedAcrossTheNotificationShade() {
        val session = SplashScanSession()
        session.start("app", 0)
        assertTrue(session.allowWeak(500))
        session.updateCoverage(500, true)
        assertFalse(session.allowWeak(600))
        session.updateCoverage(12_000, false)
        assertTrue(session.pending(12_000, 10_000))
        assertFalse(session.allowWeak(12_000))
    }

    @Test fun oldActiveWindowDuringLaunchGetsABoundedGracePeriod() {
        val session = SplashScanSession()
        session.start("app", 1_000)
        assertTrue(session.awaitingTarget(1_100))
        assertTrue(session.awaitingTarget(16_000))
        assertFalse(session.awaitingTarget(16_001))
        session.start("second", 7_000)
        assertTrue(session.awaitingTarget(7_100))
        session.observeTarget()
        assertFalse(session.awaitingTarget(7_200))
    }

    @Test fun resumedDetectionIsFiniteAndNeverEnablesGenericClose() {
        val session = SplashScanSession()
        session.start("app", 1_000, resumed = true)
        assertTrue(session.resumed)
        assertTrue(session.pending(1_500, 10_000))
        assertFalse(session.allowWeak(1_500))
        assertFalse(session.pending(11_001, 10_000))
        session.start("other", 12_000)
        assertFalse(session.resumed)
        assertTrue(session.allowWeak(12_100))
    }
}
