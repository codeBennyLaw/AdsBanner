package com.adsbanner.clean.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackPolicyTest {
    @Test fun customGesturePreviewFollowsTheAndroidSettingOnAndroid13And14() {
        assertFalse(PredictiveBackPolicy.shouldUseCustomPreview(32, true))
        assertFalse(PredictiveBackPolicy.shouldUseCustomPreview(33, false))
        assertTrue(PredictiveBackPolicy.shouldUseCustomPreview(33, true))
        assertTrue(PredictiveBackPolicy.shouldUseCustomPreview(34, true))
        assertFalse(PredictiveBackPolicy.shouldUseCustomPreview(34, false))
    }

    @Test fun newerAndroidUsesThePlatformBackPreviewInsteadOfTheAppOverride() {
        assertFalse(PredictiveBackPolicy.shouldUseCustomPreview(35, true))
    }
}
