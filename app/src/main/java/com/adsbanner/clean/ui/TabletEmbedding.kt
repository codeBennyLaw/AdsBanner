package com.adsbanner.clean.ui

import android.content.ComponentName
import android.content.Context
import android.app.Activity
import androidx.window.embedding.ActivityEmbeddingController
import androidx.window.embedding.SplitController
import androidx.window.embedding.EmbeddingAspectRatio
import androidx.window.embedding.EmbeddingAnimationParams
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitPairFilter
import androidx.window.embedding.SplitPairRule
import androidx.window.embedding.SplitRule

object TabletEmbedding {
    private var registeredMinWidth: Int? = null

    fun isEmbedded(activity: Activity): Boolean =
        ActivityEmbeddingController.getInstance(activity).isActivityEmbedded(activity)

    fun willSplit(activity: Activity): Boolean {
        register(activity)
        return isEmbedded(activity) ||
        (TabletLayout.isLandscapeTablet(activity) && SplitController.getInstance(activity).splitSupportStatus ==
            SplitController.SplitSupportStatus.SPLIT_AVAILABLE)
    }

    fun register(context: Context) {
        val minWidth = TabletLayout.minimumSplitWidth(context.resources.configuration.fontScale)
        if (registeredMinWidth == minWidth) return

        val main = ComponentName(context, MainActivity::class.java)
        val protection = ComponentName(context, ProtectionActivity::class.java)
        val stats = ComponentName(context, StatsActivity::class.java)
        val targets = ComponentName(context, TargetListActivity::class.java)
        val filters = setOf(
            SplitPairFilter(main, stats, null),
            SplitPairFilter(main, targets, null),
            SplitPairFilter(main, protection, null)
        )
        val attributes = SplitAttributes.Builder()
            .setSplitType(SplitAttributes.SplitType.ratio(TabletLayout.SPLIT_PRIMARY_RATIO))
            .setLayoutDirection(SplitAttributes.LayoutDirection.LEFT_TO_RIGHT)
            .setAnimationParams(
                EmbeddingAnimationParams.Builder()
                    .setOpenAnimation(EmbeddingAnimationParams.AnimationSpec.DEFAULT)
                    .setCloseAnimation(EmbeddingAnimationParams.AnimationSpec.DEFAULT)
                    .setChangeAnimation(EmbeddingAnimationParams.AnimationSpec.DEFAULT)
                    .build()
            )
            .build()
        val rule = SplitPairRule.Builder(filters)
            .setTag("adsbanner-main-detail")
            .setMinWidthDp(minWidth)
            .setMinSmallestWidthDp(600)
            .setMaxAspectRatioInPortrait(EmbeddingAspectRatio.ALWAYS_DISALLOW)
            .setMaxAspectRatioInLandscape(EmbeddingAspectRatio.ALWAYS_ALLOW)
            .setFinishPrimaryWithSecondary(SplitRule.FinishBehavior.NEVER)
            .setFinishSecondaryWithPrimary(SplitRule.FinishBehavior.ADJACENT)
            .setClearTop(true)
            .setDefaultSplitAttributes(attributes)
            .build()
        RuleController.getInstance(context).addRule(rule)
        registeredMinWidth = minWidth
    }
}
