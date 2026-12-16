package com.makeyourphoneyours.feature.blocker.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "block_rules")
data class BlockRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val isEnabled: Boolean = true,
    val useCustomDailySchedule: Boolean = false,
    val defaultLimitMinutes: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "rule_day_schedules",
    primaryKeys = ["ruleId", "dayOfWeek"],
    foreignKeys = [
        ForeignKey(
            entity = BlockRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class RuleDayScheduleEntity(
    val ruleId: Long,
    val dayOfWeek: Int,
    val limitMinutes: Int,
)

@Entity(
    tableName = "rule_targets",
    foreignKeys = [
        ForeignKey(
            entity = BlockRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["ruleId"]),
        Index(value = ["targetType", "identifier"], unique = true),
    ],
)
data class RuleTargetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val ruleId: Long,
    val targetType: TargetType,
    val identifier: String,
    val displayName: String,
)

@Entity(
    tableName = "daily_usage",
    primaryKeys = ["ruleId", "dateIso"],
    foreignKeys = [
        ForeignKey(
            entity = BlockRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["dateIso"])],
)
data class DailyUsageEntity(
    val ruleId: Long,
    val dateIso: String,
    val usedSeconds: Int = 0,
    val warning5mSent: Boolean = false,
    val warning1mSent: Boolean = false,
    val lastUpdatedEpochMs: Long = 0L,
)

data class RuleWithDetails(
    @Embedded val rule: BlockRuleEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "ruleId",
    )
    val targets: List<RuleTargetEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "ruleId",
    )
    val daySchedules: List<RuleDayScheduleEntity>,
)
