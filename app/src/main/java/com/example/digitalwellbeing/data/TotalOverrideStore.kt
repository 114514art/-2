package com.example.digitalwellbeing.data

import android.content.Context

/** 受控方主页上显示的"今日总时长"自定义值；null 表示显示真实统计 */
object TotalOverrideStore {
    private const val PREFS = "total_override"
    private const val KEY_MILLIS = "display_millis"

    fun set(context: Context, millis: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_MILLIS, millis).apply()
    }

    fun get(context: Context): Long? {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_MILLIS, -1L)
        return if (value >= 0) value else null
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_MILLIS).apply()
    }
}
