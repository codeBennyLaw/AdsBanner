package com.adsbanner.clean.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingSkipEventPolicyTest {
    @Test fun targetAppEventsCanConfirmTheSkip() {
        assertTrue(PendingSkipEventPolicy.shouldVerify("video.app", "video.app", false))
    }

    @Test fun windowListChangesCanConfirmAnOverlayOrAppWindowTransition() {
        assertTrue(PendingSkipEventPolicy.shouldVerify("video.app", "system.ui", true))
        assertTrue(PendingSkipEventPolicy.shouldVerify("video.app", null, true))
    }

    @Test fun unrelatedEventsDoNotTriggerAnotherTreeRead() {
        assertFalse(PendingSkipEventPolicy.shouldVerify("video.app", "launcher.app", false))
    }
}
