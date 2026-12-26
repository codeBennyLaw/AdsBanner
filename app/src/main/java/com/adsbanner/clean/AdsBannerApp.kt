package com.adsbanner.clean

import android.app.Application
import com.adsbanner.clean.core.Prefs
import com.adsbanner.clean.core.StatsStore
import com.adsbanner.clean.core.ProtectionStore
import com.adsbanner.clean.update.ReleaseUpdates

class AdsBannerApp : Application() {

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.adsbanner.clean.ui.TabletEmbedding.register(this)
    }

    override fun onCreate() {
        super.onCreate()
        com.adsbanner.clean.ui.TabletEmbedding.register(this)
        Prefs.init(this)
        StatsStore.init(this)
        ProtectionStore.init(this)
        ReleaseUpdates.init(this)
    }
}
