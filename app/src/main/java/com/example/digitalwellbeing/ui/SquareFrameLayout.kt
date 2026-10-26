package com.example.digitalwellbeing.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * 强制自身为正方形的容器，用来做 Win10 的中号磁贴（150×150）。
 *
 * 用固定 dp 高度的话，在平板/折叠屏上磁贴会被拉成横条，不像磁贴；
 * 这里直接按宽度反推高度，保证任何屏幕上都是正方形。
 */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        val size = measuredWidth
        setMeasuredDimension(size, size)
    }
}
