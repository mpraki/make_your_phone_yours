package com.makeyourphoneyours.feature.blocker.service

import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.BlockRuleEntity
import com.makeyourphoneyours.feature.blocker.data.db.DailyUsageEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import io.mockk.coEvery
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UsageSessionControllerTest {

    private fun testRule(limitMinutes: Int = 60): RuleWithDetails = RuleWithDetails(
        rule = BlockRuleEntity(
            id = 1L,
            name = "Doom Scrolls",
            isEnabled = true,
            useCustomDailySchedule = false,
            defaultLimitMinutes = limitMinutes,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        ),
        targets = listOf(
            RuleTargetEntity(
                id = 1L,
                ruleId = 1L,
                targetType = TargetType.WEBSITE,
                identifier = "x.com",
                displayName = "x.com",
            ),
        ),
        daySchedules = emptyList(),
    )

    private fun mockRepo(initialUsedSeconds: Int): Pair<BlockerRepository, MutableMap<LocalDate, Int>> {
        val storedSeconds = mutableMapOf(LocalDate.of(2026, 12, 17) to initialUsedSeconds)
        val repo = mockk<BlockerRepository>()
        coEvery { repo.getOrCreateUsage(any(), any()) } answers {
            val date = secondArg<LocalDate>()
            DailyUsageEntity(
                ruleId = firstArg(),
                dateIso = date.toString(),
                usedSeconds = storedSeconds[date] ?: 0,
            )
        }
        coEvery { repo.recordUsageDelta(any(), any(), any()) } answers {
            val date = secondArg<LocalDate>()
            val delta = thirdArg<Int>()
            val updated = (storedSeconds[date] ?: 0) + delta
            storedSeconds[date] = updated
            DailyUsageEntity(
                ruleId = firstArg(),
                dateIso = date.toString(),
                usedSeconds = updated,
            )
        }
        coEvery { repo.markWarning5mSent(any(), any()) } just runs
        coEvery { repo.markWarning1mSent(any(), any()) } just runs
        coEvery { repo.pruneOldUsage(any(), any()) } just runs
        return repo to storedSeconds
    }

    @Test
    fun `limit reached at 60m persists final second and invokes onEnforceBlock`() = runTest {
        val today = LocalDate.of(2026, 12, 17)
        val timeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = testScheduler.currentTime
            override fun elapsedRealtimeMs(): Long = testScheduler.currentTime
            override fun today(): LocalDate = today
        }
        val (repo, storedSeconds) = mockRepo(initialUsedSeconds = 3598)
        val notificationHelper = mockk<NotificationHelper>(relaxed = true)
        val enforcedCalls = mutableListOf<Int>()

        val controller = UsageSessionController(
            repository = repo,
            timeProvider = timeProvider,
            notificationHelper = notificationHelper,
            scope = backgroundScope,
            isScreenInteractive = { true },
            onEnforceBlock = { _, _, _, usedSeconds, _ ->
                enforcedCalls += usedSeconds
            },
        )
        val rule = testRule(limitMinutes = 60)
        controller.rulesSnapshot = listOf(rule)

        controller.onTargetMatched(rule, TargetType.WEBSITE, "x.com")
        advanceTimeBy(2_000L)
        runCurrent()

        assertEquals(3600, storedSeconds[today])
        assertEquals(listOf(3600), enforcedCalls)

        // Advancing further must not keep ticking once blocked.
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(3600, storedSeconds[today])
        assertEquals(listOf(3600), enforcedCalls)
    }

    @Test
    fun `pauseAndFlushSession flushes pending seconds without dropping them`() = runTest {
        val today = LocalDate.of(2026, 12, 17)
        val timeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = testScheduler.currentTime
            override fun elapsedRealtimeMs(): Long = testScheduler.currentTime
            override fun today(): LocalDate = today
        }
        val (repo, storedSeconds) = mockRepo(initialUsedSeconds = 0)
        val notificationHelper = mockk<NotificationHelper>(relaxed = true)

        val controller = UsageSessionController(
            repository = repo,
            timeProvider = timeProvider,
            notificationHelper = notificationHelper,
            scope = backgroundScope,
            isScreenInteractive = { true },
            onEnforceBlock = { _, _, _, _, _ -> },
        )
        val rule = testRule(limitMinutes = 60)
        controller.rulesSnapshot = listOf(rule)

        controller.onTargetMatched(rule, TargetType.WEBSITE, "x.com")
        advanceTimeBy(3_000L)
        runCurrent()
        controller.pauseAndFlushSession()

        assertEquals(3, storedSeconds[today])
    }

    @Test
    fun `screen off flushes remaining seconds and stops ticker`() = runTest {
        val today = LocalDate.of(2026, 12, 17)
        var screenOn = true
        val timeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = testScheduler.currentTime
            override fun elapsedRealtimeMs(): Long = testScheduler.currentTime
            override fun today(): LocalDate = today
        }
        val (repo, storedSeconds) = mockRepo(initialUsedSeconds = 0)
        val notificationHelper = mockk<NotificationHelper>(relaxed = true)

        val controller = UsageSessionController(
            repository = repo,
            timeProvider = timeProvider,
            notificationHelper = notificationHelper,
            scope = backgroundScope,
            isScreenInteractive = { screenOn },
            onEnforceBlock = { _, _, _, _, _ -> },
        )
        val rule = testRule(limitMinutes = 60)
        controller.rulesSnapshot = listOf(rule)

        controller.onTargetMatched(rule, TargetType.WEBSITE, "x.com")
        advanceTimeBy(2_000L)
        runCurrent()
        screenOn = false
        advanceTimeBy(2_000L)
        runCurrent()

        assertEquals(3, storedSeconds[today])
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(3, storedSeconds[today])
    }
}
