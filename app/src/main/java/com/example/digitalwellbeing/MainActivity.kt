package com.example.digitalwellbeing

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.content.Intent
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.databinding.ActivityMainBinding
import com.example.digitalwellbeing.network.ShareForegroundService
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.service.AppBlockAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: AppUsageAdapter

    // 本地缓存的共享状态，仅用于点击按钮时立即响应 UI；
    // 每次 onResume 都会用 ShareForegroundService.isRunning 的真实状态校正一次，
    // 避免 Activity 重建（旋转屏幕/从后台恢复）后本地状态跟服务实际状态不一致
    private var isSharing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = AppUsageAdapter(emptyList())
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.btnGrantPermission.setOnClickListener {
            UsageStatsHelper.openUsageAccessSettings(this)
        }

        binding.btnToggleShare.setOnClickListener {
            if (isSharing) stopSharing() else startSharing()
        }

        binding.btnViewOthers.setOnClickListener {
            startActivity(Intent(this, ViewerActivity::class.java))
        }

        binding.btnGrantAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnIgnoreBatteryOptimization.setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        binding.btnRegeneratePin.setOnClickListener {
            BlockConfigStore.regeneratePin(this)
            updateBlockStatusUi()
        }

        scheduleHourlyWorker()
        updateShareStatusUi()
    }

    override fun onResume() {
        super.onResume()
        val granted = UsageStatsHelper.hasUsageAccess(this)
        binding.layoutPermissionHint.visibility = if (granted) android.view.View.GONE else android.view.View.VISIBLE

        // 用服务的真实运行状态校正本地缓存的开关状态
        isSharing = ShareForegroundService.isRunning

        if (granted) {
            loadTodayUsage()
        }
        updateShareStatusUi()
        updateBlockStatusUi()
        updateBatteryOptimizationUi()
    }

    /** 展示当前家长下发的限制配置，以及无障碍服务是否已开启，方便孩子这边核对 */
    private fun updateBlockStatusUi() {
        val config = BlockConfigStore.read(this)
        val settingsEnabled = isAccessibilityServiceEnabled()
        val actuallyConnected = AppBlockAccessibilityService.isConnected

        val parts = mutableListOf<String>()
        parts.add(
            when {
                actuallyConnected -> "无障碍权限：已开启（服务运行中）"
                settingsEnabled -> "无障碍权限：设置里显示已开，但服务未连接，请去无障碍设置里关闭再重新打开一次"
                else -> "无障碍权限：未开启"
            }
        )
        if (config.blockedPackages.isNotEmpty()) {
            parts.add("限制应用：${config.blockedPackages.size} 个")
        }
        if (config.dailyLimitMinutes > 0) {
            parts.add("每日时长上限：${config.dailyLimitMinutes} 分钟")
        }
        if (config.blockedPackages.isEmpty() && config.dailyLimitMinutes <= 0) {
            parts.add("暂无限制设置")
        }
        binding.tvBlockStatus.text = "应用限制：" + parts.joinToString("　")
        binding.tvPairingPin.text = "配对 PIN：${BlockConfigStore.getPairingPin(this)}（对方需要这个才能修改限制规则）"
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "$packageName/${AppBlockAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(enabledServices) }
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    /**
     * 部分厂商系统（尤其国产 ROM）会在电量优化策略下，把后台的无障碍服务/前台服务进程杀掉，
     * 导致"共享开启中"但限制功能实际不生效。引导用户把本应用加入电池优化白名单，
     * 提高限制功能长期在后台运行的稳定性。
     *
     * 注意：这个跳转会弹出系统级授权对话框，只能由用户手动确认，代码无法静默授予。
     */
    private fun requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) return

        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }

    private fun updateBatteryOptimizationUi() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            binding.btnIgnoreBatteryOptimization.visibility = android.view.View.GONE
            return
        }
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoring = powerManager.isIgnoringBatteryOptimizations(packageName)
        binding.btnIgnoreBatteryOptimization.text = if (ignoring) {
            "已加入电池优化白名单（限制功能更稳定）"
        } else {
            "加入电池优化白名单（避免限制功能被系统杀后台）"
        }
        binding.btnIgnoreBatteryOptimization.isEnabled = !ignoring
    }

    /** 开启局域网共享：启动前台服务 + 常驻通知，明确告知用户正在共享 */
    private fun startSharing() {
        ShareForegroundService.start(this)
        isSharing = true
        updateShareStatusUi()
    }

    /** 关闭共享：停止服务，通知随之消失 */
    private fun stopSharing() {
        ShareForegroundService.stop(this)
        isSharing = false
        updateShareStatusUi()
    }

    private fun updateShareStatusUi() {
        if (isSharing) {
            val ip = ShareForegroundService.getLocalIpAddress() ?: "获取失败"
            binding.tvShareStatus.text = "局域网共享：已开启（地址 $ip:${UsageHttpServer.DEFAULT_PORT}）"
            binding.btnToggleShare.text = "关闭共享"
        } else {
            binding.tvShareStatus.text = "局域网共享：未开启"
            binding.btnToggleShare.text = "开启共享给对方查看"
        }
    }

    /** 注册每小时执行一次的后台统计任务（应用存活期间由系统按需触发） */
    private fun scheduleHourlyWorker() {
        val request = PeriodicWorkRequestBuilder<UsageWorker>(1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            UsageWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /** 直接从系统 API 读取"今天"的实时使用数据并展示（不依赖 Worker 是否已跑过） */
    private fun loadTodayUsage() {
        lifecycleScope.launch {
            val (items, totalMillis) = withContext(Dispatchers.IO) {
                val cal = Calendar.getInstance()
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val startOfDay = cal.timeInMillis
                val now = System.currentTimeMillis()

                val usageMap = UsageStatsHelper.queryUsageMillis(this@MainActivity, startOfDay, now)
                val list = usageMap.entries
                    .sortedByDescending { it.value }
                    .map { (pkg, millis) ->
                        UsageDisplayItem(
                            packageName = pkg,
                            appLabel = UsageStatsHelper.getAppLabel(this@MainActivity, pkg),
                            usageMillis = millis,
                            iconDrawable = UsageStatsHelper.getAppIcon(this@MainActivity, pkg)
                        )
                    }
                val total = usageMap.values.sum()
                list to total
            }

            adapter.updateData(items)

            val hours = TimeUnit.MILLISECONDS.toHours(totalMillis)
            val minutes = TimeUnit.MILLISECONDS.toMinutes(totalMillis) % 60
            binding.tvTotalUsage.text = if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes}分钟"
        }
    }
}
