package com.example.digitalwellbeing.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 每次统计（每小时一次）生成的一条记录，
 * 代表某个应用在 [periodStart, periodEnd) 时间段内的前台使用时长。
 */
@Entity(tableName = "app_usage_records")
data class AppUsageRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val usageMillis: Long,      // 该时间段内的使用时长（毫秒）
    val periodStart: Long,      // 统计区间开始时间戳
    val periodEnd: Long         // 统计区间结束时间戳
)
