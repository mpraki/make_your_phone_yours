package com.makeyourphoneyours.feature.blocker.data.repository

import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.BlockRuleEntity
import com.makeyourphoneyours.feature.blocker.data.db.BlockerDao
import com.makeyourphoneyours.feature.blocker.data.db.DailyUsageEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleDayScheduleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

data class TargetDraft(
    val targetType: TargetType,
    val identifier: String,
    val displayName: String,
)

data class ProposedRule(
    val existingId: Long = 0L,
    val name: String,
    val isEnabled: Boolean = true,
    val useCustomDailySchedule: Boolean = false,
    val defaultLimitMinutes: Int,
    val targets: List<TargetDraft>,
    val daySchedules: Map<Int, Int> = emptyMap(),
)

@Singleton
class BlockerRepository @Inject constructor(
    private val dao: BlockerDao,
    private val timeProvider: TimeProvider,
) {
    fun observeAllRules(): Flow<List<RuleWithDetails>> = dao.observeAllRulesWithDetails()

    fun observeRule(ruleId: Long): Flow<RuleWithDetails?> = dao.observeRuleWithDetails(ruleId)

    suspend fun getRule(ruleId: Long): RuleWithDetails? = dao.getRuleWithDetails(ruleId)

    fun observeAllTargets(): Flow<List<RuleTargetEntity>> = dao.observeAllTargets()

    fun observeUsageForDate(date: LocalDate): Flow<List<DailyUsageEntity>> =
        dao.observeUsageForDate(date.toString())

    fun observeUsageForLastDays(ruleId: Long, days: Int, today: LocalDate): Flow<List<DailyUsageEntity>> {
        val since = today.minusDays((days - 1).coerceAtLeast(0).toLong()).toString()
        return dao.observeRuleUsageSince(ruleId, since)
    }

    suspend fun saveRule(proposed: ProposedRule): Long {
        val now = timeProvider.nowEpochMs()
        val existing = if (proposed.existingId != 0L) dao.getRuleWithDetails(proposed.existingId) else null
        val ruleEntity = BlockRuleEntity(
            id = proposed.existingId,
            name = proposed.name.trim(),
            isEnabled = proposed.isEnabled,
            useCustomDailySchedule = proposed.useCustomDailySchedule,
            defaultLimitMinutes = proposed.defaultLimitMinutes,
            createdAtEpochMs = existing?.rule?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now,
        )
        val targetEntities = proposed.targets.map {
            RuleTargetEntity(
                ruleId = proposed.existingId,
                targetType = it.targetType,
                identifier = it.identifier,
                displayName = it.displayName,
            )
        }
        val scheduleEntities = if (proposed.useCustomDailySchedule) {
            (1..7).map { day ->
                RuleDayScheduleEntity(
                    ruleId = proposed.existingId,
                    dayOfWeek = day,
                    limitMinutes = proposed.daySchedules[day] ?: proposed.defaultLimitMinutes,
                )
            }
        } else {
            emptyList()
        }
        return dao.saveRuleWithChildren(ruleEntity, targetEntities, scheduleEntities)
    }

    suspend fun setRuleEnabled(ruleId: Long, isEnabled: Boolean) {
        dao.setRuleEnabled(ruleId, isEnabled, timeProvider.nowEpochMs())
    }

    suspend fun deleteRule(ruleId: Long) {
        dao.deleteRule(ruleId)
    }

    suspend fun recordUsageDelta(ruleId: Long, date: LocalDate, deltaSeconds: Int): DailyUsageEntity {
        return dao.addUsageDelta(
            ruleId = ruleId,
            dateIso = date.toString(),
            deltaSeconds = deltaSeconds.coerceAtLeast(0),
            updatedAtEpochMs = timeProvider.nowEpochMs(),
        )
    }

    suspend fun getOrCreateUsage(ruleId: Long, date: LocalDate): DailyUsageEntity {
        return dao.addUsageDelta(
            ruleId = ruleId,
            dateIso = date.toString(),
            deltaSeconds = 0,
            updatedAtEpochMs = timeProvider.nowEpochMs(),
        )
    }

    suspend fun markWarning5mSent(ruleId: Long, date: LocalDate) {
        dao.markWarning5mSent(ruleId, date.toString())
    }

    suspend fun markWarning1mSent(ruleId: Long, date: LocalDate) {
        dao.markWarning1mSent(ruleId, date.toString())
    }

    suspend fun pruneOldUsage(today: LocalDate, retainDays: Int = 30) {
        val cutoff = today.minusDays(retainDays.toLong()).toString()
        dao.pruneUsageOlderThan(cutoff)
    }
}
