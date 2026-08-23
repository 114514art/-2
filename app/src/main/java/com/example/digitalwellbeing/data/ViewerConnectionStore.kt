package com.example.digitalwellbeing.data

import android.content.Context

/**
 * 查看端（比如家长手机）本地记住"上次连接的地址 + 访问密码"，
 * 打开查看页面时自动填充，不用每次手动重新输入。
 *
 * 只存在这台查看设备自己本地，不会被共享出去。
 */
object ViewerConnectionStore {

    private const val PREFS_NAME = "viewer_connection"
    private const val KEY_HOST = "host"
    private const val KEY_PASSWORD = "password"

    fun getHost(context: Context): String {
        return prefs(context).getString(KEY_HOST, "") ?: ""
    }

    fun getPassword(context: Context): String {
        return prefs(context).getString(KEY_PASSWORD, "") ?: ""
    }

    fun save(context: Context, host: String, password: String) {
        prefs(context).edit()
            .putString(KEY_HOST, host)
            .putString(KEY_PASSWORD, password)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
