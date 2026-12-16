package com.makeyourphoneyours.feature.blocker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockerDao {

    @Transaction
    @Query("SELECT * FROM block_rules ORDER BY createdAtEpochMs DESC")
    fun observeAllRulesWithDetails(): Flow<List<RuleWithDetails>>

    @Transaction
    @Query("SELECT * FROM block_rules WHERE id = :ruleId")
    fun observeRuleWithDetails(ruleId: Long): Flow<RuleWithDetails?>

    @Transaction
    @Query("SELECT * FROM block_rules WHERE id = :ruleId")
    suspend fun getRuleWithDetails(ruleId: Long): RuleWithDetails?

    @Query("SELECT * FROM rule_targets")
    fun observeAllTargets(): Flow<List<RuleTargetEntity>>

    @Query("SELECT * FROM daily_usage WHERE dateIso = :dateIso")
    fun observeUsageForDate(dateIso: String): Flow<List<DailyUsageEntity>>

    @Query("SELECT * FROM daily_usage WHERE ruleId = :ruleId AND dateIso >= :sinceDateIso ORDER BY dateIso ASC")
    fun observeRuleUsageSince(ruleId: Long, sinceDateIso: String): Flow<List<DailyUsageEntity>>

    @Query("SELECT * FROM daily_usage WHERE ruleId = :ruleId AND dateIso = :dateIso")
    suspend fun getUsage(ruleId: Long, dateIso: String): DailyUsageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: BlockRuleEntity): Long

    @Update
    suspend fun updateRule(rule: BlockRuleEntity)

    @Query("UPDATE block_rules SET isEnabled = :isEnabled, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :ruleId")
    suspend fun setRuleEnabled(ruleId: Long, isEnabled: Boolean, updatedAtEpochMs: Long)

    @Query("DELETE FROM block_rules WHERE id = :ruleId")
    suspend fun deleteRule(ruleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTargets(targets: List<RuleTargetEntity>)

    @Query("DELETE FROM rule_targets WHERE ruleId = :ruleId")
    suspend fun deleteTargetsForRule(ruleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDaySchedules(schedules: List<RuleDayScheduleEntity>)

    @Query("DELETE FROM rule_day_schedules WHERE ruleId = :ruleId")
    suspend fun deleteDaySchedulesForRule(ruleId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUsageIfAbsent(usage: DailyUsageEntity): Long

    @Query(
        "UPDATE daily_usage SET usedSeconds = usedSeconds + :deltaSeconds, lastUpdatedEpochMs = :updatedAtEpochMs " +
            "WHERE ruleId = :ruleId AND dateIso = :dateIso",
    )
    suspend fun incrementUsageSeconds(
        ruleId: Long,
        dateIso: String,
        deltaSeconds: Int,
        updatedAtEpochMs: Long,
    )

    @Query("UPDATE daily_usage SET warning5mSent = 1 WHERE ruleId = :ruleId AND dateIso = :dateIso")
    suspend fun markWarning5mSent(ruleId: Long, dateIso: String)

    @Query("UPDATE daily_usage SET warning1mSent = 1 WHERE ruleId = :ruleId AND dateIso = :dateIso")
    suspend fun markWarning1mSent(ruleId: Long, dateIso: String)

    @Query("DELETE FROM daily_usage WHERE dateIso < :cutoffDateIso")
    suspend fun pruneUsageOlderThan(cutoffDateIso: String)

    @Transaction
    suspend fun saveRuleWithChildren(
        rule: BlockRuleEntity,
        targets: List<RuleTargetEntity>,
        schedules: List<RuleDayScheduleEntity>,
    ): Long {
        val ruleId = if (rule.id == 0L) {
            insertRule(rule)
        } else {
            updateRule(rule)
            deleteTargetsForRule(rule.id)
            deleteDaySchedulesForRule(rule.id)
            rule.id
        }

        if (targets.isNotEmpty()) {
            insertTargets(targets.map { it.copy(id = 0L, ruleId = ruleId) })
        }
        if (schedules.isNotEmpty()) {
            insertDaySchedules(schedules.map { it.copy(ruleId = ruleId) })
        }
        return ruleId
    }

    @Transaction
    suspend fun addUsageDelta(
        ruleId: Long,
        dateIso: String,
        deltaSeconds: Int,
        updatedAtEpochMs: Long,
    ): DailyUsageEntity {
        insertUsageIfAbsent(
            DailyUsageEntity(
                ruleId = ruleId,
                dateIso = dateIso,
                usedSeconds = 0,
                warning5mSent = false,
                warning1mSent = false,
                lastUpdatedEpochMs = updatedAtEpochMs,
            ),
        )
        if (deltaSeconds > 0) {
            incrementUsageSeconds(ruleId, dateIso, deltaSeconds, updatedAtEpochMs)
        }
        return requireNotNull(getUsage(ruleId, dateIso))
    }
}
