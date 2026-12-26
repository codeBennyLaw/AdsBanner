package com.adsbanner.clean.ui

import android.content.Context
import android.content.res.Configuration

object TabletLayout {
    private const val TABLET_MIN_WIDTH_DP = 600
    internal const val SPLIT_MIN_WIDTH_DP = 1000
    internal const val SPLIT_PRIMARY_RATIO = 0.4f

    fun isTablet(context: Context): Boolean {
        return isTabletWidth(context.resources.configuration.smallestScreenWidthDp)
    }

    fun isLandscapeTablet(context: Context): Boolean {
        val configuration = context.resources.configuration
        return isLandscapeTablet(
            configuration.smallestScreenWidthDp,
            configuration.screenWidthDp,
            configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        )
    }

    internal fun isTabletWidth(smallestWidthDp: Int): Boolean = smallestWidthDp >= TABLET_MIN_WIDTH_DP

    internal fun isLandscapeTablet(smallestWidthDp: Int, windowWidthDp: Int, landscape: Boolean): Boolean =
        isTabletWidth(smallestWidthDp) && landscape && windowWidthDp >= SPLIT_MIN_WIDTH_DP
}
