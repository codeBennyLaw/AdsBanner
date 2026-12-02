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
    private val gap = resources.getDimensionPixelSize(R.dimen.page_column_gap)

    init {
        val attributes = context.obtainStyledAttributes(attrs, R.styleable.PageColumns)
        minWidth = attributes.getDimensionPixelSize(
            R.styleable.PageColumns_columnsMinWidth,
            resources.getDimensionPixelSize(R.dimen.page_columns_min_width)
        )
        attributes.recycle()
        orientation = VERTICAL
        isBaselineAligned = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val sideBySide = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            available >= minWidth
        val nextOrientation = if (sideBySide) HORIZONTAL else VERTICAL
        if (orientation != nextOrientation) {
            orientation = nextOrientation
            for (index in 0 until childCount) {
                val params = getChildAt(index).layoutParams as LayoutParams
                params.width = if (sideBySide) 0 else LayoutParams.MATCH_PARENT
                params.weight = if (sideBySide) 1f else 0f
                params.marginStart = if (sideBySide && index > 0) gap else 0
                params.resolveLayoutDirection(layoutDirection)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
