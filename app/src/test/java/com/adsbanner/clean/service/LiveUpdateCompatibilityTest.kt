package com.adsbanner.clean.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUpdateCompatibilityTest {
    @Test fun honorUsesStandardNotificationsRegardlessOfWhichDeviceFieldIdentifiesIt() {
        assertFalse(InterceptNotifier.LiveUpdate.isCompatibleDevice("Honor", "unknown"))
        assertFalse(InterceptNotifier.LiveUpdate.isCompatibleDevice("unknown", " HONOR "))
        assertTrue(InterceptNotifier.LiveUpdate.isCompatibleDevice("Google", "google"))
    }
}
