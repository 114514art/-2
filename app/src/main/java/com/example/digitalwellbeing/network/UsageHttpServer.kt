package com.example.digitalwellbeing.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.util.Base64
import com.example.digitalwellbeing.UsageStatsHelper
import com.example.digitalwellbeing.data.BlockConfigStore
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Calendar

/**
 * 局域网内提供"今日应用使用数据"查询接口的轻量 HTTP 服务。
 * 只在用户手动开启共享时启动，关闭共享或退出 App 即停止。
 *
 * 访问方式：http://<本机局域网IP>:<PORT>/usage
 */
class UsageHttpServer(private val context: Context, port: Int = DEFAULT_PORT) : NanoHTTPD(port) {

    companion object {
        const val DEFAULT_PORT = 8848
        private const val ICON_SIZE = 96 // 传输用的图标边长（像素），控制体积
    }

    override fun serve(session: IHTTPSession): Response {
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

    /** 查看方（家长端）读取当前限制配置，用于展示"目前已设置了哪些限制" */
    private fun serveBlockConfigJson(): Response {
        val config = BlockConfigStore.read(context)
        return jsonResponse(BlockConfigStore.toJson(config))
    }

    /**
     * 家长端下发新的限制配置。请求体格式：
     * { "pin": "1234", "blockedPackages": ["com.tencent.mm"], "dailyLimitMinutes": 120 }
     *
     * 必须携带正确的配对 PIN 才会生效，PIN 显示在被控设备的主界面上，
     * 防止同一局域网下的其他设备也能随意调用这个接口。
     */
    private fun handleBlockConfigUpdate(session: IHTTPSession): Response {
        return try {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val body = files["postData"] ?: "{}"
            val json = JSONObject(body)

            val pin = json.optString("pin", "")
            if (pin.isEmpty() || pin != BlockConfigStore.getPairingPin(context)) {
                val result = JSONObject()
                result.put("ok", false)
                result.put("error", "PIN 不正确，未授权修改")
                return newFixedLengthResponse(
                    Response.Status.FORBIDDEN, "application/json; charset=utf-8", result.toString()
                )
            }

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

        val usageMap = UsageStatsHelper.queryUsageMillis(context, startOfDay, now)
        val appsArray = JSONArray()
        var total = 0L

        usageMap.entries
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
