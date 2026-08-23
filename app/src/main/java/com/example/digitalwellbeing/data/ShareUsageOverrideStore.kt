package com.example.digitalwellbeing.data

import android.content.Context
import org.json.JSONObject

/**
 * 共享时长覆盖：本机界面仍显示系统真实使用时长，
 * 但局域网 /usage 接口会按这里指定的毫秒数发给查看方。
 *
 * 未设置覆盖的应用，共享时仍用真实时长。
 */
object ShareUsageOverrideStore {

    private const val PREFS_NAME = "share_usage_override"
    private const val KEY_OVERRIDES = "overrides_json"

    fun read(context: Context): Map<String, Long> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_OVERRIDES, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val map = mutableMapOf<String, Long>()
            json.keys().forEach { pkg ->
                map[pkg] = json.optLong(pkg, 0L)
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun get(context: Context, packageName: String): Long? {
        return read(context)[packageName]
    }

    fun set(context: Context, packageName: String, usageMillis: Long) {
        val map = read(context).toMutableMap()
        map[packageName] = usageMillis.coerceAtLeast(0L)
        write(context, map)
    }

    fun clear(context: Context, packageName: String) {
        val map = read(context).toMutableMap()
        map.remove(packageName)
        write(context, map)
    }

    private fun write(context: Context, map: Map<String, Long>) {
        val json = JSONObject()
        map.forEach { (pkg, millis) -> json.put(pkg, millis) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_OVERRIDES, json.toString())
            .apply()
    }
}
