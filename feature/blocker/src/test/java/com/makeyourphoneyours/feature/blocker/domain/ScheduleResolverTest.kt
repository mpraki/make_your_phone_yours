package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.feature.blocker.data.db.BlockRuleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleDayScheduleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleResolverTest {

    @Test
    fun `same every day returns defaultLimitMinutes for every day`() {
        val rule = RuleWithDetails(
            rule = BlockRuleEntity(
                id = 1L,
                name = "Instagram",
                isEnabled = true,
                useCustomDailySchedule = false,
                defaultLimitMinutes = 30,
                createdAtEpochMs = 0L,
                updatedAtEpochMs = 0L,
            ),
            targets = emptyList(),
            daySchedules = listOf(RuleDayScheduleEntity(1L, DayOfWeek.SUNDAY.value, 90)),
        )

        DayOfWeek.entries.forEach { day ->
            assertEquals(30, ScheduleResolver.effectiveLimitForDay(rule, day))
        }
    }

    @Test
    fun `custom schedule uses per-day entries and falls back to default`() {
        val rule = RuleWithDetails(
            rule = BlockRuleEntity(
                id = 2L,
                name = "Social",
                isEnabled = true,
                useCustomDailySchedule = true,
                defaultLimitMinutes = 30,
                createdAtEpochMs = 0L,
                updatedAtEpochMs = 0L,
            ),
            targets = emptyList(),
            daySchedules = listOf(
                RuleDayScheduleEntity(2L, DayOfWeek.MONDAY.value, LimitValues.ALWAYS_BLOCKED),
                RuleDayScheduleEntity(2L, DayOfWeek.SATURDAY.value, 60),
                RuleDayScheduleEntity(2L, DayOfWeek.SUNDAY.value, LimitValues.NO_LIMIT),
            ),
        )

        assertEquals(0, ScheduleResolver.effectiveLimitForDay(rule, DayOfWeek.MONDAY))
        assertEquals(30, ScheduleResolver.effectiveLimitForDay(rule, DayOfWeek.TUESDAY))
        assertEquals(60, ScheduleResolver.effectiveLimitForDay(rule, DayOfWeek.SATURDAY))
        assertEquals(-1, ScheduleResolver.effectiveLimitForDay(rule, DayOfWeek.SUNDAY))
    }
}
