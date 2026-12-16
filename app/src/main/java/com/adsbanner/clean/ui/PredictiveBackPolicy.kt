package com.adsbanner.clean.ui

import android.content.Context
import android.os.Build
import android.provider.Settings

/** Keep custom gesture previews aligned with Android's own predictive-back setting. */
internal object PredictiveBackPolicy {
    private const val SYSTEM_BACK_PREVIEW_ANIMATION = "enable_back_animation"

    fun useAppBackCallback(context: Context): Boolean {
        val apiLevel = Build.VERSION.SDK_INT
        if (apiLevel < Build.VERSION_CODES.TIRAMISU) return true
        return shouldUseCustomPreview(apiLevel, systemPreviewEnabled(context))
    }

    private fun systemPreviewEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, SYSTEM_BACK_PREVIEW_ANIMATION, 0) == 1

    internal fun shouldUseCustomPreview(apiLevel: Int, systemPreviewEnabled: Boolean): Boolean =
        apiLevel in Build.VERSION_CODES.TIRAMISU..Build.VERSION_CODES.UPSIDE_DOWN_CAKE && systemPreviewEnabled
}
