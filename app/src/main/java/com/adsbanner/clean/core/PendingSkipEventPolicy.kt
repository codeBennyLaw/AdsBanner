package com.adsbanner.clean.core

/** Limit event-driven skip confirmation to the target app and actual window-list changes. */
internal object PendingSkipEventPolicy {
    fun shouldVerify(pendingPackage: String, eventPackage: String?, windowsChanged: Boolean): Boolean =
        windowsChanged || eventPackage == pendingPackage
}
