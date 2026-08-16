package com.example.digitalwellbeing.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 家长端下发的"限制配置"本地存储。
 *
 * 存的是：
 * - blockedPackages：禁止使用的应用包名集合
 * - dailyLimitMinutes：每天总使用时长上限（分钟），0 表示不限制总时长
 *
 * 这个配置只是"数据"，具体要不要生效、什么时候生效，
 * 由 AppBlockAccessibilityService 结合"共享是否开启"来判断，
 * 保证孩子这边始终能通过关闭共享来让限制失效——不做成偷偷摸摸拿不掉的东西。
 */
object BlockConfigStore {

    private const val PREFS_NAME = "block_config"
    private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
    private const val KEY_DAILY_LIMIT_MINUTES = "daily_limit_minutes"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val KEY_PAIRING_PIN = "pairing_pin"

    /** 获取配对 PIN，首次调用自动生成一个随机 4 位数。只有携带正确 PIN 的请求才能修改规则 */
    fun getPairingPin(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_PAIRING_PIN, null)
        if (existing != null) return existing
        return regeneratePin(context)
    }

    /** 重新生成一个新的 PIN，旧 PIN 立即失效 */
    fun regeneratePin(context: Context): String {
        val newPin = (1000 + (0..8999).random()).toString()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PAIRING_PIN, newPin).apply()
        return newPin
    }

    data class BlockConfig(
        val blockedPackages: Set<String>,
        val dailyLimitMinutes: Int,
        val updatedAt: Long
    )

    fun read(context: Context): BlockConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val packages = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        val limit = prefs.getInt(KEY_DAILY_LIMIT_MINUTES, 0)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        return BlockConfig(packages, limit, updatedAt)
    }

    fun write(context: Context, blockedPackages: Set<String>, dailyLimitMinutes: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putStringSet(KEY_BLOCKED_PACKAGES, blockedPackages)
            .putInt(KEY_DAILY_LIMIT_MINUTES, dailyLimitMinutes)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun toJson(config: BlockConfig): JSONObject {
        val json = JSONObject()
        val arr = JSONArray()
        config.blockedPackages.forEach { arr.put(it) }
        json.put("blockedPackages", arr)
        json.put("dailyLimitMinutes", config.dailyLimitMinutes)
        json.put("updatedAt", config.updatedAt)
        return json
    }

    /** 从家长端 POST 过来的 JSON body 解析出配置，格式见 UsageHttpServer 的说明 */
    fun fromJson(json: JSONObject): Pair<Set<String>, Int> {
        val arr = json.optJSONArray("blockedPackages") ?: JSONArray()
        val packages = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val pkg = arr.optString(i, "").trim()
            if (pkg.isNotEmpty()) packages.add(pkg)
        }
        val limit = json.optInt("dailyLimitMinutes", 0).coerceAtLeast(0)
        return packages to limit
    }
}
