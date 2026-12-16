package com.makeyourphoneyours.feature.blocker.domain

import com.makeyourphoneyours.feature.blocker.data.db.BlockRuleEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetMatcherTest {

    private val enabledPool = RuleWithDetails(
        rule = BlockRuleEntity(
            id = 1L,
            name = "Social Pool",
            isEnabled = true,
            useCustomDailySchedule = false,
            defaultLimitMinutes = 30,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        ),
        targets = listOf(
            RuleTargetEntity(1L, 1L, TargetType.APP, "com.instagram.android", "Instagram"),
            RuleTargetEntity(2L, 1L, TargetType.WEBSITE, "instagram.com", "instagram.com"),
        ),
        daySchedules = emptyList(),
    )

    private val disabledRule = RuleWithDetails(
        rule = BlockRuleEntity(
            id = 2L,
            name = "Paused",
            isEnabled = false,
            useCustomDailySchedule = false,
            defaultLimitMinutes = 15,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        ),
        targets = listOf(
            RuleTargetEntity(3L, 2L, TargetType.APP, "com.zhiliaoapp.musically", "TikTok"),
        ),
        daySchedules = emptyList(),
    )

    @Test
    fun `matches enabled app and website subdomains while ignoring disabled rules`() {
        assertEquals(1L, TargetMatcher.matchApp("com.instagram.android", listOf(enabledPool, disabledRule))?.rule?.rule?.id)
        assertNull(TargetMatcher.matchApp("com.zhiliaoapp.musically", listOf(enabledPool, disabledRule)))

        assertEquals(1L, TargetMatcher.matchWebsite("m.instagram.com", listOf(enabledPool))?.rule?.rule?.id)
        assertNull(TargetMatcher.matchWebsite("wikipedia.org", listOf(enabledPool)))
    }
}
