package com.example.digitalwellbeing.data

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * "共享访问密码"本地存储。
 *
 * 因为共享接口（UsageHttpServer）打算通过路由器端口映射暴露到公网，
 * 必须有一层身份验证，否则任何人拿到公网 IP:端口就能读取使用数据、
 * 甚至远程下发拦截配置。
 *
 * 密码本身不明文存储，而是存"随机盐 + 加盐后的哈希"，比对时对输入的密码
 * 做同样的加盐哈希再比较，跟系统登录密码的常见做法一致。
 */
object AccessTokenStore {

    private const val PREFS_NAME = "access_token"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"

    /** 是否已经设置过访问密码 */
    fun hasToken(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(KEY_HASH)
    }

    /** 设置 / 修改访问密码 */
    fun setToken(context: Context, plainToken: String) {
        val salt = generateSalt()
        val hash = hash(plainToken, salt)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_SALT, Base64Compat.encode(salt))
            .putString(KEY_HASH, hash)
            .apply()
    }

    /** 校验传入的密码是否正确；尚未设置过密码时一律校验失败（不允许"空密码"访问） */
    fun verify(context: Context, plainToken: String?): Boolean {
        if (plainToken.isNullOrEmpty()) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saltEncoded = prefs.getString(KEY_SALT, null) ?: return false
        val storedHash = prefs.getString(KEY_HASH, null) ?: return false
        val salt = try {
            Base64Compat.decode(saltEncoded)
        } catch (e: IllegalArgumentException) {
            return false
        }
        // 用 MessageDigest.isEqual 做常量时间比较：普通字符串 == 会在第一个不同字符处返回，
        // 理论上可以通过响应耗时逐字节猜出正确密码
        return MessageDigest.isEqual(
            hash(plainToken, salt).toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8)
        )
    }

    private fun generateSalt(): ByteArray {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        return salt
    }

    private fun hash(plainToken: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val hashed = digest.digest(plainToken.toByteArray(Charsets.UTF_8))
        return Base64Compat.encode(hashed)
    }
}

/** android.util.Base64 的简单包装，避免每处都写 NO_WRAP */
private object Base64Compat {
    fun encode(bytes: ByteArray): String = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    fun decode(text: String): ByteArray = android.util.Base64.decode(text, android.util.Base64.NO_WRAP)
}
