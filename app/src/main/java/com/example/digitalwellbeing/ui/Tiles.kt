package com.example.digitalwellbeing.ui

import android.content.Context
import android.graphics.Color
import androidx.annotation.AttrRes
import androidx.core.graphics.ColorUtils
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import java.util.concurrent.TimeUnit

/**
 * Material You 配色工具。
 *
 * 做法：
 * 1. 每个应用按包名稳定分配一个固定色相，保证同一个 App 每次进来颜色不变；
 * 2. 分配到的色相先与当前主题主色 harmonize，再与表面色混合成柔和的色调容器，
 *    这样在动态取色开启时卡片依然跟整套主题协调，不会出现突兀的纯色块；
 * 3. 文字统一用主题的 onSurface 系颜色，不再各自写死白色。
 */
object Tiles {

    /** 固定色相，顺序固定，改顺序会让已有卡片换色 */
    private val hues = intArrayOf(
        0xFF4F6BED.toInt(), // 蓝
        0xFF00897B.toInt(), // 青绿
        0xFF7CB342.toInt(), // 绿
        0xFFF9A825.toInt(), // 琥珀
        0xFFEF6C00.toInt(), // 橙
        0xFF8E44AD.toInt(), // 紫
        0xFFD81B60.toInt(), // 玫红
        0xFF00ACC1.toInt()  // 青
    )

    /** 色调容器里表面色所占比例：越大越柔和 */
    private const val CONTAINER_BLEND = 0.72f

    /** 取当前主题里的某个颜色角色 */
    fun themeColor(context: Context, @AttrRes attr: Int): Int =
        MaterialColors.getColor(context, attr, Color.GRAY)

    fun themeColor(context: Context, @AttrRes attr: Int, fallback: Int): Int =
        MaterialColors.getColor(context, attr, fallback)

    /** 按 key（一般是包名）稳定取一个强调色，已与主题主色 harmonize */
    fun accentFor(context: Context, key: String): Int {
        val primary = themeColor(context, MaterialR.attr.colorPrimary)
        return MaterialColors.harmonize(hues[indexFor(key)], primary)
    }

    /** 卡片底色：强调色与表面色混合出的柔和色调容器 */
    fun containerFor(context: Context, key: String): Int {
        val surface = themeColor(context, MaterialR.attr.colorSurface)
        return ColorUtils.blendARGB(accentFor(context, key), surface, CONTAINER_BLEND)
    }

    private fun indexFor(key: String): Int {
        var hash = 0
        for (ch in key) {
            hash = hash * 31 + ch.code
        }
        // 取绝对值时不能直接用 Math.abs，Int.MIN_VALUE 会溢出成负数
        return (hash and Int.MAX_VALUE) % hues.size
    }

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
