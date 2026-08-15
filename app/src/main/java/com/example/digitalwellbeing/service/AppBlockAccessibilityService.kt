package com.example.digitalwellbeing.service

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.example.digitalwellbeing.UsageStatsHelper
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.network.ShareForegroundService
import java.util.Calendar

/**
 * 应用限制无障碍服务。
 *
 * 关键约束（务必保持）：
 * 1. 只有在 [ShareForegroundService] 处于运行状态（即家长端"共享/受控"已开启，
 *    手机上有常驻通知）时，本服务才会真正拦截；共享一关，限制立刻失效。
 *    这样限制能力始终跟那条"正在共享"的通知绑定，不会变成用户毫无感知、
 *    关也关不掉的后台控制。
 * 2. 拦截发生时一定会有 Toast 提示，不做静默拦截。
 * 3. 只监听窗口切换事件获取包名，不读取屏幕内容（accessibility_service_config.xml
 *    中 canRetrieveWindowContent=false），把权限收得尽量小。
 *
 * 调试提示：如果限制不生效，用 `adb logcat -s AppBlock` 看日志，
 * 每一步判断都会打印，可以直接看出卡在哪一步（服务没连接？事件没收到？
 * isRunning 是 false？包名没匹配上？）。
 */
class AppBlockAccessibilityService : AccessibilityService() {

    private var lastBlockedToastAt = 0L
    private var cachedConfig: BlockConfigStore.BlockConfig? = null
    private var cachedConfigReadAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        Log.d(TAG, "服务已连接")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString() ?: return
        if (packageName == applicationContext.packageName) return // 不拦自己

        // 限制只在共享/受控开启时生效
        if (!ShareForegroundService.isRunning) {
            Log.d(TAG, "收到事件 [$packageName]，但共享未开启（isRunning=false），跳过")
            return
        }

        val config = getConfig()
        Log.d(TAG, "收到事件 [$packageName]，当前黑名单=${config.blockedPackages}，每日上限=${config.dailyLimitMinutes}分钟")

        // 1) 黑名单应用直接拦截
        if (config.blockedPackages.contains(packageName)) {
            Log.d(TAG, "命中黑名单，拦截 [$packageName]")
            blockCurrentApp("该应用当前被限制使用")
            return
        }

        // 2) 每日总时长上限
        if (config.dailyLimitMinutes > 0 && isOverDailyLimit(config.dailyLimitMinutes)) {
            Log.d(TAG, "超出每日时长上限，拦截 [$packageName]")
            blockCurrentApp("今日屏幕使用时长已达上限")
        }
    }

    override fun onInterrupt() {
        // 系统要求实现，这里无需处理
    }

    override fun onDestroy() {
        isConnected = false
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        isConnected = false
        return super.onUnbind(intent)
    }

    private fun getConfig(): BlockConfigStore.BlockConfig {
        // 简单缓存 5 秒，避免每次窗口切换都读 SharedPreferences
        val now = System.currentTimeMillis()
        val cached = cachedConfig
        if (cached != null && now - cachedConfigReadAt < 5_000) return cached
        val fresh = BlockConfigStore.read(applicationContext)
        cachedConfig = fresh
        cachedConfigReadAt = now
        return fresh
    }

    private fun isOverDailyLimit(limitMinutes: Int): Boolean {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()

        val usageMap = UsageStatsHelper.queryUsageMillis(applicationContext, startOfDay, now)
        val totalMinutes = usageMap.values.sum() / 60_000
        return totalMinutes >= limitMinutes
    }

    private fun blockCurrentApp(reason: String) {
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        Log.d(TAG, "performGlobalAction(HOME) 返回 $ok")

        // Toast 节流，避免同一秒内因为多个窗口事件重复弹
        val now = System.currentTimeMillis()
        if (now - lastBlockedToastAt > 2_000) {
            lastBlockedToastAt = now
            Toast.makeText(applicationContext, reason, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG = "AppBlock"

        /**
         * 无障碍服务是否真的被系统连接、在运行。
         * 跟"设置里显示已开启"不是一回事——很多厂商系统会在设置里显示已开启，
         * 但实际后台已经把服务连接断掉了。MainActivity 用这个字段做真实状态展示。
         */
        @Volatile
        var isConnected: Boolean = false
            private set
    }
}
