package com.example.digitalwellbeing.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * "隐私排除名单"本地存储。
 *
 * 设计原则（跟 BlockConfigStore 一样，必须保持透明——但透明的粒度是"数量"而不是"名单"）：
 * 名单里的 App 具体使用了多久，不会出现在共享数据里；
 * "存在被排除的项目、一共几个"这件事本身，会原样包含在共享数据里传给查看方——
 * 查看方看不到这些 App 是谁、用了多久，但看得到"今天有 N 个应用被排除在统计之外"。
 * 不允许做成让查看方连"存在排除"这件事都不知道的版本，那样就是让对方误以为
 * 自己看到的是完整数据、却没有办法发现真相，属于主动误导，不在"隐私"的范畴内。
 */
object PrivacyExcludeStore {

    private const val PREFS_NAME = "privacy_exclude"
    private const val KEY_EXCLUDED_PACKAGES = "excluded_packages"

    fun read(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet()) ?: emptySet()
    }

    fun write(context: Context, excludedPackages: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_EXCLUDED_PACKAGES, excludedPackages).apply()
    }

    fun isExcluded(context: Context, packageName: String): Boolean {
        return read(context).contains(packageName)
    }

    /** 把排除名单序列化成 JSON 数组，供 /usage 接口原样透出给查看方 */
    fun toJsonArray(excludedPackages: Set<String>): JSONArray {
        val arr = JSONArray()
        excludedPackages.forEach { arr.put(it) }
        return arr
    }
}
