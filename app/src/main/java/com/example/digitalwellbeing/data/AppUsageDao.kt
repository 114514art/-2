package com.example.digitalwellbeing.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AppUsageDao {

    @Insert
    suspend fun insertAll(records: List<AppUsageRecord>)

    /** 获取某个时间范围内，按应用汇总的总使用时长，从高到低排序 */
    @Query(
        """
        SELECT packageName, appLabel, SUM(usageMillis) as usageMillis, :from as periodStart, :to as periodEnd, 0 as id
        FROM app_usage_records
        WHERE periodStart >= :from AND periodEnd <= :to
        GROUP BY packageName
        ORDER BY usageMillis DESC
        """
    )
    suspend fun getAggregatedUsage(from: Long, to: Long): List<AppUsageRecord>

    /** 获取最近 N 条原始记录，用于调试/查看每小时明细 */
    @Query("SELECT * FROM app_usage_records ORDER BY periodStart DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<AppUsageRecord>

    @Query("DELETE FROM app_usage_records WHERE periodEnd < :before")
    suspend fun deleteOlderThan(before: Long)
}
