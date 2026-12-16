package com.adsbanner.clean.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackPolicyTest {
    @Test fun platformOwnsBackGesturesOnAndroid13AndNewer() {
        assertTrue(PredictiveBackPolicy.shouldUseLegacyAppBackCallback(32))
        assertFalse(PredictiveBackPolicy.shouldUseLegacyAppBackCallback(33))
        assertFalse(PredictiveBackPolicy.shouldUseLegacyAppBackCallback(34))
        assertFalse(PredictiveBackPolicy.shouldUseLegacyAppBackCallback(35))
    }
}
