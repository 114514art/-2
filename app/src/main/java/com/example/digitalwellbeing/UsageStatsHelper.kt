package com.example.digitalwellbeing

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

object UsageStatsHelper {

    /** 检查是否已获得"使用情况访问"权限 */
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        // unsafeCheckOpNoThrow 是 API 29 才有的方法，minSdk 是 26，
        // 直接调用在 Android 8/9 上会抛 NoSuchMethodError 直接崩，必须按版本分支
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** 跳转到系统设置页面，让用户手动开启权限 */
    fun openUsageAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * 查询 [startTime, endTime) 区间内，每个应用的前台使用时长（毫秒）。
     * 返回 Map<包名, 使用时长毫秒>，过滤掉时长为 0 的应用。
     *
     * 优先用 queryEvents 逐条读取"切到前台/切到后台"事件自己累加，数字更准；
     * 但刚安装、刚授权、进程刚启动这几种情况下系统可能还查不到事件（返回空），
     * 此时退回到 queryUsageStats 的日统计，避免界面直接显示 0 分钟。
     */
    fun queryUsageMillis(context: Context, startTime: Long, endTime: Long): Map<String, Long> {
        val fromEvents = runCatching { queryFromEvents(context, startTime, endTime) }
            .getOrDefault(emptyMap())
        if (fromEvents.isNotEmpty()) return fromEvents

        val fromStats = runCatching { queryFromStats(context, startTime, endTime) }
            .getOrDefault(emptyMap())
        return fromStats
    }

    /**
     * 用 queryEvents 精确累加。
     *
     * 注意：这里没有直接用 queryUsageStats（INTERVAL_BEST），因为那个接口在查询范围
     * 小于系统内部统计"桶"的粒度时，会把整个桶的时长算进来，导致时长明显偏大。
     */
    private fun queryFromEvents(
        context: Context,
        startTime: Long,
        endTime: Long
    ): Map<String, Long> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = usm.queryEvents(startTime, endTime) ?: return emptyMap()
        val event = android.app.usage.UsageEvents.Event()

        val foregroundStartTimes = mutableMapOf<String, Long>()
        val result = mutableMapOf<String, Long>()

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue

            when (event.eventType) {
                @Suppress("DEPRECATION")
                android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    // 同一个应用连续两次进入前台却没有后台事件时（多窗口/事件丢失），
                    // 保留最早的起点，避免把中间这段时间整段丢掉
                    if (!foregroundStartTimes.containsKey(pkg)) {
                        foregroundStartTimes[pkg] = event.timeStamp
                    }
                }
                @Suppress("DEPRECATION")
                android.app.usage.UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                    val start = foregroundStartTimes.remove(pkg)
                    if (start != null) {
                        val duration = event.timeStamp - start
                        if (duration > 0) {
                            result[pkg] = (result[pkg] ?: 0L) + duration
                        }
                    }
                }
            }
        }

        // 查询截止时仍在前台、还没收到"切到后台"事件的应用（比如正在用的这个 App 本身），
        // 按截止时间点计算这一段的时长
        foregroundStartTimes.forEach { (pkg, start) ->
            val duration = endTime - start
            if (duration > 0) {
                result[pkg] = (result[pkg] ?: 0L) + duration
            }
        }

        return result.filterValues { it > 0 }
    }

    /**
     * 兜底方案：读系统日统计。粒度粗（可能把今天之前的桶算进来），
     * 只在事件查询拿不到数据时用，保证界面不会空白。
     */
    private fun queryFromStats(
        context: Context,
        startTime: Long,
        endTime: Long
    ): Map<String, Long> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, startTime, endTime)
            ?: return emptyMap()
        val result = mutableMapOf<String, Long>()
        for (s in stats) {
            val millis = s.totalTimeInForeground
            if (millis > 0) {
                result[s.packageName] = (result[s.packageName] ?: 0L) + millis
            }
        }
        return result.filterValues { it > 0 }
    }

    /** 获取应用的可读名称（获取不到就返回包名本身） */
    fun getAppLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (e: Exception) {
            packageName
        }
    }

    /** 获取应用图标，获取不到返回 null（由调用方决定用默认图标兜底） */
    fun getAppIcon(context: Context, packageName: String): android.graphics.drawable.Drawable? {
        return try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (e: Exception) {
            null
        }
    }
}
