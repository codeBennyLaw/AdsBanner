package com.adsbanner.clean.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.animation.ValueAnimator
import android.view.animation.PathInterpolator
import androidx.core.graphics.Insets
import androidx.core.view.isGone
import com.adsbanner.clean.R

/** Centers content within the safe area while the page still fills the window. */
internal class PageLayout(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var maxWidth: Int
    private val maxWidthResource: Int
    private var pagePadding = Insets.of(paddingLeft, paddingTop, paddingRight, paddingBottom)

    init {
        val attributes = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.maxWidth))
        maxWidth = attributes.getDimensionPixelSize(0, Int.MAX_VALUE)
        maxWidthResource = attributes.getResourceId(0, 0)
        attributes.recycle()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (maxWidthResource != 0) maxWidth = resources.getDimensionPixelSize(maxWidthResource)
        requestLayout()
    }

    fun setPagePadding(left: Int, top: Int, right: Int, bottom: Int) {
        val padding = Insets.of(left, top, right, bottom)
        if (pagePadding == padding) return
        pagePadding = padding
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = (MeasureSpec.getSize(widthMeasureSpec) - pagePadding.left - pagePadding.right)
            .coerceAtLeast(0)
        val extra = (available - maxWidth).coerceAtLeast(0)
        val left = pagePadding.left + extra / 2
        val right = pagePadding.right + extra - extra / 2
        if (paddingLeft != left || paddingRight != right ||
            paddingTop != pagePadding.top || paddingBottom != pagePadding.bottom) {
            super.setPadding(left, pagePadding.top, right, pagePadding.bottom)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** The two sections keep their reading order when stacked in a narrow window. */
internal class PageColumns(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var minWidth: Int = 0
    private var columnGap: Int = 0
    private val stackedGap: Int
    private val minWidthResource: Int
    private val columnGapResource: Int
    private var horizontal: Boolean? = null
    private var laidOutHorizontal: Boolean? = null
    private var laidOutWidth = 0
    private val reflowInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    init {
        val attributes = context.obtainStyledAttributes(attrs, R.styleable.PageColumns)
        minWidth = attributes.getDimensionPixelSize(
            R.styleable.PageColumns_columnsMinWidth,
            resources.getDimensionPixelSize(R.dimen.page_columns_min_width)
        )
        columnGap = attributes.getDimensionPixelSize(
            R.styleable.PageColumns_columnsGap,
            resources.getDimensionPixelSize(R.dimen.page_column_gap)
        )
        stackedGap = attributes.getDimensionPixelSize(R.styleable.PageColumns_stackedGap, -1)
        minWidthResource = attributes.getResourceId(R.styleable.PageColumns_columnsMinWidth,
            if (attributes.hasValue(R.styleable.PageColumns_columnsMinWidth)) 0 else R.dimen.page_columns_min_width)
        columnGapResource = attributes.getResourceId(R.styleable.PageColumns_columnsGap,
            if (attributes.hasValue(R.styleable.PageColumns_columnsGap)) 0 else R.dimen.page_column_gap)
        attributes.recycle()
        orientation = VERTICAL
        isBaselineAligned = false
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (minWidthResource != 0) minWidth = resources.getDimensionPixelSize(minWidthResource)
        if (columnGapResource != 0) columnGap = resources.getDimensionPixelSize(columnGapResource)
        // Reapply margins even when only the resource qualifier changed.
        horizontal = null
        requestLayout()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val reflow = laidOutHorizontal != null &&
            (laidOutHorizontal != horizontal || laidOutWidth != right - left) &&
            isShown && ValueAnimator.areAnimatorsEnabled()
        val positions = if (reflow) (0 until childCount).map { index ->
            val child = getChildAt(index)
            floatArrayOf(child.x, child.y, child.width * child.scaleX)
        } else emptyList()
        if (reflow || !ValueAnimator.areAnimatorsEnabled()) resetMotion()
        super.onLayout(changed, left, top, right, bottom)
        laidOutHorizontal = horizontal
        laidOutWidth = right - left
        if (!reflow) return
        for (index in positions.indices) {
            val child = getChildAt(index)
            if (child.isGone || child.width == 0) continue
            val previous = positions[index]
            child.pivotX = 0f
            child.pivotY = 0f
            child.translationX = previous[0] - child.left
            child.translationY = previous[1] - child.top
            child.scaleX = previous[2] / child.width
            child.animate().translationX(0f).translationY(0f).scaleX(1f)
                .setDuration(280L).setInterpolator(reflowInterpolator).start()
        }
    }

    private fun resetMotion() {
        for (index in 0 until childCount) {
            getChildAt(index).apply {
                animate().cancel()
                translationX = 0f
                translationY = 0f
                scaleX = 1f
            }
        }
    }

    override fun onDetachedFromWindow() {
        resetMotion()
        laidOutHorizontal = null
        laidOutWidth = 0
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        // Give text room to grow before fitting two columns in the same width.
        val requiredWidth = minWidth * resources.configuration.fontScale.coerceAtLeast(1f)
        val sideBySide = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            available >= requiredWidth
        if (horizontal != sideBySide) {
            horizontal = sideBySide
            orientation = if (sideBySide) HORIZONTAL else VERTICAL
            for (index in 0 until childCount) {
                val params = getChildAt(index).layoutParams as LayoutParams
                params.width = if (sideBySide) 0 else LayoutParams.MATCH_PARENT
                params.weight = if (sideBySide) 1f else 0f
                params.marginStart = if (sideBySide && index > 0) columnGap else 0
                if (stackedGap >= 0 && index > 0) params.topMargin = if (sideBySide) 0 else stackedGap
                params.resolveLayoutDirection(layoutDirection)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
