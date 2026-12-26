package com.adsbanner.clean.ui

import android.content.Context
import androidx.window.layout.WindowMetricsCalculator
import kotlin.math.roundToInt

object TabletLayout {
    private const val TABLET_MIN_WIDTH_DP = 600
    internal const val SPLIT_MIN_WIDTH_DP = 1000
    internal const val SPLIT_PRIMARY_RATIO = 0.4f

    fun isTablet(context: Context): Boolean {
        return isTabletWidth(context.resources.configuration.smallestScreenWidthDp)
    }

    fun isLandscapeTablet(context: Context): Boolean {
        val bounds = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(context).bounds
        val density = context.resources.displayMetrics.density
        return supportsSplit(bounds.width() / density, bounds.height() / density,
            context.resources.configuration.fontScale)
    }

    internal fun minimumSplitWidth(fontScale: Float): Int =
        (SPLIT_MIN_WIDTH_DP * fontScale.coerceAtLeast(1f)).roundToInt()

    /** Classify the usable window, including a folded cover screen or a desktop-sized window. */
    internal fun supportsSplit(widthDp: Float, heightDp: Float, fontScale: Float = 1f): Boolean =
        heightDp >= TABLET_MIN_WIDTH_DP && widthDp > heightDp && widthDp >= minimumSplitWidth(fontScale)

    internal fun isTabletWidth(smallestWidthDp: Int): Boolean = smallestWidthDp >= TABLET_MIN_WIDTH_DP

}
