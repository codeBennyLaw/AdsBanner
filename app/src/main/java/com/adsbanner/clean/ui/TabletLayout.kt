package com.adsbanner.clean.ui

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.min

object TabletLayout {
    private const val TABLET_MIN_WIDTH_DP = 600

    fun isTablet(context: Context): Boolean {
        if (context.resources.configuration.smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP) {
            return true
        }
        val metrics = DisplayMetrics()
        display(context)?.getRealMetrics(metrics)
        if (metrics.widthPixels > 0 && metrics.heightPixels > 0 && metrics.density > 0f) {
            return min(metrics.widthPixels, metrics.heightPixels) / metrics.density >= TABLET_MIN_WIDTH_DP
        }
        return false
    }

    fun isLandscapeTablet(context: Context): Boolean =
        isTablet(context) && display(context)?.let { display ->
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            metrics.widthPixels > metrics.heightPixels
        } == true

    @Suppress("DEPRECATION")
    private fun display(context: Context) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        context.display
    } else {
        context.getSystemService(WindowManager::class.java).defaultDisplay
    }

}
