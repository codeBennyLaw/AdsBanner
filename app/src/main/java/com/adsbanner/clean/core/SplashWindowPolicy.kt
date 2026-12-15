package com.adsbanner.clean.core

/** Limits behind-window clicks to small floating windows that cover almost none of the ad page. */
internal object SplashWindowPolicy {
    fun isSmallOverlay(target: SkipTargetPolicy.Bounds, overlay: SkipTargetPolicy.Bounds): Boolean {
        if (target.width <= 0 || target.height <= 0 || overlay.width <= 0 || overlay.height <= 0 ||
            overlay.width * 5 >= target.width * 4 ||
            overlay.height * 5 >= target.height * 4 || overlay.area * 100 >= target.area * 60) return false

        val overlapWidth = (minOf(target.right, overlay.right) - maxOf(target.left, overlay.left)).coerceAtLeast(0)
        val overlapHeight = (minOf(target.bottom, overlay.bottom) - maxOf(target.top, overlay.top)).coerceAtLeast(0)
        return overlapWidth.toLong() * overlapHeight * 100 >= overlay.area * 80
    }
}
