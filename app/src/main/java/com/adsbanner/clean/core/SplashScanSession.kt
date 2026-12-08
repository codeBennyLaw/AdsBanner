package com.adsbanner.clean.core

/** 通知栏遮挡不消耗开屏检测时间，但等待仍有总时限，避免长期后台轮询。 */
internal class SplashScanSession {
    var packageName: String? = null
        private set
    var resumed = false
        private set
    var sharingReturn = false
        private set
    var knownControlsOnly = false
        private set
    private var startedAt = 0L
    private var coveredAt: Long? = null
    private var coveredMs = 0L
    private var targetSeen = false
    private var interacted = false
    var layoutScrollWindowId: Int? = null
        private set

    val covered: Boolean get() = coveredAt != null

    fun start(pkg: String, now: Long, resumed: Boolean = false, knownControlsOnly: Boolean = false, sharingReturn: Boolean = false) {
        clear()
        packageName = pkg
        startedAt = now
        this.resumed = resumed
        this.knownControlsOnly = knownControlsOnly
        this.sharingReturn = sharingReturn
    }

    fun clear() {
        packageName = null
        resumed = false
        sharingReturn = false
        knownControlsOnly = false
        startedAt = 0L
        coveredAt = null
        coveredMs = 0L
        targetSeen = false
        interacted = false
        layoutScrollWindowId = null
    }

    fun updateCoverage(now: Long, isCovered: Boolean) {
        if (packageName == null) return
        if (isCovered) {
            if (coveredAt == null) coveredAt = now
        } else {
            coveredAt?.let { coveredMs += (now - it).coerceAtLeast(0L) }
            coveredAt = null
        }
    }

    fun age(now: Long): Long = (now - startedAt - coveredMs -
        (coveredAt?.let { now - it } ?: 0L)).coerceAtLeast(0L)

    fun pending(now: Long, windowMs: Long): Boolean = packageName != null && (!interacted || knownControlsOnly) &&
        age(now) <= windowMs && now - startedAt <= windowMs + 30_000L &&
        (layoutScrollWindowId == null || now - startedAt <= EARLY_LAYOUT_MS) &&
        (!sharingReturn || now - startedAt <= 3_000L)

    // 通知栏可能盖住广告直到它自行消失，恢复时不能把正常页面的「关闭」当作开屏按钮。
    fun allowWeak(now: Long): Boolean = packageName != null && !interacted && layoutScrollWindowId == null &&
        !resumed && !covered && now - startedAt <= 3_000L

    /** An independently confirmed ad cross can appear later; it still belongs to the original cold launch. */
    fun allowAdClose(now: Long, windowMs: Long): Boolean = pending(now, windowMs) && !resumed && !covered &&
        !interacted && layoutScrollWindowId == null

    /** A layout-only scroll report can retain a short native-button check in its original window. */
    fun retainAfterLayoutScroll(now: Long, windowId: Int): Boolean {
        if (packageName == null || resumed || interacted || covered || windowId < 0 ||
            now - startedAt !in 0L..EARLY_LAYOUT_MS ||
            layoutScrollWindowId?.let { it != windowId } == true) return false
        layoutScrollWindowId = windowId
        return true
    }

    fun onUserInteraction() { if (packageName != null) { interacted = true; knownControlsOnly = false } }

    /** A restored feed can scroll by itself; only reserved splash IDs may remain after that event. */
    fun restrictToKnownControls() { if (packageName != null) { interacted = true; knownControlsOnly = true } }

    fun observeTarget() {
        targetSeen = true
    }

    // 启动事件可能先于活动窗口更新到达，此时旧应用仍在前台，不能立即丢掉新应用的检测。
    fun awaitingTarget(now: Long): Boolean = packageName != null && !targetSeen && now - startedAt <= 15_000L

    private companion object {
        const val EARLY_LAYOUT_MS = 2_000L
    }
}
