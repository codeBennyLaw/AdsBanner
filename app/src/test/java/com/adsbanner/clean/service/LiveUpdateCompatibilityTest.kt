package com.adsbanner.clean.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUpdateCompatibilityTest {
    @Test fun honorAndroid17UsesSharedLiveUpdateChannel() {
        for ((manufacturer, brand) in listOf("Honor" to "unknown", "unknown" to " HONOR ")) {
            assertTrue(InterceptNotifier.LiveUpdate.isCompatibleDevice(37, manufacturer, brand))
            assertTrue(InterceptNotifier.LiveUpdate.requiresSharedChannel(37, manufacturer, brand))
        }
    }

    @Test fun otherHonorAndroidVersionsKeepStandardNotifications() {
        for (sdk in listOf(35, 36, 38)) {
            assertFalse(InterceptNotifier.LiveUpdate.isCompatibleDevice(sdk, "HONOR", "HONOR"))
            assertFalse(InterceptNotifier.LiveUpdate.requiresSharedChannel(sdk, "HONOR", "HONOR"))
        }
    }

    @Test fun nonHonorDevicesKeepIndependentLiveUpdateChannels() {
        for (sdk in listOf(36, 37)) {
            assertTrue(InterceptNotifier.LiveUpdate.isCompatibleDevice(sdk, "Google", "google"))
            assertFalse(InterceptNotifier.LiveUpdate.requiresSharedChannel(sdk, "Google", "google"))
        }
    }
}
