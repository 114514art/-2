package com.example.digitalwellbeing

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.net.Uri
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.content.Intent
import com.example.digitalwellbeing.data.AccessTokenStore
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.data.ShareVisibleTimeStore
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

        adapter = AppUsageAdapter(
            emptyList(),
            onTogglePrivacyExclude = { packageName -> togglePrivacyExclude(packageName) }
        )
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

        binding.btnSetAccessPassword.setOnClickListener {
            showSetPasswordDialog()
        }

        binding.btnSetVisibleTime.setOnClickListener {
            showVisibleTimeDialog()
        }

        scheduleHourlyWorker()
        updateShareStatusUi()
        updateAccessPasswordUi()
        updateVisibleTimeUi()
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
        updateAccessPasswordUi()
        updateVisibleTimeUi()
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

    /**
     * 设置 / 修改共享访问密码。
     *
     * 这个密码用于校验局域网/公网访问共享接口的请求，必须先设置才允许开启共享——
     * 强制这个顺序是为了避免用户忘记设置密码就把接口暴露出去。
     */
    private fun showSetPasswordDialog() {
        val input = EditText(this).apply {
            hint = "设置一个访问密码"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(if (AccessTokenStore.hasToken(this)) "修改访问密码" else "设置访问密码")
            .setMessage("查看方连接时需要输入这个密码，尤其是通过公网访问时，请务必设置一个不容易被猜到的密码。")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val value = input.text.toString().trim()
                if (value.length < 6) {
                    binding.tvAccessPasswordStatus.text = "密码至少 6 位，未保存"
                    return@setPositiveButton
                }
                AccessTokenStore.setToken(this, value)
                updateAccessPasswordUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateAccessPasswordUi() {
        val hasToken = AccessTokenStore.hasToken(this)
        binding.tvAccessPasswordStatus.text = if (hasToken) {
            "访问密码：已设置"
        } else {
            "访问密码：未设置（开启共享前必须先设置，否则任何人都能访问）"
        }
        binding.btnSetAccessPassword.text = if (hasToken) "修改访问密码" else "设置访问密码"
    }

    /**
     * 设置"对方可见的时间段"。
     *
     * 开启后，查看方只能看到落在这个时间段内产生的使用数据，段外的使用（哪怕已经
     * 发生）也不会被对方看到。这个设置本身对查看方是透明的——对方能看到"设置了
     * 几点到几点"，不会做成对方以为看到的是全天数据、实际却被悄悄裁剪的版本。
     */
    private fun showVisibleTimeDialog() {
        val current = ShareVisibleTimeStore.read(this)
        var startMinute = current.startMinuteOfDay
        var endMinute = current.endMinuteOfDay

        val checkBox = android.widget.CheckBox(this).apply {
            text = "开启可见时间段限制"
            isChecked = current.enabled
        }
        val btnStart = android.widget.Button(this).apply {
            text = "开始时间：${ShareVisibleTimeStore.formatMinute(startMinute)}"
        }
        val btnEnd = android.widget.Button(this).apply {
            text = "结束时间：${ShareVisibleTimeStore.formatMinute(endMinute)}"
        }
        btnStart.setOnClickListener {
            android.app.TimePickerDialog(
                this,
                { _, hour, minute ->
                    startMinute = hour * 60 + minute
                    btnStart.text = "开始时间：${ShareVisibleTimeStore.formatMinute(startMinute)}"
                },
                startMinute / 60, startMinute % 60, true
            ).show()
        }
        btnEnd.setOnClickListener {
            android.app.TimePickerDialog(
                this,
                { _, hour, minute ->
                    endMinute = hour * 60 + minute
                    btnEnd.text = "结束时间：${ShareVisibleTimeStore.formatMinute(endMinute)}"
                },
                endMinute / 60, endMinute % 60, true
            ).show()
        }

        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, 0)
            addView(checkBox)
            addView(btnStart)
            addView(btnEnd)
        }

        AlertDialog.Builder(this)
            .setTitle("设置对方可见的时间段")
            .setMessage("开启后，查看方只能看到这个时间段内的使用数据；这个设置本身对查看方可见，不会做成偷偷裁剪数据的版本。")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                if (checkBox.isChecked && endMinute <= startMinute) {
                    binding.tvVisibleTimeStatus.text = "结束时间必须晚于开始时间，未保存"
                    return@setPositiveButton
                }
                ShareVisibleTimeStore.write(this, checkBox.isChecked, startMinute, endMinute)
                updateVisibleTimeUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateVisibleTimeUi() {
        val window = ShareVisibleTimeStore.read(this)
        binding.tvVisibleTimeStatus.text = if (window.enabled) {
            "对方可见时间段：${ShareVisibleTimeStore.formatMinute(window.startMinuteOfDay)} - " +
                "${ShareVisibleTimeStore.formatMinute(window.endMinuteOfDay)}（其余时间不可见）"
        } else {
            "对方可见时间段：全天（未限制）"
        }
        binding.btnSetVisibleTime.text = if (window.enabled) "修改可见时间段" else "设置可见时间段"
    }

    /** 开启局域网共享：启动前台服务 + 常驻通知，明确告知用户正在共享 */
    private fun startSharing() {
        if (!AccessTokenStore.hasToken(this)) {
            binding.tvShareStatus.text = "请先设置访问密码，再开启共享"
            showSetPasswordDialog()
            return
        }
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

    /**
     * 切换某个 App 是否在"隐私排除名单"里。
     * 名单里的 App，具体使用时长不会出现在共享数据中；
     * 但共享数据里会原样带上"排除了哪些 App"，对方始终能看到，不做成藏起来的版本。
     */
    private fun togglePrivacyExclude(packageName: String) {
        val current = com.example.digitalwellbeing.data.PrivacyExcludeStore.read(this).toMutableSet()
        if (packageName in current) current.remove(packageName) else current.add(packageName)
        com.example.digitalwellbeing.data.PrivacyExcludeStore.write(this, current)
        loadTodayUsage()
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
                val excludedPackages = com.example.digitalwellbeing.data.PrivacyExcludeStore.read(this@MainActivity)
                val list = usageMap.entries
                    .sortedByDescending { it.value }
                    .map { (pkg, millis) ->
                        UsageDisplayItem(
                            packageName = pkg,
                            appLabel = UsageStatsHelper.getAppLabel(this@MainActivity, pkg),
                            usageMillis = millis,
                            iconDrawable = UsageStatsHelper.getAppIcon(this@MainActivity, pkg),
                            isPrivacyExcluded = pkg in excludedPackages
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
