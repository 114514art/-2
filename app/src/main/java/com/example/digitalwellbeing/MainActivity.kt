package com.example.digitalwellbeing

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.net.Uri
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.content.Intent
import com.example.digitalwellbeing.data.AccessTokenStore
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.data.RoleStore
import com.example.digitalwellbeing.data.ShareUsageOverrideStore
import com.example.digitalwellbeing.data.TotalOverrideStore
import com.example.digitalwellbeing.databinding.ActivityMainBinding
import com.example.digitalwellbeing.network.ShareForegroundService
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.service.AppBlockAccessibilityService
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: AppUsageAdapter

    // 完整的今日使用数据，用于搜索框过滤；adapter 里只放过滤后的子集
    private var allUsageItems: List<UsageDisplayItem> = emptyList()

    // 最近一次统计到的真实总时长，供"自定义总时长"切换回真实值时使用
    private var realTotalMillis: Long = 0L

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
            onTogglePrivacyExclude = { packageName -> togglePrivacyExclude(packageName) },
            onEditShareTime = { item -> showEditShareTimeDialog(item) }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applySearchFilter(s?.toString().orEmpty())
            }
        })

        binding.btnSwitchRole.setOnClickListener {
            startActivity(Intent(this, RoleSelectActivity::class.java))
            finish()
        }

        binding.tvTotalUsage.setOnClickListener {
            showEditTotalDialog()
        }

        binding.btnGrantPermission.setOnClickListener {
            UsageStatsHelper.openUsageAccessSettings(this)
        }

        binding.switchShare.setOnCheckedChangeListener { _, checked ->
            // 只在跟当前状态不一致时才触发操作，避免 updateShareStatusUi() 里
            // 程序化设置 isChecked 时又反过来触发一次这个监听，形成死循环
            if (checked != isSharing) {
                if (checked) startSharing() else stopSharing()
            }
        }

        binding.btnSetAccessPassword.setOnClickListener {
            showSetPasswordDialog()
        }

        binding.btnIgnoreBatteryOptimization.setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        binding.btnGrantAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        scheduleHourlyWorker()
        updateShareStatusUi()
        updateAccessPasswordUi()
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
        MaterialAlertDialogBuilder(this)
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

    /** 开启局域网共享：启动前台服务 + 常驻通知，明确告知用户正在共享 */
    private fun startSharing() {
        if (!AccessTokenStore.hasToken(this)) {
            binding.tvShareStatus.text = "请先设置访问密码，再开启共享"
            showSetPasswordDialog()
            updateShareStatusUi() // isSharing 仍是 false，把开关状态复位，避免显示成"已开"但实际没开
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
        binding.switchShare.isChecked = isSharing
        if (isSharing) {
            val ip = ShareForegroundService.getLocalIpAddress() ?: "获取失败"
            binding.tvShareStatus.text = "局域网共享：已开启（地址 $ip:${UsageHttpServer.DEFAULT_PORT}）"
        } else {
            binding.tvShareStatus.text = "局域网共享：未开启"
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

    /**
     * 指定对方看到的使用时长。本机列表仍显示真实时长。
     * 例如真实用了 1 小时，填 0 小时 10 分钟后，查看方只会看到 10 分钟。
     */
    private fun showEditShareTimeDialog(item: UsageDisplayItem) {
        val padding = (16 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val existing = item.shareOverrideMillis ?: item.usageMillis
        val existingHours = TimeUnit.MILLISECONDS.toHours(existing)
        val existingMinutes = TimeUnit.MILLISECONDS.toMinutes(existing) % 60

        val etHours = EditText(this).apply {
            hint = "小时"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(existingHours.toString())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = padding / 2
            }
        }
        val etMinutes = EditText(this).apply {
            hint = "分钟"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(existingMinutes.toString())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        container.addView(etHours)
        container.addView(etMinutes)

        MaterialAlertDialogBuilder(this)
            .setTitle("指定对方看到的时长")
            .setMessage("「${item.appLabel}」本机真实时长不会变。对方刷新后只会看到你填的时间。")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                val hours = etHours.text.toString().trim().toLongOrNull() ?: 0L
                val minutes = etMinutes.text.toString().trim().toLongOrNull() ?: 0L
                if (hours < 0 || minutes < 0 || minutes > 59) {
                    Toast.makeText(this, "分钟请填 0–59", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val millis = TimeUnit.HOURS.toMillis(hours) + TimeUnit.MINUTES.toMillis(minutes)
                ShareUsageOverrideStore.set(this, item.packageName, millis)
                loadTodayUsage()
            }
            .setNeutralButton("恢复真实时长") { _, _ ->
                ShareUsageOverrideStore.clear(this, item.packageName)
                loadTodayUsage()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 按应用名或包名过滤列表；空关键字时显示全部 */
    private fun applySearchFilter(query: String) {
        val keyword = query.trim().lowercase()
        val filtered = if (keyword.isEmpty()) {
            allUsageItems
        } else {
            allUsageItems.filter {
                it.appLabel.lowercase().contains(keyword) || it.packageName.lowercase().contains(keyword)
            }
        }
        adapter.updateData(filtered)
    }

    /**
     * 自定义主页上显示的"今日总时长"。只改显示数字，不影响各应用的真实统计；
     * 「恢复真实时长」可取消自定义。
     */
    private fun showEditTotalDialog() {
        val padding = (16 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val existing = TotalOverrideStore.get(this)
        val existingHours = existing?.let { TimeUnit.MILLISECONDS.toHours(it) } ?: 0L
        val existingMinutes = existing?.let { TimeUnit.MILLISECONDS.toMinutes(it) % 60 } ?: 0L

        val etHours = EditText(this).apply {
            hint = "小时"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(existingHours.toString())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = padding / 2
            }
        }
        val etMinutes = EditText(this).apply {
            hint = "分钟"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(existingMinutes.toString())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        container.addView(etHours)
        container.addView(etMinutes)

        MaterialAlertDialogBuilder(this)
            .setTitle("自定义今日总时长")
            .setMessage("只修改主页上显示的总时长数字，各应用的真实统计不受影响。")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                val hours = etHours.text.toString().trim().toLongOrNull() ?: 0L
                val minutes = etMinutes.text.toString().trim().toLongOrNull() ?: 0L
                if (hours < 0 || minutes < 0 || minutes > 59) {
                    Toast.makeText(this, "分钟请填 0–59", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                TotalOverrideStore.set(this, TimeUnit.HOURS.toMillis(hours) + TimeUnit.MINUTES.toMillis(minutes))
                updateDisplayedTotal()
            }
            .setNeutralButton("恢复真实时长") { _, _ ->
                TotalOverrideStore.clear(this)
                updateDisplayedTotal()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 根据自定义值/真实统计刷新主页大数字 */
    private fun updateDisplayedTotal() {
        val shown = TotalOverrideStore.get(this) ?: realTotalMillis
        val hours = TimeUnit.MILLISECONDS.toHours(shown)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(shown) % 60
        binding.tvTotalUsage.text = if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes}分钟"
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
                val overrides = ShareUsageOverrideStore.read(this@MainActivity)
                val list = usageMap.entries
                    .sortedByDescending { it.value }
                    .map { (pkg, millis) ->
                        UsageDisplayItem(
                            packageName = pkg,
                            appLabel = UsageStatsHelper.getAppLabel(this@MainActivity, pkg),
                            usageMillis = millis,
                            iconDrawable = UsageStatsHelper.getAppIcon(this@MainActivity, pkg),
                            isPrivacyExcluded = pkg in excludedPackages,
                            shareOverrideMillis = overrides[pkg]
                        )
                    }
                val total = usageMap.values.sum()
                allUsageItems = list
                realTotalMillis = total
                list to total
            }

            applySearchFilter(binding.etSearch.text?.toString().orEmpty())
            updateDisplayedTotal()
        }
    }
}
