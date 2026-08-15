package com.example.digitalwellbeing

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.digitalwellbeing.data.AppDatabase
import com.example.digitalwellbeing.data.AppUsageRecord
import java.util.concurrent.TimeUnit

class UsageWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!UsageStatsHelper.hasUsageAccess(applicationContext)) {
            // 没有权限就跳过这次统计，不算失败，等用户授权后下次自然会成功
            return Result.success()
        }

        val endTime = System.currentTimeMillis()
        val startTime = endTime - TimeUnit.HOURS.toMillis(1)

        val usageMap = UsageStatsHelper.queryUsageMillis(applicationContext, startTime, endTime)

        if (usageMap.isNotEmpty()) {
            val records = usageMap.map { (pkg, millis) ->
                AppUsageRecord(
                    packageName = pkg,
                    appLabel = UsageStatsHelper.getAppLabel(applicationContext, pkg),
                    usageMillis = millis,
                    periodStart = startTime,
                    periodEnd = endTime
                )
            }
            val dao = AppDatabase.getInstance(applicationContext).appUsageDao()
            dao.insertAll(records)

            // 顺手清理 30 天前的旧数据，避免数据库无限增大
            dao.deleteOlderThan(endTime - TimeUnit.DAYS.toMillis(30))
        }

        return Result.success()
    }

    companion object {
        const val WORK_NAME = "hourly_usage_stats_worker"
    }
}
