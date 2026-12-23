package com.adsbanner.clean.core

import org.junit.Assert.*
import org.junit.Test

class SplashSkipPolicyTest {
    // Approximate visible pill bounds from the 1620 x 1080 landscape report.
    private val landscapeSkip = SkipTargetPolicy.Bounds(1254, 52, 1500, 164)

    @Test fun landscapeSkipPillCanReachTouchFallbackAfterItsCountdownDecreases() {
        val tracker = SplashCountdownTracker()
        fun eligible(label: String, now: Long): Boolean =
            SplashSkipPolicy.allowsCountdownFallback(label, null, landscapeSkip, 1620, 1080,
                activeScan = true, covered = false, safeHierarchy = true) &&
                tracker.observe(10, label, landscapeSkip, now)

        assertEquals(SkipRule.STRONG, SkipRule.match("跳过 1"))
        assertTrue(SplashSkipPolicy.compactUpperRight(landscapeSkip, 1620, 1080))
        assertFalse(eligible("跳过 2", 0))
        assertTrue(eligible("跳过 1", 1000))
        tracker.consume(10, "跳过 1", landscapeSkip, 1000)
        assertFalse(eligible("跳过 1", 1100))
    }

    @Test fun landscapePillFitsMarkedAdAndSplitCountdownParentChecks() {
        assertTrue(SplashSkipPolicy.allowsMarkedAdTouch("跳过广告", landscapeSkip, 1620, 1080))
        val label = SkipTargetPolicy.Bounds(1285, 82, 1465, 142)
        assertTrue(SplashSkipPolicy.fitsPaddedCountdownParent(label, landscapeSkip, 1620, 1080))
        assertFalse(SplashSkipPolicy.compactClose(landscapeSkip, 1620, 1080))
    }

    @Test fun landscapeFallbackStillRejectsUnsafeContextsAndOversizedTargets() {
        fun allowed(target: SkipTargetPolicy.Bounds = landscapeSkip, active: Boolean = true,
            covered: Boolean = false, safe: Boolean = true, label: String = "跳过 1", id: String? = null) =
            SplashSkipPolicy.allowsCountdownFallback(label, id, target, 1620, 1080, active, covered, safe)

        assertTrue(allowed())
        assertFalse(allowed(active = false))
        assertFalse(allowed(covered = true))
        assertFalse(allowed(safe = false))
        for (label in listOf("跳过", "跳过 0", "跳过登录 1", "1秒后可跳过"))
            assertFalse(label, allowed(label = label))
        for (id in listOf("app:id/ad_skip_switch", "app:id/search"))
            assertFalse(id, allowed(id = id))
        for (target in listOf(landscapeSkip.copy(bottom = 182), landscapeSkip.copy(left = 970),
                landscapeSkip.copy(right = 1621), landscapeSkip.copy(top = -1)))
            assertFalse(target.toString(), allowed(target))
    }

    @Test fun portraitAndVeryWideWindowsKeepTheirHeightLimits() {
        val tallPortrait = SkipTargetPolicy.Bounds(800, 50, 1000, 200)
        assertFalse(SplashSkipPolicy.compactUpperRight(tallPortrait, 1080, 1620))
        val wideWindow = SkipTargetPolicy.Bounds(2500, 10, 2800, 130)
        assertTrue(SplashSkipPolicy.compactUpperRight(wideWindow, 3000, 1000))
        assertFalse(SplashSkipPolicy.compactUpperRight(wideWindow.copy(bottom = 131), 3000, 1000))
    }

    @Test fun independentlyMarkedTouchOnlyControlsStillNeedExplicitAdWordingAndCornerBounds() {
        val corner = SkipTargetPolicy.Bounds(800, 150, 960, 230)
        assertTrue(SplashSkipPolicy.allowsMarkedAdTouch("跳过广告", corner, 1000, 2000))
        assertTrue(SplashSkipPolicy.allowsMarkedAdTouch("Skip ad", corner, 1000, 2000))
        for (label in listOf("跳过", "跳过 0", "跳过 1", "跳过广告设置"))
            assertFalse(label, SplashSkipPolicy.allowsMarkedAdTouch(label, corner, 1000, 2000))
        assertFalse(SplashSkipPolicy.allowsMarkedAdTouch("跳过广告", corner.copy(top = 620, bottom = 700), 1000, 2000))
    }

    @Test fun gaodeStyleSplitCountdownCanUseItsCompactPaddedParent() {
        val label = SkipTargetPolicy.Bounds(969, 188, 1139, 246)
        val parent = SkipTargetPolicy.Bounds(902, 168, 1172, 266)
        assertFalse(SkipTargetPolicy.preciseParent(label, parent))
        assertTrue(SplashSkipPolicy.fitsPaddedCountdownParent(label, parent, 1220, 2712))
        assertFalse(SplashSkipPolicy.fitsPaddedCountdownParent(label, parent.copy(left = 620), 1220, 2712))
        assertEquals("跳过广告 2", SkipRule.withCountdown("跳过广告", "2"))
    }

    @Test fun knownScrollingAndPagingContainersAreUnsafeEvenBeforeTheyExposeScrollableFlags() {
        for (name in listOf("android.widget.ScrollView", "android.widget.HorizontalScrollView", "androidx.core.widget.NestedScrollView", "androidx.recyclerview.widget.RecyclerView", "android.widget.ListView", "androidx.viewpager2.widget.ViewPager2"))
            assertTrue(name, SplashSkipPolicy.isNavigationContainer(name))
        for (name in listOf("android.widget.TextView", "android.widget.FrameLayout", "android.widget.Button", "android.webkit.WebView"))
            assertFalse(name, SplashSkipPolicy.isNavigationContainer(name))
        assertFalse(SplashSkipPolicy.isNavigationContainer(null))
    }

    @Test fun touchOnlyCountdownFallbackRequiresACompactTargetAndAnActiveScan() {
        val right = SkipTargetPolicy.Bounds(820, 1810, 960, 1890)
        assertTrue(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right, 1000, 2000, true, false, true))
        assertTrue(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right.copy(top = 100, bottom = 180), 1000, 2000, true, false, true))
        assertFalse(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right, 1000, 2000, false, false, true))
        assertFalse(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right, 1000, 2000, true, true, true))
        assertFalse(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right, 1000, 2000, true, false, false))
        assertTrue(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right.copy(left = 200, right = 340), 1000, 2000, true, false, true))
        assertTrue(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right.copy(top = 1000, bottom = 1080), 1000, 2000, true, false, true))
        assertFalse(SplashSkipPolicy.allowsCountdownFallback("跳过2s", null, right.copy(left = 500), 1000, 2000, true, false, true))
    }

    @Test fun touchFallbackDoesNotAdmitSettingsPlainLabelsOrFinishedTimers() {
        val right = SkipTargetPolicy.Bounds(820, 1810, 960, 1890)
        for (label in listOf("跳过广告", "跳过", "2s后可跳过", "跳过登录2s", "跳过0s", "跳过30s"))
            assertFalse(label, SplashSkipPolicy.allowsCountdownFallback(label, null, right, 1000, 2000, true, false, true))
        for (id in listOf("android:id/title", "app:id/ad_skip_switch", "app:id/adSkipDescription"))
            assertFalse(id, SplashSkipPolicy.allowsCountdownFallback("跳过2s", id, right, 1000, 2000, true, false, true))
        assertFalse(SplashSkipPolicy.allowsCountdownFallback("跳过2s", "app:id/search", right, 1000, 2000, true, false, true))
    }

    @Test fun ordinaryLabelsCannotAuthorizeATapEvenWhenTheyMatchTheSkipVocabulary() {
        for (label in listOf("跳过广告", "关闭广告", "跳过", "skip ad", "Skip", "广告 | 跳过")) {
            assertEquals(label, SkipRule.STRONG, SkipRule.match(label))
            assertFalse(label, SplashSkipPolicy.hasEvidence(label, "example.app:id/title", nearbyAd = false))
        }
        for (label in listOf("广告设置", "跳过广告说明", "跳过登录", "广告 | 5秒后可跳过"))
            assertFalse(label, SplashSkipPolicy.hasEvidence(label, "example.app:id/splash_skip", nearbyAd = true))
    }

    @Test fun actualSkipCountdownsRetainSupportedChineseAndEnglishFormats() {
        for (label in listOf("跳过5秒", "跳过广告 3", "2跳过", "2s｜跳过", "跳过（5）", "Skip ad 5s", "3s skip ad")) {
            assertTrue(label, JumpAdRule.hasSkipCountdown(label))
            assertTrue(label, SplashSkipPolicy.hasEvidence(label, null, nearbyAd = false))
        }
        for (label in listOf("5秒后可跳过", "跳过登录 5秒", "跳过片头 5秒", "skip ad in 5s"))
            assertFalse(label, JumpAdRule.hasSkipCountdown(label))
    }

    @Test fun adActionIdsAreEvidenceButSettingsIdsAreNot() {
        for (entry in listOf("splash_skip_btn", "adSkipButton", "tt_splash_skip", "ad_close", "ads_dismiss")) {
            assertTrue(entry, SkipRule.isAdSkipResourceId("example.app:id/$entry"))
            assertTrue(entry, SplashSkipPolicy.hasEvidence("跳过广告", "example.app:id/$entry", nearbyAd = false))
        }
        for (entry in listOf("skip", "title", "skip_ad_settings", "ad_skip_switch", "splash_skip_summary", "ad_skip_checkbox"))
            assertFalse(entry, SkipRule.isAdSkipResourceId("example.app:id/$entry"))
        assertFalse(SkipRule.isAdSkipResourceId(null))
        assertFalse(SkipRule.isAdSkipResourceId("splash_skip_btn"))
        assertTrue(SplashSkipPolicy.hasEvidence("跳过", null, nearbyAd = true))
    }

    @Test fun textCheckboxesAndScrollableRowsCannotMasqueradeAsButtons() {
        assertTrue(SplashSkipPolicy.actionable(true, false, false, false))
        assertFalse(SplashSkipPolicy.actionable(false, false, false, false))
        assertFalse(SplashSkipPolicy.actionable(true, true, false, false))
        assertFalse(SplashSkipPolicy.actionable(true, false, true, false))
        assertFalse(SplashSkipPolicy.actionable(true, false, false, true))
    }

    @Test fun onlyIndependentNearbyAdMarkersCanConfirmAnUnnumberedButton() {
        val target = SkipTargetPolicy.Bounds(800, 100, 950, 160)
        val marker = SkipTargetPolicy.Bounds(20, 100, 80, 140)
        assertTrue(SplashSkipPolicy.markerNearTarget("广告", marker, target, 1000, 2000))
        assertTrue(SplashSkipPolicy.markerNearTarget("AD", marker, target, 1000, 2000))
        for (label in listOf("广告设置", "跳过广告", "会员免广告", "去广告"))
            assertFalse(label, SplashSkipPolicy.markerNearTarget(label, marker, target, 1000, 2000))
        assertFalse(SplashSkipPolicy.markerNearTarget("广告", target, target, 1000, 2000))
        assertFalse(SplashSkipPolicy.markerNearTarget("广告", marker.copy(top = 1400, bottom = 1450), target, 1000, 2000))
        assertFalse(SplashSkipPolicy.markerNearTarget("广告", marker.copy(right = 900), target, 1000, 2000))
    }
}
