package com.adsbanner.clean.ui

import android.os.Build

/** Let Android own predictive-back gestures wherever the platform supports them. */
internal object PredictiveBackPolicy {
    fun useLegacyAppBackCallback(): Boolean = shouldUseLegacyAppBackCallback(Build.VERSION.SDK_INT)

    internal fun shouldUseLegacyAppBackCallback(apiLevel: Int): Boolean =
        apiLevel < Build.VERSION_CODES.TIRAMISU
}
