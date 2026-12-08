package com.adsbanner.clean.core

import kotlin.math.abs

/** Matching text alone cannot authorize a tap on a settings row, article or tutorial. */
internal object SplashSkipPolicy {
    private val navigationContainers = setOf("ScrollView", "HorizontalScrollView", "NestedScrollView", "RecyclerView", "ListView", "AbsListView", "GridView", "ViewPager", "ViewPager2")

    fun isNavigationContainer(className: String?): Boolean = className?.substringAfterLast('.') in navigationContainers

    fun compactClose(target: SkipTargetPolicy.Bounds, width: Int, height: Int): Boolean =
        target.width <= width * 0.24f && target.height <= height * 0.08f &&
            SkipTargetPolicy.score(SkipRule.WEAK, target, width, height, closeIcon = true) > 0

    fun actionable(hasClickAction: Boolean, editable: Boolean, checkable: Boolean, scrollable: Boolean): Boolean =
        hasClickAction && !editable && !checkable && !scrollable

    fun hasEvidence(label: String, viewId: String?, nearbyAd: Boolean): Boolean =
        SkipRule.match(label) == SkipRule.STRONG &&
            (JumpAdRule.hasSkipCountdown(label) || SkipRule.isAdSkipResourceId(viewId) || nearbyAd)

    fun compactUpperRight(target: SkipTargetPolicy.Bounds, width: Int, height: Int): Boolean =
        target.width <= width * 0.32f && target.height <= height * 0.08f &&
            target.left >= width * 0.55f && target.bottom <= height * 0.25f &&
            SkipTargetPolicy.score(SkipRule.STRONG, target, width, height) == 100

    /** A touch-only label without a timer needs explicit wording and separate live ad evidence. */
    fun allowsMarkedAdTouch(label: String, target: SkipTargetPolicy.Bounds, width: Int, height: Int): Boolean =
        JumpAdRule.skipCountdownSeconds(label) == null && JumpAdRule.isAdSkip(label) &&
            compactUpperRight(target, width, height)

    fun fitsPaddedCountdownParent(label: SkipTargetPolicy.Bounds, parent: SkipTargetPolicy.Bounds,
        width: Int, height: Int): Boolean =
        parent.contains(label) && label.area > 0 && parent.area <= label.area * 3 &&
            compactUpperRight(parent, width, height)

    /** Unknown touch-only controls need a live countdown and a bounded active scan. */
    fun allowsCountdownFallback(label: String, viewId: String?, target: SkipTargetPolicy.Bounds,
        width: Int, height: Int, activeScan: Boolean, covered: Boolean, safeHierarchy: Boolean): Boolean =
        activeScan && !covered && safeHierarchy && !SkipRule.isOrdinaryResourceId(viewId) && !SkipRule.isSearchResourceId(viewId) &&
            JumpAdRule.skipCountdownSeconds(label)?.let { it in 1..10 } == true &&
            target.width <= width * 0.32f && target.height <= height * 0.08f &&
            SkipTargetPolicy.score(SkipRule.STRONG, target, width, height) > 0

    /** An independent compact ad label must occupy the same vertical band as the control. */
    fun markerNearTarget(label: String, marker: SkipTargetPolicy.Bounds,
        target: SkipTargetPolicy.Bounds, width: Int, height: Int): Boolean =
        SkipRule.isStandaloneAdMarker(SkipRule.normalizedLabel(label)) &&
            SkipTargetPolicy.smallTarget(marker, width, height) &&
            SkipTargetPolicy.score(SkipRule.STRONG, target, width, height) > 0 &&
            !(marker.left < target.right && target.left < marker.right &&
                marker.top < target.bottom && target.top < marker.bottom) &&
            abs((marker.top.toLong() + marker.bottom) - (target.top.toLong() + target.bottom)) <=
                maxOf(height * 0.24f, target.height * 4f)
}
