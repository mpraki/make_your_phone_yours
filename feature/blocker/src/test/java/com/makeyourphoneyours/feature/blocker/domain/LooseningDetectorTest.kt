package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.feature.blocker.data.db.BlockRuleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleDayScheduleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.data.repository.ProposedRule
import com.makeyourphoneyours.feature.blocker.data.repository.TargetDraft
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LooseningDetectorTest {

    private val igApp = RuleTargetEntity(
        id = 1L,
        ruleId = 10L,
        targetType = TargetType.APP,
        identifier = "com.instagram.android",
        displayName = "Instagram",
    )
    private val igWeb = RuleTargetEntity(
        id = 2L,
        ruleId = 10L,
        targetType = TargetType.WEBSITE,
        identifier = "instagram.com",
        displayName = "instagram.com",
    )

    private val baseRule = RuleWithDetails(
        rule = BlockRuleEntity(
            id = 10L,
            name = "Instagram",
            isEnabled = true,
            useCustomDailySchedule = false,
            defaultLimitMinutes = 30,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        ),
        targets = listOf(igApp, igWeb),
        daySchedules = emptyList(),
    )

    private fun baseProposed(
        isEnabled: Boolean = true,
        useCustomDailySchedule: Boolean = false,
        defaultLimitMinutes: Int = 30,
        targets: List<TargetDraft> = listOf(
            TargetDraft(TargetType.APP, "com.instagram.android", "Instagram"),
            TargetDraft(TargetType.WEBSITE, "instagram.com", "instagram.com"),
        ),
        daySchedules: Map<Int, Int> = emptyMap(),
    ) = ProposedRule(
        existingId = 10L,
        name = "Instagram",
        isEnabled = isEnabled,
        useCustomDailySchedule = useCustomDailySchedule,
        defaultLimitMinutes = defaultLimitMinutes,
        targets = targets,
        daySchedules = daySchedules,
    )

    @Test
    fun `creating new rule is always instant`() {
        val decision = LooseningDetector.evaluateRuleSave(
            old = null,
            proposed = baseProposed(defaultLimitMinutes = 720),
        )
        assertEquals(FrictionDecision.Instant, decision)
    }

    @Test
    fun `tightening limit or adding target is instant`() {
        val lowerLimit = LooseningDetector.evaluateRuleSave(
            old = baseRule,
            proposed = baseProposed(
                defaultLimitMinutes = 15,
                targets = listOf(
                    TargetDraft(TargetType.APP, "com.instagram.android", "Instagram"),
                    TargetDraft(TargetType.WEBSITE, "instagram.com", "instagram.com"),
                    TargetDraft(TargetType.WEBSITE, "threads.net", "threads.net"),
                ),
            ),
        )
        assertEquals(FrictionDecision.Instant, lowerLimit)

        val toAlwaysBlocked = LooseningDetector.evaluateRuleSave(
            old = baseRule,
            proposed = baseProposed(defaultLimitMinutes = LimitValues.ALWAYS_BLOCKED),
        )
        assertEquals(FrictionDecision.Instant, toAlwaysBlocked)
    }

    @Test
    fun `increasing limit on any day or removing target requires patience gate`() {
        val raiseSundayOnly = LooseningDetector.evaluateRuleSave(
            old = baseRule,
            proposed = baseProposed(
                useCustomDailySchedule = true,
                defaultLimitMinutes = 30,
                daySchedules = DayOfWeek.entries.associate {
                    it.value to if (it == DayOfWeek.SUNDAY) 45 else 30
                },
            ),
        )
        assertTrue(raiseSundayOnly is FrictionDecision.RequiresPatienceGate)

        val removeWebTarget = LooseningDetector.evaluateRuleSave(
            old = baseRule,
            proposed = baseProposed(
                targets = listOf(TargetDraft(TargetType.APP, "com.instagram.android", "Instagram")),
            ),
        )
        assertTrue(removeWebTarget is FrictionDecision.RequiresPatienceGate)
    }

    @Test
    fun `changing from 0m to timed or timed to no limit requires patience gate`() {
        val blockedRule = baseRule.copy(
            rule = baseRule.rule.copy(defaultLimitMinutes = LimitValues.ALWAYS_BLOCKED),
        )
        assertTrue(
            LooseningDetector.evaluateRuleSave(
                old = blockedRule,
                proposed = baseProposed(defaultLimitMinutes = 15),
            ) is FrictionDecision.RequiresPatienceGate,
        )

        assertTrue(
            LooseningDetector.evaluateRuleSave(
                old = baseRule,
                proposed = baseProposed(defaultLimitMinutes = LimitValues.NO_LIMIT),
            ) is FrictionDecision.RequiresPatienceGate,
        )

        val noLimitRule = baseRule.copy(
            rule = baseRule.rule.copy(
                useCustomDailySchedule = true,
                defaultLimitMinutes = LimitValues.NO_LIMIT,
            ),
            daySchedules = DayOfWeek.entries.map {
                RuleDayScheduleEntity(10L, it.value, LimitValues.NO_LIMIT)
            },
        )
        assertEquals(
            FrictionDecision.Instant,
            LooseningDetector.evaluateRuleSave(
                old = noLimitRule,
                proposed = baseProposed(useCustomDailySchedule = false, defaultLimitMinutes = 60),
            ),
        )
    }

    @Test
    fun `toggle and delete follow asymmetric friction`() {
        assertTrue(LooseningDetector.evaluateRuleToggle(baseRule, newEnabled = false) is FrictionDecision.RequiresPatienceGate)

        val disabledRule = baseRule.copy(rule = baseRule.rule.copy(isEnabled = false))
        assertEquals(FrictionDecision.Instant, LooseningDetector.evaluateRuleToggle(disabledRule, newEnabled = true))

        assertTrue(LooseningDetector.evaluateRuleDelete(baseRule) is FrictionDecision.RequiresPatienceGate)
    }

    @Test
    fun `settings shortening wait or disabling guard requires patience gate`() {
        val current = BlockerSettings(patienceGateSeconds = 120, selfControlGuardEnabled = true)

        assertEquals(
            FrictionDecision.Instant,
            LooseningDetector.evaluateSettingsChange(
                current.copy(patienceGateSeconds = 60, selfControlGuardEnabled = false),
                current,
            ),
        )

        assertTrue(
            LooseningDetector.evaluateSettingsChange(
                current,
                current.copy(patienceGateSeconds = 90),
            ) is FrictionDecision.RequiresPatienceGate,
        )

        assertTrue(
            LooseningDetector.evaluateSettingsChange(
                current,
                current.copy(selfControlGuardEnabled = false),
            ) is FrictionDecision.RequiresPatienceGate,
        )
    }
}
