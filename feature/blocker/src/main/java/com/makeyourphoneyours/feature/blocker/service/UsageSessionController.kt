package com.makeyourphoneyours.feature.blocker.service

import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.DailyUsageEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import java.time.LocalDate
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manages active foreground tracking sessions, periodic Room flushes, 5m/1m advance warnings,
 * midnight rollovers, and exact limit-cutoff enforcement without self-cancelling on cutoff.
 */
class UsageSessionController(
    private val repository: BlockerRepository,
    private val timeProvider: TimeProvider,
    private val notificationHelper: NotificationHelper,
    private val scope: CoroutineScope,
    private val isScreenInteractive: () -> Boolean,
    private val onEnforceBlock: (
        rule: RuleWithDetails,
        targetType: TargetType,
        targetDisplay: String,
        usedSeconds: Int,
        limitMinutes: Int,
    ) -> Unit,
) {
    @Volatile
    var rulesSnapshot: List<RuleWithDetails> = emptyList()

    private val sessionLock = Any()
    private var activeRuleId: Long? = null
    private var activeTargetType: TargetType? = null
    private var activeTargetDisplay: String = ""
    private var activeDate: LocalDate = timeProvider.today()
    private var pendingUnflushedSeconds: Int = 0
    private var lastTickElapsedMs: Long = 0L
    private val remainderMsByRule = mutableMapOf<Long, Long>()
    private var tickerJob: Job? = null

    suspend fun onTargetMatched(
        rule: RuleWithDetails,
        targetType: TargetType,
        targetDisplay: String,
    ) {
        val today = timeProvider.today()
        handleDateRolloverIfNeeded(today)

        val limitMinutes = ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek)
        val usage = repository.getOrCreateUsage(rule.rule.id, today)

        if (isLimitReached(limitMinutes, usage.usedSeconds)) {
            pauseAndFlushSession()
            onEnforceBlock(rule, targetType, targetDisplay, usage.usedSeconds, limitMinutes)
            return
        }

        if (limitMinutes != LimitValues.NO_LIMIT) {
            checkAndSendWarnings(rule, usage, limitMinutes, today)
        }

        startOrContinueSession(
            ruleId = rule.rule.id,
            targetType = targetType,
            targetDisplay = targetDisplay,
            today = today,
        )
    }

    suspend fun pauseAndFlushSession() {
        val currentJob = coroutineContext[Job]
        val jobToCancel: Job?
        val toFlush: Triple<Long, LocalDate, Int>?

        synchronized(sessionLock) {
            jobToCancel = tickerJob
            tickerJob = null

            val currentRuleId = activeRuleId
            if (currentRuleId != null) {
                foldElapsedLocked(currentRuleId, timeProvider.elapsedRealtimeMs())
                toFlush = if (pendingUnflushedSeconds > 0) {
                    Triple(currentRuleId, activeDate, pendingUnflushedSeconds)
                } else {
                    null
                }
            } else {
                toFlush = null
            }

            activeRuleId = null
            activeTargetType = null
            activeTargetDisplay = ""
            pendingUnflushedSeconds = 0
        }

        // Never cancel the currently executing ticker coroutine itself, otherwise the
        // following Room flush and onEnforceBlock callback would abort with CancellationException.
        if (jobToCancel != null && jobToCancel !== currentJob) {
            jobToCancel.cancel()
        }

        toFlush?.let { (ruleId, date, delta) ->
            withContext(NonCancellable) {
                repository.recordUsageDelta(ruleId, date, delta)
            }
        }
    }

    suspend fun handleDateRolloverIfNeeded(today: LocalDate) {
        val previousFlush: Triple<Long, LocalDate, Int>?
        var rolledOver = false
        synchronized(sessionLock) {
            val currentRuleId = activeRuleId
            if (activeDate != today && currentRuleId != null) {
                foldElapsedLocked(currentRuleId, timeProvider.elapsedRealtimeMs())
                previousFlush = if (pendingUnflushedSeconds > 0) {
                    Triple(currentRuleId, activeDate, pendingUnflushedSeconds)
                } else {
                    null
                }
            } else {
                previousFlush = null
            }
            if (activeDate != today) {
                activeDate = today
                pendingUnflushedSeconds = 0
                remainderMsByRule.clear()
                rolledOver = true
            }
        }
        previousFlush?.let { (ruleId, oldDate, delta) ->
            withContext(NonCancellable) {
                repository.recordUsageDelta(ruleId, oldDate, delta)
            }
        }
        if (rolledOver) {
            withContext(NonCancellable) {
                repository.pruneOldUsage(today)
            }
        }
    }

    fun shutdown() {
        synchronized(sessionLock) {
            tickerJob?.cancel()
            tickerJob = null
            activeRuleId = null
            pendingUnflushedSeconds = 0
        }
    }

    private fun startOrContinueSession(
        ruleId: Long,
        targetType: TargetType,
        targetDisplay: String,
        today: LocalDate,
    ) {
        var flushOldRule: Triple<Long, LocalDate, Int>? = null
        synchronized(sessionLock) {
            val nowElapsed = timeProvider.elapsedRealtimeMs()
            val previousRuleId = activeRuleId
            if (previousRuleId != null && previousRuleId != ruleId) {
                foldElapsedLocked(previousRuleId, nowElapsed)
                if (pendingUnflushedSeconds > 0) {
                    flushOldRule = Triple(previousRuleId, activeDate, pendingUnflushedSeconds)
                    pendingUnflushedSeconds = 0
                }
            }
            if (activeRuleId != ruleId) {
                activeRuleId = ruleId
                activeTargetType = targetType
                activeTargetDisplay = targetDisplay
                activeDate = today
                lastTickElapsedMs = nowElapsed
            } else {
                activeTargetType = targetType
                activeTargetDisplay = targetDisplay
            }
            if (tickerJob?.isActive != true) {
                tickerJob = scope.launch { runTickerLoop() }
            }
        }

        flushOldRule?.let { (oldRuleId, oldDate, delta) ->
            scope.launch {
                withContext(NonCancellable) {
                    repository.recordUsageDelta(oldRuleId, oldDate, delta)
                }
            }
        }
    }

    private suspend fun runTickerLoop() {
        while (scope.isActive) {
            delay(1_000L)
            if (!isScreenInteractive()) {
                pauseAndFlushSession()
                return
            }

            val nowElapsed = timeProvider.elapsedRealtimeMs()
            val today = timeProvider.today()
            handleDateRolloverIfNeeded(today)

            var ruleIdSnapshot: Long? = null
            var targetTypeSnapshot: TargetType? = null
            var targetDisplaySnapshot = ""
            var flushDelta = 0

            synchronized(sessionLock) {
                val currentRuleId = activeRuleId ?: return
                foldElapsedLocked(currentRuleId, nowElapsed)
                ruleIdSnapshot = currentRuleId
                targetTypeSnapshot = activeTargetType
                targetDisplaySnapshot = activeTargetDisplay
                if (pendingUnflushedSeconds >= FLUSH_INTERVAL_SECONDS) {
                    flushDelta = pendingUnflushedSeconds
                    pendingUnflushedSeconds = 0
                }
            }

            val ruleId = ruleIdSnapshot ?: return
            val rule = rulesSnapshot.firstOrNull { it.rule.id == ruleId } ?: run {
                pauseAndFlushSession()
                return
            }
            if (!rule.rule.isEnabled) {
                pauseAndFlushSession()
                return
            }

            if (flushDelta > 0) {
                withContext(NonCancellable) {
                    repository.recordUsageDelta(ruleId, today, flushDelta)
                }
            }

            val currentUsage = repository.getOrCreateUsage(ruleId, today)
            val totalUsedSeconds = currentUsage.usedSeconds + synchronized(sessionLock) { pendingUnflushedSeconds }
            val limitMinutes = ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek)

            if (isLimitReached(limitMinutes, totalUsedSeconds)) {
                pauseAndFlushSession()
                onEnforceBlock(
                    rule,
                    targetTypeSnapshot ?: TargetType.APP,
                    targetDisplaySnapshot,
                    totalUsedSeconds,
                    limitMinutes,
                )
                return
            }

            checkAndSendWarnings(
                rule = rule,
                usage = currentUsage.copy(usedSeconds = totalUsedSeconds),
                limitMinutes = limitMinutes,
                today = today,
            )
        }
    }

    private fun foldElapsedLocked(ruleId: Long, nowElapsedMs: Long) {
        val deltaMs = (nowElapsedMs - lastTickElapsedMs).coerceIn(0L, MAX_TICK_STEP_MS)
        lastTickElapsedMs = nowElapsedMs
        val accumulatedMs = (remainderMsByRule[ruleId] ?: 0L) + deltaMs
        val wholeSeconds = (accumulatedMs / 1_000L).toInt()
        remainderMsByRule[ruleId] = accumulatedMs % 1_000L
        if (wholeSeconds > 0) {
            pendingUnflushedSeconds += wholeSeconds
        }
    }

    private suspend fun checkAndSendWarnings(
        rule: RuleWithDetails,
        usage: DailyUsageEntity,
        limitMinutes: Int,
        today: LocalDate,
    ) {
        if (limitMinutes <= 0) return
        val remainingSeconds = (limitMinutes * 60) - usage.usedSeconds

        if (limitMinutes > 5 && remainingSeconds in 61..300 && !usage.warning5mSent) {
            repository.markWarning5mSent(rule.rule.id, today)
            notificationHelper.showWarningNotification(rule.rule.id, rule.rule.name, 5)
        }
        if (limitMinutes > 1 && remainingSeconds in 1..60 && !usage.warning1mSent) {
            repository.markWarning1mSent(rule.rule.id, today)
            notificationHelper.showWarningNotification(rule.rule.id, rule.rule.name, 1)
        }
    }

    private fun isLimitReached(limitMinutes: Int, usedSeconds: Int): Boolean = when {
        limitMinutes == LimitValues.NO_LIMIT -> false
        limitMinutes <= LimitValues.ALWAYS_BLOCKED -> true
        else -> usedSeconds >= limitMinutes * 60
    }

    companion object {
        private const val FLUSH_INTERVAL_SECONDS = 10
        private const val MAX_TICK_STEP_MS = 5_000L
    }
}
