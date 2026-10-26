package com.example.digitalwellbeing.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import androidx.core.content.ContextCompat
import com.example.digitalwellbeing.R
import java.util.concurrent.TimeUnit

/**
 * Win10 磁贴的统一样式工具。
 *
 * Windows 10 磁贴的视觉规则很简单，但必须严格遵守才像：
 * 1. 直角——cornerRadius 恒为 0，不能有任何圆角
 * 2. 纯色——单色填充，不用渐变、不用阴影
 * 3. 按压时整块磁贴泛白（对应 Win10 点击磁贴时的反色效果），所以统一用 RippleDrawable
 *
 * 磁贴颜色按包名做稳定哈希，从 colors.xml 的 tile_* 色板里挑，同一个 App 每次进来
 * 颜色不变，不同 App 之间又能靠颜色区分。
 */
object Win10Tiles {

    /** Windows 10 强调色板，顺序固定，改顺序会让已有磁贴换色 */
    private fun palette(context: Context): IntArray = intArrayOf(
        ContextCompat.getColor(context, R.color.tile_blue),
        ContextCompat.getColor(context, R.color.tile_teal),
        ContextCompat.getColor(context, R.color.tile_green),
        ContextCompat.getColor(context, R.color.tile_orange),
        ContextCompat.getColor(context, R.color.tile_purple),
        ContextCompat.getColor(context, R.color.tile_steel),
        ContextCompat.getColor(context, R.color.tile_plum),
        ContextCompat.getColor(context, R.color.tile_magenta),
        ContextCompat.getColor(context, R.color.tile_deepblue),
        ContextCompat.getColor(context, R.color.tile_crimson)
    )

    /** 按 key（一般是包名）稳定取一个磁贴颜色 */
    fun colorForKey(context: Context, key: String): Int {
        val colors = palette(context)
        var hash = 0
        for (ch in key) {
            hash = hash * 31 + ch.code
        }
        // 取绝对值时不能直接用 Math.abs，Int.MIN_VALUE 会溢出成负数
        return colors[(hash and Int.MAX_VALUE) % colors.size]
    }

    /** 实心彩色磁贴（带按压反色） */
    fun filledTile(context: Context, color: Int): RippleDrawable {
        return tileDrawable(context, color, bordered = false)
    }

    /** 未激活磁贴：深灰底 + 1dp 描边 */
    fun outlineTile(context: Context): RippleDrawable {
        return tileDrawable(
            context,
            ContextCompat.getColor(context, R.color.tile_off),
            bordered = true
        )
    }

    private fun tileDrawable(context: Context, color: Int, bordered: Boolean): RippleDrawable {
        val content = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f // Win10 磁贴没有圆角
            setColor(color)
            if (bordered) {
                setStroke(
                    context.resources.getDimensionPixelSize(R.dimen.tile_stroke),
                    ContextCompat.getColor(context, R.color.tile_stroke)
                )
            }
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(Color.WHITE)
        }
        // 按压时叠一层 25% 白，对应 Win10 磁贴的按压反馈
        return RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), content, mask)
    }

    /** 磁贴上的时长文案：1小时23分钟 / 23分钟 / 不到1分钟 */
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
