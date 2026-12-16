package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.core.common.DomainNormalizer
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType

data class MatchedRuleTarget(
    val rule: RuleWithDetails,
    val target: RuleTargetEntity,
)

object TargetMatcher {

    fun matchApp(
        packageName: String,
        rules: List<RuleWithDetails>,
    ): MatchedRuleTarget? {
        if (packageName.isBlank()) return null
        for (ruleWithDetails in rules) {
            if (!ruleWithDetails.rule.isEnabled) continue
            val matchedTarget = ruleWithDetails.targets.firstOrNull {
                it.targetType == TargetType.APP && it.identifier == packageName
            }
            if (matchedTarget != null) {
                return MatchedRuleTarget(ruleWithDetails, matchedTarget)
            }
        }
        return null
    }

    fun matchWebsite(
        observedHost: String,
        rules: List<RuleWithDetails>,
    ): MatchedRuleTarget? {
        if (observedHost.isBlank()) return null
        for (ruleWithDetails in rules) {
            if (!ruleWithDetails.rule.isEnabled) continue
            val matchedTarget = ruleWithDetails.targets.firstOrNull {
                it.targetType == TargetType.WEBSITE &&
                    DomainNormalizer.matchesRule(observedHost, it.identifier)
            }
            if (matchedTarget != null) {
                return MatchedRuleTarget(ruleWithDetails, matchedTarget)
            }
        }
        return null
    }
}
