package com.example.digitalwellbeing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.digitalwellbeing.databinding.ActivityViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class ViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerBinding
    private lateinit var adapter: AppUsageAdapter

    /** 最近一次查询成功的地址，应用列表按钮点击时直接复用，不用再重新输入 */
    private var currentHostAndPort: String? = null

    /** 从对方设备拉到的原始使用数据（不含限制状态，限制状态渲染时单独叠加） */
    private var currentUsageItems: List<UsageDisplayItem> = emptyList()

    /** 当前限制配置的本地缓存，按钮点击时先本地改这个，再整体下发 */
    private val currentBlockedPackages: MutableSet<String> = mutableSetOf()
    private var currentDailyLimitMinutes: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = AppUsageAdapter(emptyList()) { packageName -> onToggleBlockClicked(packageName) }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.btnFetch.setOnClickListener {
            val input = binding.etIpAddress.text.toString().trim()
            if (input.isEmpty()) {
                binding.tvStatus.text = "请输入对方的局域网地址"
                return@setOnClickListener
            }
            fetchUsage(input)
        }

        binding.btnSendBlockConfig.setOnClickListener {
            val host = currentHostAndPort
            if (host == null) {
                binding.tvBlockConfigStatus.text = "请先查询一次，确认能连上对方设备"
                return@setOnClickListener
            }
            val limitText = binding.etDailyLimitMinutes.text.toString().trim()
            currentDailyLimitMinutes = limitText.toIntOrNull() ?: 0
            lifecycleScope.launch {
                val (ok, error) = postBlockConfig(host)
                binding.tvBlockConfigStatus.text = if (ok) {
                    if (currentDailyLimitMinutes > 0) "已更新：每日上限 $currentDailyLimitMinutes 分钟" else "已更新：不限制每日总时长"
                } else {
                    "更新失败：${error ?: "请确认对方已开启共享且在同一 WiFi"}"
                }
            }
        }
    }

    /** 点击某个应用条目的"限制/已限制"按钮：本地先切换，再整体下发给对方，失败则回滚 */
    private fun onToggleBlockClicked(packageName: String) {
        val host = currentHostAndPort
        if (host == null) {
            binding.tvBlockConfigStatus.text = "请先查询一次，确认能连上对方设备"
            return
        }

        val willBlock = !currentBlockedPackages.contains(packageName)
        if (willBlock) currentBlockedPackages.add(packageName) else currentBlockedPackages.remove(packageName)
        renderItems() // 先本地即时刷新按钮状态，体验更跟手

        lifecycleScope.launch {
            val (ok, error) = postBlockConfig(host)
            if (ok) {
                val label = currentUsageItems.find { it.packageName == packageName }?.appLabel ?: packageName
                binding.tvBlockConfigStatus.text = if (willBlock) "已限制：$label" else "已取消限制：$label"
            } else {
                // 下发失败，回滚本地状态
                if (willBlock) currentBlockedPackages.remove(packageName) else currentBlockedPackages.add(packageName)
                renderItems()
                binding.tvBlockConfigStatus.text = "操作失败：${error ?: "请确认对方已开启共享且在同一 WiFi"}"
            }
        }
    }

    /** 把当前 currentBlockedPackages + currentDailyLimitMinutes 整体 POST 给对方设备，必须带上 PIN */
    private suspend fun postBlockConfig(hostAndPort: String): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        try {
            val pin = binding.etPairingPin.text.toString().trim()
            val body = JSONObject().apply {
                put("pin", pin)
                put("blockedPackages", JSONArray(currentBlockedPackages.toList()))
                put("dailyLimitMinutes", currentDailyLimitMinutes)
            }

            val url = URL("http://$hostAndPort/block-config")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }

            if (connection.responseCode == 200) {
                true to null
            } else {
                val errorText = connection.errorStream?.bufferedReader()?.use { it.readText() }
                val message = try {
                    JSONObject(errorText ?: "{}").optString("error", "请求被拒绝")
                } catch (e: Exception) {
                    "请求被拒绝（错误码 ${connection.responseCode}）"
                }
                false to message
            }
        } catch (e: Exception) {
            false to (e.message ?: "网络错误")
        }
    }

    /** 查询对方当前已保存的限制配置，用来在打开页面时把按钮状态和已有设置对上 */
    private suspend fun fetchBlockConfig(hostAndPort: String) = withContext(Dispatchers.IO) {
        try {
            val url = URL("http://$hostAndPort/block-config")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"

            if (connection.responseCode != 200) return@withContext

            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)

            val packages = mutableSetOf<String>()
            val arr = json.optJSONArray("blockedPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i, "")
                    if (pkg.isNotEmpty()) packages.add(pkg)
                }
            }
            currentBlockedPackages.clear()
            currentBlockedPackages.addAll(packages)
            currentDailyLimitMinutes = json.optInt("dailyLimitMinutes", 0)
        } catch (e: Exception) {
            // 拿不到已有配置就当作"暂无限制"处理，不影响后续手动设置
        }
    }

    private fun fetchUsage(hostAndPort: String) {
        binding.tvStatus.text = "正在查询…"

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val url = URL("http://$hostAndPort/usage")
                    val connection = url.openConnection() as HttpURLConnection
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.requestMethod = "GET"

                    val responseCode = connection.responseCode
                    if (responseCode != 200) {
                        return@withContext Result.failure<JSONObject>(
                            Exception("对方设备返回错误码 $responseCode")
                        )
                    }

                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    Result.success(JSONObject(text))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            result.onSuccess { json ->
                if (!json.optBoolean("granted", false)) {
                    binding.tvStatus.text = "对方尚未开启使用情况访问权限"
                    return@onSuccess
                }

                binding.tvStatus.text = ""
                currentHostAndPort = hostAndPort

                val appsArray = json.optJSONArray("apps")
                val items = mutableListOf<UsageDisplayItem>()
                if (appsArray != null) {
                    for (i in 0 until appsArray.length()) {
                        val item = appsArray.getJSONObject(i)

                        var bitmap: Bitmap? = null
                        val iconBase64 = item.optString("icon", "")
                        if (iconBase64.isNotEmpty()) {
                            try {
                                val bytes = Base64.decode(iconBase64, Base64.NO_WRAP)
                                bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            } catch (e: Exception) {
                                bitmap = null
                            }
                        }

                        items.add(
                            UsageDisplayItem(
                                packageName = item.optString("packageName"),
                                appLabel = item.optString("appLabel"),
                                usageMillis = item.optLong("usageMillis"),
                                iconBitmap = bitmap
                            )
                        )
                    }
                }
                currentUsageItems = items

                val totalMillis = json.optLong("totalMillis", 0L)
                val hours = TimeUnit.MILLISECONDS.toHours(totalMillis)
                val minutes = TimeUnit.MILLISECONDS.toMinutes(totalMillis) % 60
                binding.tvTotalUsage.text = if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes}分钟"

                // 拉一下对方现有的限制配置，让按钮状态和输入框跟对方实际情况保持一致
                fetchBlockConfig(hostAndPort)
                binding.etDailyLimitMinutes.setText(
                    if (currentDailyLimitMinutes > 0) currentDailyLimitMinutes.toString() else ""
                )
                renderItems()
            }.onFailure { e ->
                binding.tvStatus.text = "查询失败：请确认双方在同一 WiFi，且对方已开启共享（${e.message}）"
                binding.tvTotalUsage.text = "—"
                currentUsageItems = emptyList()
                renderItems()
            }
        }
    }

    /** 把 currentUsageItems 叠加上 currentBlockedPackages 的限制状态后刷新到列表 */
    private fun renderItems() {
        val items = currentUsageItems.map { it.copy(isBlocked = currentBlockedPackages.contains(it.packageName)) }
        adapter.updateData(items)
    }
}
