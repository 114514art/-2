package com.example.digitalwellbeing.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.util.Base64
import com.example.digitalwellbeing.UsageStatsHelper
import com.example.digitalwellbeing.data.AccessTokenStore
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.data.ShareVisibleTimeStore
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Calendar

/**
 * 提供"今日应用使用数据"查询接口的轻量 HTTP 服务。
 * 只在用户手动开启共享时启动，关闭共享或退出 App 即停止。
 *
 * 访问方式：http://<主机>:<PORT>/usage
 *
 * 安全说明：这个服务如果只在局域网内使用，"同一 WiFi"本身构成一层天然的访问限制；
 * 但如果通过路由器端口映射暴露到公网，任何人拿到公网 IP:端口都能直接访问，
 * 所以这里额外加了一层访问密码校验（见 checkAuth），密码由用户在 App 内自己设置
 * （AccessTokenStore），每个请求都需要携带 Header：X-Auth-Token。
 * 没设置过密码时，服务直接拒绝所有请求，不允许"裸奔"。
 */
class UsageHttpServer(private val context: Context, port: Int = DEFAULT_PORT) : NanoHTTPD(port) {

    companion object {
        const val DEFAULT_PORT = 8848
        const val AUTH_HEADER = "x-auth-token" // NanoHTTPD 的 header key 统一是小写
        private const val ICON_SIZE = 96 // 传输用的图标边长（像素），控制体积
    }

    override fun serve(session: IHTTPSession): Response {
        if (!checkAuth(session)) {
            return newFixedLengthResponse(
                Response.Status.UNAUTHORIZED, "text/plain; charset=utf-8", "密码错误或未设置访问密码"
            )
        }
        return when (session.uri) {
            "/usage" -> serveUsageJson()
            "/block-config" -> when (session.method) {
                Method.GET -> serveBlockConfigJson()
                Method.POST -> handleBlockConfigUpdate(session)
                else -> newFixedLengthResponse(
                    Response.Status.METHOD_NOT_ALLOWED, "text/plain", "Method Not Allowed"
                )
            }
            else -> newFixedLengthResponse(
                Response.Status.NOT_FOUND, "text/plain", "Not Found"
            )
        }
    }

    /** 校验请求头里的 X-Auth-Token 是否匹配本机设置的访问密码 */
    private fun checkAuth(session: IHTTPSession): Boolean {
        val token = session.headers[AUTH_HEADER]
        return AccessTokenStore.verify(context, token)
    }

    /** 查看方（家长端）读取当前限制配置，用于展示"目前已设置了哪些限制" */
    private fun serveBlockConfigJson(): Response {
        val config = BlockConfigStore.read(context)
        return jsonResponse(BlockConfigStore.toJson(config))
    }

    /**
     * 家长端下发新的限制配置。请求体格式：
     * { "blockedPackages": ["com.tencent.mm", "com.tencent.tmgp.sgame"], "dailyLimitMinutes": 120 }
     *
     * 身份校验统一在 serve() 里的 checkAuth 完成，走到这里说明密码已经验证通过。
     */
    private fun handleBlockConfigUpdate(session: IHTTPSession): Response {
        return try {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val body = files["postData"] ?: "{}"
            val json = JSONObject(body)
            val (packages, limit) = BlockConfigStore.fromJson(json)
            BlockConfigStore.write(context, packages, limit)

            val result = JSONObject()
            result.put("ok", true)
            jsonResponse(result)
        } catch (e: Exception) {
            val result = JSONObject()
            result.put("ok", false)
            result.put("error", e.message ?: "解析失败")
            newFixedLengthResponse(
                Response.Status.BAD_REQUEST, "application/json; charset=utf-8", result.toString()
            )
        }
    }

    private fun serveUsageJson(): Response {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()

        val json = JSONObject()

        if (!UsageStatsHelper.hasUsageAccess(context)) {
            json.put("granted", false)
            json.put("apps", JSONArray())
            json.put("totalMillis", 0L)
            return jsonResponse(json)
        }

        // 可见时间段：只统计落在这个窗口内、且不晚于当前时间的使用时长，
        // 窗口之外即便已经发生了使用，也不会出现在共享数据里。
        val window = ShareVisibleTimeStore.read(context)
        val windowStartMillis = startOfDay + window.startMinuteOfDay * 60_000L
        val windowEndMillis = startOfDay + window.endMinuteOfDay * 60_000L
        val queryStart = if (window.enabled) maxOf(startOfDay, windowStartMillis) else startOfDay
        val queryEnd = if (window.enabled) minOf(now, windowEndMillis) else now

        // 透明公开：这个限制本身必须让查看方看得到，不做成悄悄裁剪数据的版本
        json.put("visibleTimeWindowEnabled", window.enabled)
        json.put("visibleStartMinute", window.startMinuteOfDay)
        json.put("visibleEndMinute", window.endMinuteOfDay)

        val usageMap = if (queryEnd > queryStart) {
            UsageStatsHelper.queryUsageMillis(context, queryStart, queryEnd)
        } else {
            emptyMap() // 当前时间还没进入可见时间段，或今天的可见时间段已经过去
        }
        val excludedPackages = com.example.digitalwellbeing.data.PrivacyExcludeStore.read(context)
        val appsArray = JSONArray()
        var total = 0L

        usageMap.entries
            .filter { it.key !in excludedPackages } // 隐私排除名单里的 App，具体时长不上报
            .sortedByDescending { it.value }
            .forEach { (pkg, millis) ->
                val appJson = JSONObject()
                appJson.put("packageName", pkg)
                appJson.put("appLabel", UsageStatsHelper.getAppLabel(context, pkg))
                appJson.put("usageMillis", millis)

                val iconBase64 = encodeIconBase64(pkg)
                if (iconBase64 != null) {
                    appJson.put("icon", iconBase64)
                }

                appsArray.put(appJson)
                total += millis
            }

        json.put("granted", true)
        json.put("apps", appsArray)
        json.put("totalMillis", total)
        json.put("deviceTime", now)

        // 透明公开：\"今天有几个 App 被排除了\"必须让查看方看得到，但具体是哪几个不再透出。
        val excludedCount = excludedPackages.count { it in usageMap }
        json.put("privacyExcludedCount", excludedCount)

        return jsonResponse(json)
    }

    /** 把应用图标缩小并编码成 base64 PNG，方便通过 JSON 传输给对方设备 */
    private fun encodeIconBase64(packageName: String): String? {
        val drawable = UsageStatsHelper.getAppIcon(context, packageName) ?: return null
        return try {
            val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
                Bitmap.createScaledBitmap(drawable.bitmap, ICON_SIZE, ICON_SIZE, true)
            } else {
                val bmp = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
                drawable.draw(canvas)
                bmp
            }
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 80, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    private fun jsonResponse(json: JSONObject): Response {
        val response = newFixedLengthResponse(
            Response.Status.OK, "application/json; charset=utf-8", json.toString()
        )
        // 允许简单的跨域访问，方便调试
        response.addHeader("Access-Control-Allow-Origin", "*")
        return response
    }
}
