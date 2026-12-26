package com.adsbanner.clean.ui

import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.OneShotPreDrawListener
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.adsbanner.clean.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.Shapeable
import java.lang.ref.WeakReference

/** Native alert content in a transparent stage, so its container can reach an external anchor. */
internal class OriginDialog private constructor(
    private val activity: AppCompatActivity,
    source: View?,
    private val material: MaterialAlertDialogBuilder
) : AlertDialog(material.context, R.style.ThemeOverlay_AdsBanner_OriginDialog) {
    private val origin = WeakReference(source)
    private val originDescription = source?.contentDescription?.toString()
    private val originBounds = Rect().also { source?.getGlobalVisibleRect(it) }
    private lateinit var stage: FrameLayout
    private lateinit var panel: ViewGroup
    private lateinit var anchor: View
    private lateinit var scrim: View
    private var work: PageTransitionWork? = null
    private var returnMotion: PopupReturnMotion? = null
    private var entering = true
    private var closing = false
    private var finished = false
    private var actionTaken = false
    private var backPreview = false
    private var panelBackStart: Float? = null
    private var backCancelable = true
    private var imeVisible = false
    private var backTargetsIme = false
    private var predictiveBack: OnBackPressedCallback? = null
    private var dropdown = false
    private var enterAnimator: ValueAnimator? = null
    private var panelEnterGeometry: OriginReturnTransform? = null
    private var panelEnterProgress = 0f
    private var originLayoutWait: OneShotPreDrawListener? = null
    private val dropdownInsets = Rect()
    private val scrimColor get() = if (dropdown) Color.TRANSPARENT else 0x52000000
    var onClosing: (() -> Unit)? = null
    private val activityObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            backTargetsIme = false
            if (closing) finishDismiss()
            else if (backPreview || returnMotion != null) restoreBackPreview()
        }
        override fun onDestroy(owner: LifecycleOwner) = finishDismiss()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val window = checkNotNull(window)
        panel = checkNotNull(findViewById(androidx.appcompat.R.id.parentPanel))
        val parent = panel.parent as ViewGroup
        parent.removeView(panel)
        stage = object : FrameLayout(context) {
            override fun onInterceptTouchEvent(event: MotionEvent) = closing || super.onInterceptTouchEvent(event)
            override fun onTouchEvent(event: MotionEvent) = closing || super.onTouchEvent(event)

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                if (!dropdown && ::panel.isInitialized) {
                    val margins = panel.layoutParams as FrameLayout.LayoutParams
                    val available = (measuredHeight - margins.topMargin - margins.bottomMargin).coerceAtLeast(0)
                    // AlertDialog's custom panel can exceed AT_MOST when its form is tall.
                    // Give the native title/buttons a fixed safe height; its scroll content takes the remainder.
                    if (panel.measuredHeight > available) {
                        panel.measure(View.MeasureSpec.makeMeasureSpec(panel.measuredWidth, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.EXACTLY))
                    }
                }
            }
            override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                super.onLayout(changed, left, top, right, bottom)
                if (!dropdown && ::panel.isInitialized) {
                    val margins = panel.layoutParams as FrameLayout.LayoutParams
                    // FrameLayout's CENTER shifts by the full difference between margins.
                    // Center inside the safe rectangle instead, especially when IME makes them unequal.
                    val y = margins.topMargin +
                        (height - margins.topMargin - margins.bottomMargin - panel.measuredHeight).coerceAtLeast(0) / 2
                    panel.layout(panel.left, y, panel.right, y + panel.measuredHeight)
                }
            }
        }.apply {
            id = R.id.motion_dialog_stage
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        scrim = View(context).apply {
            setBackgroundColor(scrimColor)
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        stage.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        panel.background = if (dropdown) ContextCompat.getDrawable(context, R.drawable.bg_popup) else material.background
        panel.clipToOutline = true
        panel.isClickable = true
        stage.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        // Geometry marker only: entry buttons are never copied into the dialog window.
        anchor = View(context).apply {
            visibility = View.INVISIBLE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        stage.addView(anchor, FrameLayout.LayoutParams(1, 1))
        parent.addView(stage, ViewGroup.LayoutParams(-1, -1))
        stage.setOnClickListener { cancel() }
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setWindowAnimations(0)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        ViewCompat.setOnApplyWindowInsetsListener(stage) { _, insets ->
            imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (imeVisible && backPreview && !closing) restoreBackPreview()
            val bars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val bottom = maxOf(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            if (dropdown) {
                val gap = dp(12)
                dropdownInsets.set(bars.left + gap, bars.top + gap, bars.right + gap, bottom + gap)
                positionDropdown()
                return@setOnApplyWindowInsetsListener insets
            }
            val params = panel.layoutParams as FrameLayout.LayoutParams
            val gap = dp(24)
            if (params.leftMargin != bars.left + gap || params.topMargin != bars.top + gap ||
                params.rightMargin != bars.right + gap || params.bottomMargin != bottom + gap) {
                panel.layoutParams = params.apply {
                    leftMargin = bars.left + gap
                    topMargin = bars.top + gap
                    rightMargin = bars.right + gap
                    bottomMargin = bottom + gap
                }
            }
            insets
        }
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        stage.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (dropdown) {
                positionDropdown()
                return@addOnLayoutChangeListener
            }
            val params = panel.layoutParams as FrameLayout.LayoutParams
            val width = (right - left - params.leftMargin - params.rightMargin).coerceAtMost(dp(560))
            if (width > 0 && panel.layoutParams.width != width) {
                panel.layoutParams = (panel.layoutParams as FrameLayout.LayoutParams).apply { this.width = width }
            }
        }
        work = PageTransitionWork(panel, entering = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // ComponentDialog bridges these callbacks to the dialog window's native
            // OnBackAnimationCallback. Only Android supplies gesture progress.
            predictiveBack = object : OnBackPressedCallback(backCancelable) {
                override fun handleOnBackStarted(backEvent: BackEventCompat) {
                    backTargetsIme = imeVisible ||
                        ViewCompat.getRootWindowInsets(stage)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    if (backTargetsIme) return
                    if (closing || finished || !animationsEnabled()) return
                    if (entering && panelEnterGeometry != null) {
                        backPreview = true
                        panelBackStart = panelEnterProgress
                        enterAnimator?.cancel()
                        work?.beginPreview()
                        return
                    }
                    if (entering || panel.width == 0 || panel.height == 0) return
                    val destination = if (placeAnchor()) Rect(originBounds) else panelOriginBounds()
                    backPreview = true
                    work?.beginPreview()
                    returnMotion = (returnMotion ?: PopupReturnMotion(panel, scrim, destination,
                        ::finishDismiss, originCornerRadius())).also { it.preview() }
                }

                override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                    if (!backPreview || closing) return
                    panelBackStart?.let {
                        applyPanelEnter(it * (1f - backEvent.progress.coerceIn(0f, 1f)))
                        return
                    }
                    returnMotion?.seek(backEvent.progress)
                }

                override fun handleOnBackCancelled() {
                    backTargetsIme = false
                    if (!backPreview || closing) return
                    backPreview = false
                    if (panelBackStart != null) {
                        panelBackStart = null
                        work?.endPreview()
                        if (animationsEnabled()) animatePanelEnter(1f) else finishPanelEnter()
                    } else if (!animationsEnabled()) restoreBackPreview()
                    else returnMotion?.settleBack {
                        if (!closing && !backPreview) restoreBackPreview()
                    }
                }

                override fun handleOnBackPressed() {
                    // Insets can arrive after Android has selected this callback.
                    if (backTargetsIme || imeVisible ||
                        ViewCompat.getRootWindowInsets(stage)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                        backTargetsIme = false
                        window?.let { WindowInsetsControllerCompat(it, stage).hide(WindowInsetsCompat.Type.ime()) }
                        return
                    }
                    cancel()
                }
            }.also { onBackPressedDispatcher.addCallback(this, it) }
        }
        activity.lifecycle.addObserver(activityObserver)
        stage.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                stage.viewTreeObserver.removeOnPreDrawListener(this)
                if (finished) return true
                if (closing) { finishDismiss(); return false }
                if (!animationsEnabled()) {
                    entering = false
                    scrim.alpha = 1f
                    work?.completeImmediately()
                } else startPanelEnter()
                return true
            }
        })
    }

    override fun show() {
        validOrigin()?.let(Motion::resetPressFeedback)
        super.show()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun setCancelable(flag: Boolean) {
        super.setCancelable(flag)
        backCancelable = flag
        predictiveBack?.isEnabled = flag
    }

    override fun setCanceledOnTouchOutside(cancel: Boolean) {
        super.setCanceledOnTouchOutside(cancel)
        if (cancel) setCancelable(true)
    }

    fun whenReady(key: Any, task: () -> Unit) {
        if (!closing && !finished) work?.submit(key, task) ?: task()
    }

    fun loadingHost(): View = panel

    private fun validOrigin(): View? = origin.get()?.takeIf {
        it.isAttachedToWindow && it.isShown && it.contentDescription?.toString() == originDescription
    }

    /** Keep a compact menu next to its button, flipping above it when space is limited. */
    @SuppressLint("RtlHardcoded") // Bounds and margins are physical screen coordinates.
    private fun positionDropdown() {
        val source = validOrigin() ?: return
        if (stage.width == 0 || stage.height == 0 || closing) return
        val bounds = Rect()
        if (!source.getGlobalVisibleRect(bounds)) return
        val location = IntArray(2)
        stage.getLocationOnScreen(location)
        bounds.offset(-location[0], -location[1])
        val availableWidth = stage.width - dropdownInsets.left - dropdownInsets.right
        if (availableWidth <= 0) return
        val width = source.width.coerceAtLeast(dp(200)).coerceAtMost(dp(320)).coerceAtMost(availableWidth)
        val below = (stage.height - dropdownInsets.bottom - bounds.bottom - dp(4)).coerceAtLeast(0)
        val above = (bounds.top - dropdownInsets.top - dp(4)).coerceAtLeast(0)
        val availableHeight = maxOf(below, above)
        if (availableHeight == 0) return
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(availableHeight, View.MeasureSpec.AT_MOST))
        val height = panel.measuredHeight.coerceAtMost(availableHeight)
        val left = (if (source.layoutDirection == View.LAYOUT_DIRECTION_RTL) bounds.right - width else bounds.left)
            .coerceIn(dropdownInsets.left, stage.width - dropdownInsets.right - width)
        val top = if (height <= below) bounds.bottom + dp(4) else bounds.top - dp(4) - height
        val params = panel.layoutParams as FrameLayout.LayoutParams
        if (params.width != width || params.height != height || params.leftMargin != left || params.topMargin != top) {
            panel.layoutParams = params.apply {
                gravity = Gravity.TOP or Gravity.LEFT
                this.width = width
                this.height = height
                leftMargin = left
                topMargin = top
                rightMargin = stage.width - left - width
                bottomMargin = stage.height - top - height
            }
        }
    }

    private fun placeAnchor(): Boolean {
        val source = validOrigin()
        if (source != null) {
            if (closing) clearOriginFeedback(source) else Motion.resetPressFeedback(source)
            source.getGlobalVisibleRect(originBounds)
            val location = IntArray(2)
            source.getLocationOnScreen(location)
            if (dropdown && source is MaterialButton && !originBounds.intersect(
                    location[0], location[1] + source.insetTop,
                    location[0] + source.width, location[1] + source.height - source.insetBottom)) {
                originBounds.setEmpty()
            }
        }
        if (originBounds.isEmpty) return false
        val destination = originBounds
        val location = IntArray(2)
        stage.getLocationOnScreen(location)
        anchor.layoutParams = FrameLayout.LayoutParams(destination.width(), destination.height()).apply {
            gravity = Gravity.TOP or Gravity.LEFT // Screen coordinates, independent of layout direction.
            leftMargin = destination.left - location[0]
            topMargin = destination.top - location[1]
        }
        // Immediate geometry is needed for transition capture; no per-frame layout changes.
        anchor.measure(View.MeasureSpec.makeMeasureSpec(destination.width(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(destination.height(), View.MeasureSpec.EXACTLY))
        anchor.layout(destination.left - location[0], destination.top - location[1],
            destination.right - location[0], destination.bottom - location[1])
        return true
    }

    private fun startPanelEnter() {
        work?.beginEnter()
        // Only borrow the entry's bounds. Animate the popup itself; never draw its button.
        val hasOrigin = placeAnchor()
        val bounds = if (hasOrigin) Rect(originBounds) else panelOriginBounds()
        panelEnterGeometry = OriginReturnTransform(panel, bounds, if (hasOrigin) originCornerRadius()
            else context.resources.getDimension(R.dimen.corner_dialog))
        applyPanelEnter(0f)
        animatePanelEnter(1f)
    }

    private fun panelOriginBounds(): Rect {
        val location = IntArray(2).also(panel::getLocationOnScreen)
        val width = (panel.width * 0.9f).toInt().coerceAtLeast(1)
        val height = minOf(dp(96), (panel.height * 0.25f).toInt()).coerceAtLeast(1)
        val left = location[0] + (panel.width - width) / 2
        val top = location[1] + (panel.height - height) / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun applyPanelEnter(progress: Float) {
        panelEnterProgress = progress
        panelEnterGeometry?.apply(1f - progress)
        panel.alpha = motionFraction(0f, 0.18f, progress)
        scrim.alpha = progress
    }

    private fun animatePanelEnter(destination: Float) {
        enterAnimator = ValueAnimator.ofFloat(panelEnterProgress, destination).apply {
            duration = (300L * kotlin.math.abs(destination - panelEnterProgress)).toLong().coerceAtLeast(70L)
            interpolator = if (destination == 1f) PathInterpolator(0.2f, 0f, 0f, 1f)
                else PathInterpolator(0.3f, 0f, 0.6f, 1f)
            addUpdateListener {
                applyPanelEnter(it.animatedValue as Float)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    enterAnimator = null
                    if (finished || backPreview) return
                    if (closing) {
                        if (destination == 0f) finishDismiss()
                    } else {
                        finishPanelEnter()
                    }
                }
            })
            start()
        }
    }

    private fun finishPanelEnter() {
        panelEnterGeometry?.apply(0f)
        panelEnterGeometry?.restore()
        panelEnterGeometry = null
        panelBackStart = null
        panel.alpha = 1f
        scrim.alpha = 1f
        entering = false
        restoreOrigin()
        work?.endEnter()
    }

    override fun dismiss() {
        if (closing || finished) return
        closing = true
        backPreview = false
        panelBackStart = null
        onClosing?.invoke()
        work?.beginReturn()
        if (!::stage.isInitialized || !isShowing || activity.isFinishing || activity.isDestroyed ||
            !animationsEnabled() || !stage.isAttachedToWindow) {
            finishDismiss()
            return
        }
        if (entering && panelEnterGeometry != null) {
            enterAnimator?.cancel()
            animatePanelEnter(0f)
            return
        }
        if (entering) {
            // An immediate back cancels the unfinished opening without flashing its final frame.
            finishDismiss()
        } else if (panel.width > 0 && panel.height > 0) {
            // A quick back continues from the visible opening pose rather than snapping shut.
            entering = false
            enterAnimator?.cancel()
            enterAnimator = null
            val source = validOrigin()
            val layoutPending = source != null && generateSequence(source) { it.parent as? View }.any { it.isLayoutRequested }
            if (returnMotion == null && source != null && layoutPending) {
                originLayoutWait = source.doOnPreDraw {
                    originLayoutWait = null
                    if (!finished && closing) startRetraction()
                }
            } else startRetraction()
        } else finishDismiss()
    }

    private fun startRetraction() {
        val destination = if (placeAnchor()) Rect(originBounds) else panelOriginBounds()
        val motion = returnMotion ?: PopupReturnMotion(panel, scrim, destination, ::finishDismiss,
            originCornerRadius())
        returnMotion = motion
        motion.start()
    }

    private fun restoreOrigin() {
        validOrigin()?.let {
            clearOriginFeedback(it)
        }
    }

    private fun originCornerRadius(): Float {
        val source = validOrigin()
        return (source as? Shapeable)?.shapeAppearanceModel?.topLeftCornerSize?.getCornerSize(
            RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()))
            ?: context.resources.getDimension(R.dimen.corner_card)
    }

    private fun clearOriginFeedback(view: View) {
        // Let the initiating click ripple run while opening, then settle it before revealing
        // the source again. A return transform must never replay the opening click.
        Motion.resetPressFeedback(view)
        view.isPressed = false
        view.jumpDrawablesToCurrentState()
    }

    private fun restoreBackPreview() {
        backPreview = false
        if (panelBackStart != null) finishPanelEnter()
        returnMotion?.restore()
        returnMotion = null
        work?.endPreview()
    }

    private fun finishDismiss() {
        if (finished) return
        finished = true
        originLayoutWait?.removeListener()
        originLayoutWait = null
        enterAnimator?.cancel()
        enterAnimator = null
        panelEnterGeometry = null
        returnMotion?.cancel()
        returnMotion = null
        if (!closing) { closing = true; onClosing?.invoke() }
        work?.close()
        restoreOrigin()
        activity.lifecycle.removeObserver(activityObserver)
        super.dismiss()
    }

    fun dismissImmediately() = finishDismiss()

    private fun animationsEnabled() = ValueAnimator.areAnimatorsEnabled() &&
        android.provider.Settings.Global.getFloat(activity.contentResolver,
            android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0f
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    class Builder(activity: AppCompatActivity, source: View?) {
        private val dialog = OriginDialog(activity, source, MaterialAlertDialogBuilder(activity))
        fun asDropdown() = apply { dialog.dropdown = true }
        fun setTitle(title: CharSequence) = apply { dialog.setTitle(title) }
        fun setMessage(message: CharSequence) = apply { dialog.setMessage(message) }
        fun setView(view: View) = apply { dialog.setView(view) }
        private fun button(which: Int, text: String, listener: DialogInterface.OnClickListener?) = apply {
            dialog.setButton(which, text) { target, id ->
                if (!dialog.actionTaken && !dialog.closing) {
                    dialog.actionTaken = true
                    listener?.onClick(target, id)
                }
            }
        }
        fun setPositiveButton(text: String, listener: DialogInterface.OnClickListener?) = button(BUTTON_POSITIVE, text, listener)
        fun setNegativeButton(text: String, listener: DialogInterface.OnClickListener?) = button(BUTTON_NEGATIVE, text, listener)
        fun setNeutralButton(text: String, listener: DialogInterface.OnClickListener?) = button(BUTTON_NEUTRAL, text, listener)
        fun create() = dialog
        fun show() = dialog.apply { show() }
    }
}
