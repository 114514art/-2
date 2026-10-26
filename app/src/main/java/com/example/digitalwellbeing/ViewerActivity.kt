package com.example.digitalwellbeing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.example.digitalwellbeing.data.ViewerConnectionStore
import com.example.digitalwellbeing.databinding.ActivityViewerBinding
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.ui.Win10Tiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerBinding
    private lateinit var adapter: AppUsageAdapter

    /** 最近一次查询成功的地址，磁贴点击时直接复用，不用再重新输入 */
    private var currentHostAndPort: String? = null

    /** 从对方设备拉到的原始使用数据（不含限制状态，限制状态渲染时单独叠加） */
    private var currentUsageItems: List<UsageDisplayItem> = emptyList()

    /** 当前限制配置的本地缓存，点磁贴时先本地改这个，再整体下发 */
    private val currentBlockedPackages: MutableSet<String> = mutableSetOf()
    private var currentDailyLimitMinutes: Int = 0

    /** 每次发起 HTTP 请求前，统一把用户输入的访问密码带上 */
    private fun HttpURLConnection.applyAuthHeader() {
        setRequestProperty(UsageHttpServer.AUTH_HEADER, binding.etAccessPassword.text.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 总时长用 Win10 强调蓝宽磁贴
        binding.tileTotal.background =
            Win10Tiles.filledTile(this, ContextCompat.getColor(this, R.color.purple_500))

        adapter = AppUsageAdapter { item -> onToggleBlockClicked(item.packageName) }
        binding.recyclerView.layoutManager = GridLayoutManager(this, 2)
        binding.recyclerView.adapter = adapter

        binding.btnSwitchRole.setOnClickListener {
            startActivity(android.content.Intent(this, RoleSelectActivity::class.java))
            finish()
        }

        // 自动填充上次记住的地址和密码，减少每次手动输入
        binding.etIpAddress.setText(ViewerConnectionStore.getHost(this))
        binding.etAccessPassword.setText(ViewerConnectionStore.getPassword(this))

        binding.btnFetch.setOnClickListener {
            val input = binding.etIpAddress.text.toString().trim()
            if (input.isEmpty()) {
                binding.tvStatus.text = "请输入对方的地址"
                return@setOnClickListener
            }
            if (binding.etAccessPassword.text.toString().isEmpty()) {
                binding.tvStatus.text = "请输入对方设置的访问密码"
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
            syncDailyLimitFromInput()
            lifecycleScope.launch {
                val ok = postBlockConfig(host)
                binding.tvBlockConfigStatus.text = if (ok) {
                    if (currentDailyLimitMinutes > 0) {
                        "已更新：每日上限 $currentDailyLimitMinutes 分钟"
                    } else {
                        "已更新：不限制每日总时长"
                    }
                } else {
                    "更新失败：请确认地址、密码正确，且对方已开启共享"
                }
            }
        }
    }

    /**
     * 把输入框里的每日上限同步到内存。
     *
     * 必须在主线程调用：EditText 只能在 UI 线程读。
     * 之前只点"更新"才读输入框，导致"填了上限但直接点磁贴限制应用"时，
     * 下发的是旧上限，输入框里的数字被静默丢掉。
     */
    private fun syncDailyLimitFromInput() {
        currentDailyLimitMinutes = binding.etDailyLimitMinutes.text.toString().trim().toIntOrNull() ?: 0
    }

    /** 点击某个应用磁贴：本地先切换限制状态，再整体下发给对方，失败则回滚 */
    private fun onToggleBlockClicked(packageName: String) {
        val host = currentHostAndPort
        if (host == null) {
            binding.tvBlockConfigStatus.text = "请先查询一次，确认能连上对方设备"
            return
        }

        syncDailyLimitFromInput()

        val willBlock = !currentBlockedPackages.contains(packageName)
        if (willBlock) currentBlockedPackages.add(packageName) else currentBlockedPackages.remove(packageName)
        renderItems() // 先本地即时刷新磁贴状态，体验更跟手

        lifecycleScope.launch {
            val ok = postBlockConfig(host)
            if (ok) {
                val label = currentUsageItems.find { it.packageName == packageName }?.appLabel ?: packageName
                binding.tvBlockConfigStatus.text = if (willBlock) "已限制：$label" else "已取消限制：$label"
            } else {
                // 下发失败，回滚本地状态
                if (willBlock) currentBlockedPackages.remove(packageName) else currentBlockedPackages.add(packageName)
                renderItems()
                binding.tvBlockConfigStatus.text = "操作失败：请确认地址、密码正确，且对方已开启共享"
            }
        }
    }

    /** 把当前 currentBlockedPackages + currentDailyLimitMinutes 整体 POST 给对方设备 */
    private suspend fun postBlockConfig(hostAndPort: String): Boolean = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val body = JSONObject().apply {
                put("blockedPackages", JSONArray(currentBlockedPackages.toList()))
                put("dailyLimitMinutes", currentDailyLimitMinutes)
            }

            val conn = URL("http://$hostAndPort/block-config").openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.applyAuthHeader()
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            conn.responseCode == 200
        } catch (e: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    /** 查询对方当前已保存的限制配置，用来在打开页面时把磁贴状态和输入框对上 */
    private suspend fun fetchBlockConfig(hostAndPort: String) = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val conn = URL("http://$hostAndPort/block-config").openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            conn.applyAuthHeader()

            if (conn.responseCode != 200) return@withContext

            val text = conn.inputStream.bufferedReader().use { it.readText() }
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
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchUsage(hostAndPort: String) {
        binding.tvStatus.text = "正在查询…"

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    val conn = URL("http://$hostAndPort/usage").openConnection() as HttpURLConnection
                    connection = conn
                    conn.connectTimeout = 5000
                    conn.readTimeout = 5000
                    conn.requestMethod = "GET"
                    conn.applyAuthHeader()

                    val responseCode = conn.responseCode
                    if (responseCode == 401) {
                        return@withContext Result.failure<JSONObject>(Exception("访问密码错误"))
                    }
                    if (responseCode != 200) {
                        return@withContext Result.failure<JSONObject>(
                            Exception("对方设备返回错误码 $responseCode")
                        )
                    }

                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    Result.success(JSONObject(text))
                } catch (e: Exception) {
                    Result.failure(e)
                } finally {
                    connection?.disconnect()
                }
            }

            result.onSuccess { json ->
                if (!json.optBoolean("granted", false)) {
                    binding.tvStatus.text = "对方尚未开启使用情况访问权限"
                    return@onSuccess
                }

                binding.tvStatus.text = ""
                currentHostAndPort = hostAndPort
                ViewerConnectionStore.save(
                    this@ViewerActivity, hostAndPort, binding.etAccessPassword.text.toString()
                )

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
                binding.tvTotalUsage.text = Win10Tiles.formatTotal(totalMillis)

                // 对方设置的"隐私排除"：具体是哪个 App、用了多久都看不到，只能看到数量。
                // 这里必须如实告诉查看方"数据不完整"，否则对方会误以为看到的是全部数据。
                val excludedCount = json.optInt("privacyExcludedCount", 0)
                if (excludedCount > 0) {
                    binding.tvPrivacyExcludedNotice.visibility = android.view.View.VISIBLE
                    binding.tvPrivacyExcludedNotice.text =
                        "对方设置了隐私排除，今天有 $excludedCount 个应用不可查看"
                } else {
                    binding.tvPrivacyExcludedNotice.visibility = android.view.View.GONE
                }

                // 拉一下对方现有的限制配置，让磁贴状态和输入框跟对方实际情况保持一致
                fetchBlockConfig(hostAndPort)
                binding.etDailyLimitMinutes.setText(
                    if (currentDailyLimitMinutes > 0) currentDailyLimitMinutes.toString() else ""
                )
                renderItems()
            }.onFailure { e ->
                binding.tvStatus.text = "查询失败：请确认地址、密码正确，且对方已开启共享（${e.message}）"
                binding.tvTotalUsage.text = "—"
                currentUsageItems = emptyList()
                renderItems()
            }
        }
    }

    /** 把 currentUsageItems 叠加上 currentBlockedPackages 的限制状态后刷新到磁贴 */
    private fun renderItems() {
        val items = currentUsageItems.map {
            it.copy(isBlocked = currentBlockedPackages.contains(it.packageName))
        }
        adapter.submit(items)
    }
}
