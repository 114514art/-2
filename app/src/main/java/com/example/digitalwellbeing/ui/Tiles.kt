package com.example.digitalwellbeing.ui

import android.content.Context
import android.graphics.Color
import androidx.annotation.AttrRes
import com.google.android.material.color.MaterialColors
import java.util.concurrent.TimeUnit

/**
 * 主题配色与文案工具。
 *
 * 所有应用卡片统一使用主题的表面容器色，不再按应用区分颜色；
 * 颜色一律从当前主题（含动态取色）里取，深浅色自动适配。
 */
object Tiles {

    /** 取当前主题里的某个颜色角色 */
    fun themeColor(context: Context, @AttrRes attr: Int): Int =
        MaterialColors.getColor(context, attr, Color.GRAY)

    fun themeColor(context: Context, @AttrRes attr: Int, fallback: Int): Int =
        MaterialColors.getColor(context, attr, fallback)

    /** 卡片上的时长文案：1小时23分钟 / 23分钟 / 不到1分钟 */
    fun formatDuration(millis: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(millis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
        return when {
            hours > 0 -> "${hours}小时${minutes}分钟"
            minutes > 0 -> "${minutes}分钟"
            else -> "不到1分钟"
        }
    }

    /** 总时长文案：0 小时时只显示分钟，避免出现"0小时13分钟" */
    fun formatTotal(millis: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(millis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
        return if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes}分钟"
    }
}
