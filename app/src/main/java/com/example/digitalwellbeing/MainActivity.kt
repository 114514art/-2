package com.example.digitalwellbeing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.digitalwellbeing.data.AccessTokenStore
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.databinding.ActivityMainBinding
import com.example.digitalwellbeing.network.ShareForegroundService
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.service.AppBlockAccessibilityService
import com.example.digitalwellbeing.ui.Tiles
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 受控方主界面（本机使用统计）。
 *
 * 界面结构对应 Windows 10 开始菜单：顶部标题栏 + 搜索框，下面是两列磁贴。
 * 第一项是跨两列的"仪表盘"（总时长宽磁贴 + 四个快捷小磁贴），后面每个应用一块正方形磁贴。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var headerAdapter: MainHeaderAdapter
    private lateinit var adapter: AppUsageAdapter

    // 完整的今日使用数据，用于搜索框过滤；adapter 里只放过滤后的子集
    private var allUsageItems: List<UsageDisplayItem> = emptyList()

    // 最近一次统计到的真实总时长，供"自定义总时长"切换回真实值时使用
    private var realTotalMillis: Long = 0L

    // 本地缓存的共享状态，仅用于点击磁贴时立即响应 UI；
    // 每次 onResume 都会用 ShareForegroundService.isRunning 的真实状态校正一次
    private var isSharing = false

    // 下面几个是渲染磁贴所需的状态，统一由 renderHeader() 一次性提交给 headerAdapter
    private var permissionGranted = false
    private var accessibilityConnected = false
    private var batteryOptimized = false
    private var blockStatusText = "应用限制：未设置"
    private var shareStatusText = "局域网共享：未开启"
    private var totalText = "0分钟"
    private var filteredCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupTileGrid()
        setupSearch()

        binding.btnSwitchRole.setOnClickListener {
            startActivity(Intent(this, RoleSelectActivity::class.java))
            finish()
        }

        ensureNotificationPermission()
        scheduleHourlyWorker()
        renderHeader()
    }

    /** 两列磁贴网格：头部占满两列，应用磁贴各占一列 */
    private fun setupTileGrid() {
        adapter = AppUsageAdapter()
        headerAdapter = MainHeaderAdapter(
            onGrantPermission = { UsageStatsHelper.openUsageAccessSettings(this) },
            onTileClick = { tile -> onTileClicked(tile) }
        )

        val layoutManager = GridLayoutManager(this, 2).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if (position < headerAdapter.itemCount) 2 else 1
            }
        }
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.adapter = ConcatAdapter(headerAdapter, adapter)
        // 头部高度会随权限提示/状态变化而变，关掉条目动画，避免新旧两份头部同时存在时
        // 叠在应用卡片上（表现为"上方菜单压住下方应用"）
        binding.recyclerView.itemAnimator = null
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applySearchFilter(s?.toString().orEmpty())
            }
        })
    }

    override fun onResume() {
        super.onResume()
        permissionGranted = UsageStatsHelper.hasUsageAccess(this)

        // 用服务的真实运行状态校正本地缓存的开关状态
        isSharing = ShareForegroundService.isRunning

        updateBatteryOptimizationUi()
        updateBlockStatusUi()
        updateShareStatusUi()
        updateDisplayedTotal()

        // 不管权限标志怎么判，都先查一次：刚授权/刚启动时系统可能还没就绪，
        // 查到数据就说明权限其实是通的，直接按已授权渲染
        loadTodayUsage()
    }

    // ==================== 磁贴交互 ====================

    private fun onTileClicked(tile: MainHeaderAdapter.Tile) {
        when (tile) {
            MainHeaderAdapter.Tile.SHARE -> if (isSharing) stopSharing() else startSharing()
            MainHeaderAdapter.Tile.PASSWORD -> showSetPasswordDialog()
            MainHeaderAdapter.Tile.ACCESSIBILITY ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            MainHeaderAdapter.Tile.BATTERY -> requestIgnoreBatteryOptimizations()
        }
    }

    /** 把当前所有状态一次性提交给头部磁贴区 */
    private fun renderHeader() {
        headerAdapter.submit(
            MainHeaderAdapter.State(
                totalText = totalText,
                permissionGranted = permissionGranted,
                shareOn = isSharing,
                passwordSet = AccessTokenStore.hasToken(this),
                accessibilityOn = accessibilityConnected,
                batteryOk = batteryOptimized,
                shareStatus = shareStatusText,
                blockStatus = blockStatusText,
                appCount = filteredCount,
                empty = permissionGranted && filteredCount == 0
            )
        )
    }

    // ==================== 状态刷新 ====================

    /** 展示当前家长下发的限制配置，以及无障碍服务是否已开启，方便孩子这边核对 */
    private fun updateBlockStatusUi() {
        val config = BlockConfigStore.read(this)
        val settingsEnabled = isAccessibilityServiceEnabled()
        accessibilityConnected = AppBlockAccessibilityService.isConnected

        val parts = mutableListOf<String>()
        parts.add(
            when {
                accessibilityConnected -> "无障碍权限：已开启"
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
        blockStatusText = "应用限制：" + parts.joinToString("　")
        renderHeader()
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
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "已经在电池优化白名单里了", Toast.LENGTH_SHORT).show()
            return
        }

        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }

    private fun updateBatteryOptimizationUi() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        batteryOptimized = powerManager.isIgnoringBatteryOptimizations(packageName)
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
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (AccessTokenStore.hasToken(this)) "修改访问密码" else "设置访问密码")
            .setMessage("查看方连接时需要输入这个密码，尤其是通过公网访问时，请务必设置一个不容易被猜到的密码（至少 6 位）。")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val value = input.text.toString().trim()
                if (value.length < 6) {
                    Toast.makeText(this, "密码至少 6 位，未保存", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                AccessTokenStore.setToken(this, value)
                renderHeader()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 开启局域网共享：启动前台服务 + 常驻通知，明确告知用户正在共享 */
    private fun startSharing() {
        if (!AccessTokenStore.hasToken(this)) {
            Toast.makeText(this, "请先设置访问密码，再开启共享", Toast.LENGTH_SHORT).show()
            showSetPasswordDialog()
            return
        }
        // 常驻通知是"正在共享"的唯一明示，Android 13+ 必须先拿到通知权限
        ensureNotificationPermission()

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
        shareStatusText = if (isSharing) {
            val ip = ShareForegroundService.getLocalIpAddress() ?: "获取失败"
            "局域网共享：已开启（$ip:${UsageHttpServer.DEFAULT_PORT}）"
        } else {
            "局域网共享：未开启"
        }
        renderHeader()
    }

    /** Android 13+ 前台服务的常驻通知需要运行时权限，否则用户看不到"正在共享"的提示 */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS
            )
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

    /** 按应用名或包名过滤磁贴；空关键字时显示全部 */
    private fun applySearchFilter(query: String) {
        val keyword = query.trim().lowercase()
        val filtered = if (keyword.isEmpty()) {
            allUsageItems
        } else {
            allUsageItems.filter {
                it.appLabel.lowercase().contains(keyword) ||
                    it.packageName.lowercase().contains(keyword)
            }
        }
        filteredCount = filtered.size
        adapter.submit(filtered)
        renderHeader()
    }

    /** 刷新主卡片上的今日总时长（只显示真实统计） */
    private fun updateDisplayedTotal() {
        totalText = Tiles.formatTotal(realTotalMillis)
        renderHeader()
    }

    /**
     * 直接从系统 API 读取"今天"的实时使用数据并展示（不依赖 Worker 是否已跑过）。
     *
     * 首次进入或刚授权时，系统统计服务可能还没返回事件，[retriesLeft] 用于稍后重试一次，
     * 避免一进来就是"0分钟"、必须手动切走再回来才正常。
     */
    private fun loadTodayUsage(retriesLeft: Int = 1) {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) { buildTodaySnapshot() }

            allUsageItems = snapshot.items
            realTotalMillis = snapshot.totalMillis
            if (snapshot.items.isNotEmpty()) {
                // 能查到数据就说明权限实际可用，纠正可能滞后的权限标志
                permissionGranted = true
            }

            applySearchFilter(binding.etSearch.text?.toString().orEmpty())
            updateDisplayedTotal()

            if (snapshot.items.isEmpty() && retriesLeft > 0) {
                delay(RETRY_DELAY_MS)
                loadTodayUsage(retriesLeft - 1)
            }
        }
    }

    /** 一次查询的快照，避免在 IO 线程直接改 Activity 字段 */
    private data class TodaySnapshot(
        val items: List<UsageDisplayItem>,
        val totalMillis: Long
    )

    private fun buildTodaySnapshot(): TodaySnapshot {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()

        val usageMap = UsageStatsHelper.queryUsageMillis(this, startOfDay, now)

        val items = usageMap.entries
            .sortedByDescending { it.value }
            .map { (pkg, millis) ->
                UsageDisplayItem(
                    packageName = pkg,
                    appLabel = UsageStatsHelper.getAppLabel(this, pkg),
                    usageMillis = millis,
                    iconDrawable = UsageStatsHelper.getAppIcon(this, pkg)
                )
            }
        return TodaySnapshot(items, usageMap.values.sum())
    }

    companion object {
        private const val REQ_NOTIFICATIONS = 1001

        /** 首次查询为空时的重试间隔 */
        private const val RETRY_DELAY_MS = 700L
    }
}
