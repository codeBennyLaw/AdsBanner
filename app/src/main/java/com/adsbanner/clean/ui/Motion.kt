package com.adsbanner.clean.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.transition.Transition
import android.transition.TransitionListenerAdapter
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.TransitionManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.adsbanner.clean.R
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback

/** Shared motion tokens. Android's animator scale is the reduced-motion contract. */
object Motion {
    private const val ENTER_MS = 240L
    private const val PAGE_ENTER_MS = 320L
    private const val PAGE_RETURN_MS = RetractionVisuals.DURATION_MS
    private const val EXTRA_CARD_TRANSITION = "com.adsbanner.clean.CARD_TRANSITION"
    private const val EXTRA_ORIGIN_COLOR = "com.adsbanner.clean.ORIGIN_COLOR"
    private const val EXTRA_PANE_STACK = "com.adsbanner.clean.PANE_STACK"
    fun prepareHome(activity: Activity) {
        bindPressFeedback(activity.findViewById(R.id.cardStats))
        bindPressFeedback(activity.findViewById(R.id.cardTargets))
        bindPressFeedback(activity.findViewById(R.id.cardProtection))
        prepareChildSources(activity)
    }

    internal fun prepareChildSources(activity: Activity) {
        activity.setExitSharedElementCallback(if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            LegacyPageOrigin.callback(activity) else MaterialContainerTransformSharedElementCallback())
        activity.window.apply {
            sharedElementsUseOverlay = false
            exitTransition = null
            reenterTransition = null
        }
    }

    fun openPage(activity: Activity, source: View, destination: Class<out Activity>) {
        openPage(activity, source, Intent(activity, destination))
    }

    internal fun openPage(activity: Activity, source: View, intent: Intent) {
        resetPressFeedback(source)
        intent.putExtra(EXTRA_CARD_TRANSITION, true)
        (source as? com.google.android.material.card.MaterialCardView)?.let {
            intent.putExtra(EXTRA_ORIGIN_COLOR, it.cardBackgroundColor.getColorForState(it.drawableState,
                it.cardBackgroundColor.defaultColor))
        }
        if (TabletEmbedding.willSplit(activity)) {
            val nested = TabletEmbedding.isEmbedded(activity) && activity !is MainActivity
            intent.putExtra(EXTRA_PANE_STACK, nested)
            if (nested && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val enabled = pageAnimationsEnabled(activity)
                activity.startActivity(intent, ActivityOptions.makeCustomAnimation(activity,
                    if (enabled) R.anim.pane_enter else 0,
                    if (enabled) R.anim.pane_push_back else 0).toBundle())
            } else activity.startActivity(intent)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            PageOriginMotion.open(activity, source, intent)
            return
        }
        val options = ActivityOptions.makeSceneTransitionAnimation(
            activity, LegacyPageOrigin.begin(activity, source), source.transitionName
        )
        activity.startActivity(intent, options.toBundle())
    }

    /** Keep Android in charge of predictive-back gestures on supported API levels. */
    fun preparePage(activity: AppCompatActivity, name: String, sourceColor: Int, restored: Boolean = false) {
        if (TabletEmbedding.isEmbedded(activity)) {
            if (activity.intent.getBooleanExtra(EXTRA_PANE_STACK, false)) {
                preparePaneStack(activity)
            }
            activity.findViewById<View>(R.id.btnBack).setOnClickListener { finishTabletPage(activity) }
            if (PredictiveBackPolicy.useLegacyAppBackCallback()) {
                activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() = finishTabletPage(activity)
                })
            }
            return
        }
        val content = activity.findViewById<View>(android.R.id.content)
        content.transitionName = name
        val background = ContextCompat.getColor(activity, R.color.bg)
        val origin = activity.intent.getIntExtra(EXTRA_ORIGIN_COLOR, ContextCompat.getColor(activity, sourceColor))
        val enabled = pageAnimationsEnabled(activity)
        val work = PageTransitionWork(content,
            enabled && !restored && activity.intent.getBooleanExtra(EXTRA_CARD_TRANSITION, false))
        content.setTag(R.id.motion_page_work, work)
        val originMotion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            PageOriginMotion(activity, work, origin, { pageAnimationsEnabled(activity) }, restored)
        } else null
        fun transform(entering: Boolean) = MaterialContainerTransform().apply {
            addTarget(android.R.id.content)
            duration = if (!enabled) 0L else if (entering) PAGE_ENTER_MS else PAGE_RETURN_MS
            fadeMode = if (entering) MaterialContainerTransform.FADE_MODE_CROSS else MaterialContainerTransform.FADE_MODE_OUT
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            fadeProgressThresholds = if (entering) MaterialContainerTransform.ProgressThresholds(0.05f, 0.4f)
                else MaterialContainerTransform.ProgressThresholds(RetractionVisuals.CONTENT_FADE_START, RetractionVisuals.CONTENT_FADE_END)
            scaleMaskProgressThresholds = MaterialContainerTransform.ProgressThresholds(0f, 1f)
            shapeMaskProgressThresholds = MaterialContainerTransform.ProgressThresholds(0f, 1f)
            containerColor = if (entering) background else Color.TRANSPARENT
            startContainerColor = if (entering) origin else background
            endContainerColor = if (entering) background else Color.TRANSPARENT
            scrimColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
            activity.window.apply {
                sharedElementsUseOverlay = false
                sharedElementEnterTransition = transform(true).apply {
                    addListener(object : TransitionListenerAdapter() {
                        override fun onTransitionStart(transition: Transition) = work.beginEnter()
                        override fun onTransitionEnd(transition: Transition) = work.endEnter()
                        override fun onTransitionCancel(transition: Transition) = work.endEnter()
                    })
                }
                sharedElementReturnTransition = transform(false)
                enterTransition = null
                returnTransition = null
            }
            activity.postponeEnterTransition()
            content.doOnPreDraw { activity.startPostponedEnterTransition() }
        }
        var returning = false
        val frozenLists = mutableListOf<RecyclerView>()
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) originMotion?.stop()
                work.completeImmediately()
            }
            override fun onDestroy(owner: LifecycleOwner) {
                work.close()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) originMotion?.close()
                frozenLists.forEach { it.suppressLayout(false) }
                content.setTag(R.id.motion_page_work, null)
            }
        })
        fun returnToOrigin() {
            if (returning || activity.isFinishing) return
            returning = true
            val animated = pageAnimationsEnabled(activity)
            work.beginReturn()
            if (content is ViewGroup && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) TransitionManager.endTransitions(content)
                content.descendants.filterIsInstance<RecyclerView>().forEach {
                    (it.parent as? ViewGroup)?.let(TransitionManager::endTransitions)
                    it.stopScroll()
                    it.itemAnimator?.endAnimations()
                    it.suppressLayout(true)
                    frozenLists.add(it)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                originMotion?.returnToOrigin()
            } else {
                if (!animated) activity.window.sharedElementReturnTransition?.duration = 0L
                activity.finishAfterTransition()
            }
        }
        activity.findViewById<View>(R.id.btnBack).setOnClickListener { returnToOrigin() }
        if (PredictiveBackPolicy.useLegacyAppBackCallback()) {
            activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = returnToOrigin()
            })
        }
    }

    fun bindPressFeedback(view: View) = PressFeedback.bind(view)
    fun resetPressFeedback(view: View) = PressFeedback.reset(view)

    private fun finishTabletPage(activity: Activity) {
        activity.finish()
    }

    private fun preparePaneStack(activity: Activity) {
        val enabled = pageAnimationsEnabled(activity)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                if (enabled) R.anim.pane_enter else 0, if (enabled) R.anim.pane_push_back else 0)
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                if (enabled) R.anim.pane_reveal else 0, if (enabled) R.anim.pane_exit else 0)
        } else {
            activity.window.setWindowAnimations(if (enabled) R.style.Animation_AdsBanner_Pane else 0)
        }
    }

    internal fun whenPageReady(activity: Activity, key: Any, task: () -> Unit) {
        val work = activity.findViewById<View>(android.R.id.content).getTag(R.id.motion_page_work) as? PageTransitionWork
        if (work == null) task() else work.submit(key, task)
    }

    fun pageEnterComplete(activity: Activity) {
        (activity.findViewById<View>(android.R.id.content).getTag(R.id.motion_page_work) as? PageTransitionWork)?.completeEnter()
    }

    private fun pageAnimationsEnabled(activity: Activity): Boolean =
        ValueAnimator.areAnimatorsEnabled() && Settings.Global.getFloat(
            activity.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f
        ) > 0f

    fun enter(view: View) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.translationY = 0f
            return
        }
        view.alpha = 0f
        view.translationY = 12f
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(ENTER_MS)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    fun switchViews(show: View, hide: View, forward: Boolean) {
        val parent = show.parent as ViewGroup
        val motion = parent.getTag(R.id.motion_view_switch) as? ViewSwitchMotion
            ?: ViewSwitchMotion(parent).also { parent.setTag(R.id.motion_view_switch, it) }
        motion.switch(show, hide, forward, ValueAnimator.areAnimatorsEnabled() &&
            Settings.Global.getFloat(parent.context.contentResolver,
                Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0f)
    }
}
