package com.example.digitalwellbeing.ui

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.card.MaterialCardView

/**
 * 强制自身为正方形的卡片容器，用于应用网格。
 *
 * 用固定 dp 高度的话，在平板/折叠屏上卡片会被拉成横条；
 * 这里按宽度反推高度，保证任何屏幕上都是正方形。
 */
class SquareCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle
) : MaterialCardView(context, attrs, defStyleAttr) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        val size = measuredWidth
        setMeasuredDimension(size, size)
    }
}
