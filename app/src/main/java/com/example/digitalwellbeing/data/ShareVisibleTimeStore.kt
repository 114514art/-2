package com.example.digitalwellbeing.data

import android.content.Context

/**
 * "共享可见时间段"本地存储。
 *
 * 跟 PrivacyExcludeStore（按 App 排除）是同一类设计，只是把维度从"哪个 App"换成了
 * "哪段时间"：开启后，只有落在 [startMinuteOfDay, endMinuteOfDay) 这个时间段内的
 * 使用时长才会出现在共享数据里，时间段之外产生的使用（哪怕已经发生）不会被查看方看到。
 *
 * 跟其它隐私相关设置一样，这个限制本身必须对查看方透明——不允许做成让对方误以为
 * 自己看到的是全天数据、实际却被悄悄裁剪过的版本。所以 /usage 接口会把"是否开启了
 * 时间限制、具体是几点到几点"原样带给查看方，只是不会告诉对方"被裁掉的那部分
 * 具体用了什么 App、用了多久"。
 */
object ShareVisibleTimeStore {

    private const val PREFS_NAME = "share_visible_time"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_START_MINUTE = "start_minute"
    private const val KEY_END_MINUTE = "end_minute"

    const val MINUTES_PER_DAY = 24 * 60

    data class VisibleTimeWindow(
        val enabled: Boolean,
        val startMinuteOfDay: Int, // 0..1440，含
        val endMinuteOfDay: Int    // 0..1440，不含
    )

    /** 未设置过时，默认关闭（等价于"全天可见"，保持跟旧版本行为一致） */
    fun read(context: Context): VisibleTimeWindow {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VisibleTimeWindow(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            startMinuteOfDay = prefs.getInt(KEY_START_MINUTE, 0),
            endMinuteOfDay = prefs.getInt(KEY_END_MINUTE, MINUTES_PER_DAY)
        )
    }

    fun write(context: Context, enabled: Boolean, startMinuteOfDay: Int, endMinuteOfDay: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_START_MINUTE, startMinuteOfDay.coerceIn(0, MINUTES_PER_DAY))
            .putInt(KEY_END_MINUTE, endMinuteOfDay.coerceIn(0, MINUTES_PER_DAY))
            .apply()
    }

    /** 把分钟数格式化成 HH:mm，方便 UI 和日志复用 */
    fun formatMinute(minuteOfDay: Int): String {
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        // 显式指定 Locale.ROOT，避免阿拉伯语等区域把数字替换成当地数字
        return String.format(java.util.Locale.ROOT, "%02d:%02d", h, m)
    }
}
