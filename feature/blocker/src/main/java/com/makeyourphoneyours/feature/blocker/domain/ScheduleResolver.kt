package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.repository.ProposedRule
import java.time.DayOfWeek

object ScheduleResolver {

    fun effectiveLimitForDay(rule: RuleWithDetails, dayOfWeek: DayOfWeek): Int {
        if (!rule.rule.useCustomDailySchedule) {
            return rule.rule.defaultLimitMinutes
        }
        val dayValue = dayOfWeek.value
        return rule.daySchedules.firstOrNull { it.dayOfWeek == dayValue }?.limitMinutes
            ?: rule.rule.defaultLimitMinutes
    }

    fun effectiveLimitForDay(rule: ProposedRule, dayOfWeek: DayOfWeek): Int {
        if (!rule.useCustomDailySchedule) {
            return rule.defaultLimitMinutes
        }
        return rule.daySchedules[dayOfWeek.value] ?: rule.defaultLimitMinutes
    }

    fun effectiveLimitsByDay(rule: RuleWithDetails): Map<DayOfWeek, Int> =
        DayOfWeek.entries.associateWith { effectiveLimitForDay(rule, it) }

    fun effectiveLimitsByDay(rule: ProposedRule): Map<DayOfWeek, Int> =
        DayOfWeek.entries.associateWith { effectiveLimitForDay(rule, it) }
}
