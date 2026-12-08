package com.adsbanner.clean.core

/** A temporarily unresponsive control may recover; an unchanged failure must not be tapped forever. */
internal object SkipRetryPolicy {
    fun allows(failures: Int, failedAt: Long, now: Long): Boolean = when (failures) {
        1 -> now - failedAt >= 350L
        2 -> now - failedAt >= 700L
        else -> false
    }

    const val REPLACEMENT_DELAY_MS = 250L

    fun allowsRebuiltClose(retries: Int, originalId: String?, replacementId: String?,
        sameWindow: Boolean, sameBounds: Boolean): Boolean =
        retries in 0..1 && sameWindow && sameBounds && originalId == replacementId &&
            SkipRule.isSplashAdControlResourceId(originalId)
}
