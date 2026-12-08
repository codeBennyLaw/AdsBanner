package com.adsbanner.clean.core

/** Real foreground boundaries may rearm a bounded scan; content changes alone never do. */
internal class SplashResumeTracker {
    enum class Entry { NONE, LAUNCH, WAKE, RETURN, SHARE_RETURN, ACTIVITY }

    private data class ShareOrigin(val windowId: Int, val activity: String, val until: Long, var shareWindowId: Int?)

    private var packageName: String? = null
    private var activity: String? = null
    private var windowId: Int? = null
    private var screenHidden = false
    private var wakeUntil: Long? = null
    private var transientWindow = false
    private var nextWindowCheckAt = 0L
    private var scanFinished = false
    private var shareOrigin: ShareOrigin? = null

    fun clear() {
        packageName = null
        activity = null
        windowId = null
        screenHidden = false
        wakeUntil = null
        transientWindow = false
        nextWindowCheckAt = 0L
        scanFinished = false
        shareOrigin = null
    }

    fun finishScan(pkg: String) { if (pkg == packageName) scanFinished = true }

    /** A user's return within this app cannot restart a finished launch scan. */
    fun allowsScan(entry: Entry): Boolean = when (entry) {
        Entry.LAUNCH, Entry.WAKE, Entry.SHARE_RETURN -> true
        Entry.RETURN -> !scanFinished
        else -> false
    }

    fun onScreenHidden() {
        screenHidden = true
        wakeUntil = null
        nextWindowCheckAt = 0L
        shareOrigin = null
    }

    fun onScreenReady(now: Long) {
        if (screenHidden && wakeUntil == null) wakeUntil = now + 15_000L
    }

    /** A chooser or another window of this app can return to the existing activity. */
    fun onTransientWindow(pkg: String? = null, id: Int? = null) {
        if (packageName != null && (pkg == null ||
                (pkg == packageName && id != null && id >= 0 && windowId != null && id != windowId))) {
            transientWindow = true
        }
    }

    fun onShareWindow(now: Long, id: Int? = null, originWindow: Int? = windowId, originActivity: String? = activity) {
        if (originWindow == null || originWindow < 0 || originWindow == id || originActivity.isNullOrEmpty()) return
        val current = shareOrigin?.takeIf { now <= it.until }
        if (current == null) shareOrigin = ShareOrigin(originWindow, originActivity, now + 60_000L, id)
        else if (id != null) current.shareWindowId = id
    }

    fun takeWindowCheck(now: Long): Boolean {
        if ((!wakePending(now) && !transientWindow && shareOrigin?.let { now <= it.until } != true) ||
            now < nextWindowCheckAt) return false
        nextWindowCheckAt = now + 100L
        return true
    }

    fun canReconcile(pkg: String, id: Int, now: Long): Boolean = wakePending(now) ||
        (pkg == packageName && ((transientWindow && (windowId == null || windowId == id)) ||
            shareOrigin?.let { now <= it.until && it.windowId == id } == true))

    fun enter(pkg: String, declaredActivity: String?, id: Int?, now: Long): Entry {
        val changed = packageName != pkg
        val validId = id?.takeIf { it >= 0 }
        val origin = shareOrigin?.takeIf { !changed && now <= it.until }
        val shareReturn = origin != null && validId == origin.windowId && declaredActivity == origin.activity
        if (origin == null || shareReturn || (validId != null && validId != origin.windowId &&
                validId != origin.shareWindowId)) shareOrigin = null
        val result = when {
            changed -> Entry.LAUNCH
            wakePending(now) -> Entry.WAKE
            shareReturn -> Entry.SHARE_RETURN
            transientWindow -> Entry.RETURN
            declaredActivity != null && activity != null && declaredActivity != activity -> Entry.ACTIVITY
            validId != null && windowId != null && validId != windowId -> Entry.ACTIVITY
            else -> Entry.NONE
        }
        if (changed) { activity = null; windowId = null }
        if (changed || result == Entry.WAKE) scanFinished = false
        packageName = pkg
        if (declaredActivity != null) activity = declaredActivity
        if (validId != null) windowId = validId
        screenHidden = false
        wakeUntil = null
        transientWindow = false
        nextWindowCheckAt = 0L
        return result
    }

    private fun wakePending(now: Long) = screenHidden && wakeUntil?.let { now <= it } == true

    companion object {
        fun isShareActivity(activity: String): Boolean =
            activity.substringAfterLast('.').substringAfterLast('$') in setOf("ShareActivity", "SharePanelActivity")
    }
}
