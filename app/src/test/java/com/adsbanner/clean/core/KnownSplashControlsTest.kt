package com.adsbanner.clean.core

import org.junit.Assert.*
import org.junit.Test

class KnownSplashControlsTest {
    @Test fun verifiedSplashControlsAcceptLandscapePillsButRejectOtherPagesAndLargeContainers() {
        val corner = SkipTargetPolicy.Bounds(1254, 52, 1500, 164)
        val kugou = "com.kugou.android"
        val splash = "$kugou.app.splash.SplashActivity"
        assertTrue(KnownSplashControls.matches(kugou, splash, null, "跳过 1", corner, 1620, 1080))
        assertFalse(KnownSplashControls.matches(kugou, "$kugou.MainActivity", null, "跳过 1", corner, 1620, 1080))
        assertFalse(KnownSplashControls.matches(kugou, splash, null, "跳过 1", corner.copy(bottom = 182), 1620, 1080))
        val market = "com.hihonor.appmarket"
        val main = "$market.module.main.MainActivity"
        val id = "$market:id/btn_skip"
        assertEquals("跳过 1", KnownSplashControls.normalizeLabel(market, main, id, "1", corner, 1620, 1080))
        assertNull(KnownSplashControls.normalizeLabel(market, "$market.SearchActivity", id, "1", corner, 1620, 1080))
    }

    private val button = SkipTargetPolicy.Bounds(740, 1840, 940, 1940)
    private val pkg = "tv.danmaku.bili"

    @Test fun theFirstFrameCannotUseKnownIdsBeforeItsActivityIsVerified() {
        assertFalse(KnownSplashControls.matches(pkg, "", "$pkg:id/count_down", "跳过3s", button, 1000, 2000))
        assertNull(KnownSplashControls.normalizeLabel(pkg, "", "$pkg:id/count_down", "3", button, 1000, 2000))
        assertFalse(KnownSplashControls.allowsControlActivity(pkg, "com.bilibili.app.preferences.BiliPreferencesActivity"))
        assertTrue(KnownSplashControls.allowsControlActivity(pkg, "$pkg.MainActivityV2"))
    }

    @Test fun bilibiliPlainSkipUsesItsControlIdInsteadOfAKeywordSearch() {
        for (id in KnownSplashControls.queryIds(pkg)) {
            assertTrue(id, KnownSplashControls.matches(pkg, "$pkg.MainActivityV2", id, "跳过", button, 1000, 2000))
            assertFalse(id, KnownSplashControls.matches("other.app", "other.app.Main", id, "跳过", button, 1000, 2000))
        }
        assertFalse(KnownSplashControls.matches(pkg, "$pkg.MainActivityV2", "$pkg:id/search", "跳过广告", button, 1000, 2000))
    }

    @Test fun knownCountersCanExposeOnlyATimerOrNoText() {
        val id = "$pkg:id/count_down"
        assertEquals("跳过 3s", KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", id, "3s", button, 1000, 2000))
        assertEquals("跳过 2", KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", id, "2", button, 1000, 2000))
        assertEquals("跳过", KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", id, "", button, 1000, 2000))
        assertNull(KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", "$pkg:id/search", "3s", button, 1000, 2000))
        assertNull(KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", id, "3秒后跳过", button, 1000, 2000))
    }

    @Test fun preferencesAndSearchPagesCannotUseTheKnownSplashShortcut() {
        for (activity in listOf("com.bilibili.app.preferences.BiliPreferencesActivity", "com.bilibili.search2.main.BiliMainSearchActivity"))
            assertFalse(activity, KnownSplashControls.matches(pkg, activity, "$pkg:id/skip", "跳过", button, 1000, 2000))
    }

    @Test fun knownIdsDoNotAuthorizeOtherActionsOrExpiredCountdowns() {
        for (label in listOf("跳过片头", "跳过登录", "跳过广告设置", "跳过0s", "下一步"))
            assertFalse(label, KnownSplashControls.matches(pkg, "$pkg.MainActivityV2", "$pkg:id/skip", label, button, 1000, 2000))
        assertNull(KnownSplashControls.normalizeLabel(pkg, "$pkg.MainActivityV2", "$pkg:id/count_down", "0", button, 1000, 2000))
    }

    @Test fun knownControlsStillRejectWholePageAndOffscreenBounds() {
        assertFalse(KnownSplashControls.matches(pkg, "$pkg.MainActivityV2", "$pkg:id/skip", "跳过",
            SkipTargetPolicy.Bounds(0, 0, 1000, 2000), 1000, 2000))
        assertFalse(KnownSplashControls.matches(pkg, "$pkg.MainActivityV2", "$pkg:id/skip", "跳过", button.copy(right = 1001), 1000, 2000))
    }

    @Test fun chaoxingDedicatedSplashPageCanSkipWithoutWaitingForATimerTick() {
        assertTrue(KnownSplashControls.matches("com.chaoxing.mobile", "com.chaoxing.mobile.activity.SplashActivity", null, "跳过2s", button, 1000, 2000))
        assertFalse(KnownSplashControls.matches("com.chaoxing.mobile", "com.chaoxing.mobile.MainActivity", null, "跳过广告", button, 1000, 2000))
        assertFalse(KnownSplashControls.matches("other.app", "com.chaoxing.mobile.activity.SplashActivity", null, "跳过2s", button, 1000, 2000))
    }

    @Test fun bilibiliHotSplashIsDistinctFromOrdinaryMainAndVideoPages() {
        assertTrue(KnownSplashControls.isDedicatedActivity(pkg, "$pkg.ui.splash.ad.page.HotSplashActivity"))
        assertFalse(KnownSplashControls.isDedicatedActivity(pkg, "$pkg.MainActivityV2"))
        assertFalse(KnownSplashControls.isDedicatedActivity(pkg, "com.bilibili.video.videodetail.VideoDetailsActivity"))
        assertTrue(KnownSplashControls.isMainActivity(pkg, "$pkg.MainActivityV2"))
    }

    @Test fun tabletBilibiliControlsUseTheTabletPackageNamespace() {
        val hd = "tv.danmaku.bilibilihd"
        assertTrue(KnownSplashControls.matches(hd, "$pkg.MainActivityV2", "$hd:id/count_down", "跳过3s", button, 1000, 2000))
        assertFalse(KnownSplashControls.isControlId(hd, "$pkg:id/count_down"))
    }

    @Test fun honorMarketSupportsBothVersionsOfTheTopRightSkipControl() {
        val market = "com.hihonor.appmarket"
        val main = "$market.module.main.MainActivity"
        val oldBounds = SkipTargetPolicy.Bounds(857, 141, 1008, 213)
        val newBounds = SkipTargetPolicy.Bounds(956, 188, 1180, 278)
        assertTrue(KnownSplashControls.hasControls(market))
        assertEquals(setOf("$market:id/tv_operation_skip", "$market:id/btn_skip"), KnownSplashControls.queryIds(market).toSet())
        assertTrue(KnownSplashControls.matches(market, main, "$market:id/tv_operation_skip", "跳过 2", oldBounds, 1080, 2400))
        assertTrue(KnownSplashControls.matches(market, main, "$market:id/btn_skip", "跳过 1", newBounds, 1264, 2800))
        assertEquals("跳过 1", KnownSplashControls.normalizeLabel(market, main, "$market:id/btn_skip", "1", newBounds, 1264, 2800))
    }

    @Test fun honorMarketShortcutRequiresItsVerifiedPageIdAndCompactUpperCorner() {
        val market = "com.hihonor.appmarket"
        val main = "$market.module.main.MainActivity"
        val id = "$market:id/btn_skip"
        val corner = SkipTargetPolicy.Bounds(800, 120, 940, 180)
        assertFalse(KnownSplashControls.matches(market, "", id, "跳过 1", corner, 1000, 2000))
        assertFalse(KnownSplashControls.matches(market, "$market.SearchActivity", id, "跳过 1", corner, 1000, 2000))
        assertFalse(KnownSplashControls.matches("other.app", main, id, "跳过 1", corner, 1000, 2000))
        assertFalse(KnownSplashControls.matches(market, main, "$market:id/skip", "跳过 1", corner, 1000, 2000))
        assertFalse(KnownSplashControls.matches(market, main, id, "跳过 0", corner, 1000, 2000))
        assertFalse(KnownSplashControls.matches(market, main, id, "跳过 1", button, 1000, 2000))
        assertNull(KnownSplashControls.normalizeLabel(market, main, id, "", corner.copy(left = 510), 1000, 2000))
    }

    @Test fun kugouAdSdkControlNeedsTheVerifiedSplashPageAndCompactBounds() {
        val app = "com.kugou.android"
        val splash = "$app.app.splash.SplashActivity"
        val corner = SkipTargetPolicy.Bounds(918, 191, 1157, 310)
        assertTrue(KnownSplashControls.matches(app, splash, null, "跳过", corner, 1200, 2640))
        assertEquals("跳过", KnownSplashControls.normalizeLabel(app, splash, null, "GdtCountDownView", corner, 1200, 2640))
        assertNull(KnownSplashControls.normalizeLabel(app, "$app.MainActivity", null, "GdtCountDownView", corner, 1200, 2640))
        assertNull(KnownSplashControls.normalizeLabel(app, splash, null, "createSkipView", corner, 1200, 2640))
        assertNull(KnownSplashControls.normalizeLabel(app, splash, null, "GdtCountDownView", corner.copy(left = 400), 1200, 2640))
    }
}
