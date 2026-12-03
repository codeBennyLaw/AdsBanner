package com.adsbanner.clean.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import androidx.core.graphics.Insets
import com.adsbanner.clean.R

/** Centers content within the safe area while the page still fills the window. */
internal class PageLayout(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val maxWidth: Int
    private var pagePadding = Insets.of(paddingLeft, paddingTop, paddingRight, paddingBottom)

    init {
        val attributes = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.maxWidth))
        maxWidth = attributes.getDimensionPixelSize(0, Int.MAX_VALUE)
        attributes.recycle()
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
    private val minWidth: Int
    private val columnGap: Int
    private val stackedGap: Int
    private var horizontal: Boolean? = null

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
        attributes.recycle()
        orientation = VERTICAL
        isBaselineAligned = false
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
