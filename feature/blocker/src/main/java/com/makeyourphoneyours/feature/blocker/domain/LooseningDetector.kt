package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.core.common.DurationFormatters
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.data.repository.ProposedRule
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

sealed interface FrictionDecision {
    data object Instant : FrictionDecision
    data class RequiresPatienceGate(val reasons: List<String>) : FrictionDecision
}

/**
 * Evaluates whether a rule or settings change loosens existing restrictions.
 * Tightening is always instant; loosening requires the Patience Gate countdown.
 */
object LooseningDetector {

    fun evaluateRuleSave(old: RuleWithDetails?, proposed: ProposedRule): FrictionDecision {
        if (old == null) return FrictionDecision.Instant

        val reasons = mutableListOf<String>()

        if (old.rule.isEnabled && !proposed.isEnabled) {
            reasons += "Disabling rule \"${old.rule.name}\""
        }

        val proposedKeys = proposed.targets.map { it.targetType to it.identifier }.toSet()
        old.targets.forEach { existingTarget ->
            val key = existingTarget.targetType to existingTarget.identifier
            if (key !in proposedKeys) {
                reasons += "Removing ${existingTarget.displayName} from \"${old.rule.name}\""
            }
        }

        DayOfWeek.entries.forEach { day ->
            val oldLimit = ScheduleResolver.effectiveLimitForDay(old, day)
            val newLimit = ScheduleResolver.effectiveLimitForDay(proposed, day)
            if (LimitValues.strictnessRank(newLimit) > LimitValues.strictnessRank(oldLimit)) {
                val dayName = day.getDisplayName(TextStyle.SHORT, Locale.US)
                reasons += "Increasing $dayName limit from ${DurationFormatters.formatLimitMinutes(oldLimit)} to ${DurationFormatters.formatLimitMinutes(newLimit)}"
            }
        }

        return if (reasons.isEmpty()) {
            FrictionDecision.Instant
        } else {
            FrictionDecision.RequiresPatienceGate(reasons)
        }
    }

    fun evaluateRuleToggle(rule: RuleWithDetails, newEnabled: Boolean): FrictionDecision {
        return if (rule.rule.isEnabled && !newEnabled) {
            FrictionDecision.RequiresPatienceGate(
                listOf("Pausing rule \"${rule.rule.name}\""),
            )
        } else {
            FrictionDecision.Instant
        }
    }

    fun evaluateRuleDelete(rule: RuleWithDetails): FrictionDecision {
        return FrictionDecision.RequiresPatienceGate(
            listOf("Deleting rule \"${rule.rule.name}\""),
        )
    }

    fun evaluateSettingsChange(
        old: BlockerSettings,
        proposed: BlockerSettings,
    ): FrictionDecision {
        val reasons = mutableListOf<String>()
        if (proposed.patienceGateSeconds < old.patienceGateSeconds) {
            reasons += "Shortening Patience Gate wait from ${old.patienceGateSeconds}s to ${proposed.patienceGateSeconds}s"
        }
        if (old.selfControlGuardEnabled && !proposed.selfControlGuardEnabled) {
            reasons += "Disabling Self-Control Guard"
        }
        return if (reasons.isEmpty()) {
            FrictionDecision.Instant
        } else {
            FrictionDecision.RequiresPatienceGate(reasons)
        }
    }
}
