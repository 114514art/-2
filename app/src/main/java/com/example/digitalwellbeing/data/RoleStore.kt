package com.example.digitalwellbeing.data

import android.content.Context

/** 记录用户选择的角色：监控方（看对方）/ 受控方（本机统计） */
object RoleStore {
    private const val PREFS = "role_store"
    private const val KEY_ROLE = "role"
    const val ROLE_MONITOR = "monitor"
    const val ROLE_CONTROLLED = "controlled"

    fun save(context: Context, role: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ROLE, role).apply()
    }

    fun get(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ROLE, null)
}
