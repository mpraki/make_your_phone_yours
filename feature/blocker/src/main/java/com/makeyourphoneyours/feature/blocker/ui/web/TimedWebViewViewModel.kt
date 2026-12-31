package com.makeyourphoneyours.feature.blocker.ui.web

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.DailyUsageEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import com.makeyourphoneyours.feature.blocker.service.NotificationHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TimedWebViewUiState(
    val ruleId: Long = 0L,
    val ruleName: String = "",
    val domain: String = "",
    val url: String = "",
    val isEnabled: Boolean = true,
    val todayLimitMinutes: Int = LimitValues.NO_LIMIT,
    val usedSecondsToday: Int = 0,
    val isLoaded: Boolean = false,
) {
    val remainingSeconds: Int
        get() = if (todayLimitMinutes > 0) {
            (todayLimitMinutes * 60 - usedSecondsToday).coerceAtLeast(0)
        } else {
            0
        }

    val isBlocked: Boolean
        get() = isLoaded && isEnabled && (
            todayLimitMinutes == LimitValues.ALWAYS_BLOCKED ||
                (todayLimitMinutes > 0 && usedSecondsToday >= todayLimitMinutes * 60)
            )
}

@HiltViewModel
class TimedWebViewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BlockerRepository,
    private val timeProvider: TimeProvider,
    private val notificationHelper: NotificationHelper,
) : ViewModel() {

    val ruleId: Long = savedStateHandle.get<Long>("ruleId") ?: 0L
    val domain: String = URLDecoder.decode(
        savedStateHandle.get<String>("domain").orEmpty(),
        StandardCharsets.UTF_8.name(),
    )

    private val pendingSeconds = MutableStateFlow(0)
    private val todayFlow = MutableStateFlow(timeProvider.today())

    @Volatile
    private var latestRule: RuleWithDetails? = null

    @Volatile
    private var latestDbUsage: DailyUsageEntity? = null

    private var activeDate: LocalDate = timeProvider.today()
    private var lastTickElapsedMs: Long = 0L
    private var remainderMs: Long = 0L
    private var tickerJob: Job? = null

    val uiState: StateFlow<TimedWebViewUiState> = combine(
        repository.observeRule(ruleId),
        repository.observeUsageForDate(timeProvider.today()),
        pendingSeconds,
        todayFlow,
    ) { rule, usages, pending, today ->
        latestRule = rule
        val dbUsage = usages.firstOrNull { it.ruleId == ruleId }
        latestDbUsage = dbUsage
        val limit = if (rule != null) ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek) else LimitValues.NO_LIMIT
        val used = (dbUsage?.usedSeconds ?: 0) + pending

        TimedWebViewUiState(
            ruleId = ruleId,
            ruleName = rule?.rule?.name ?: domain,
            domain = domain,
            url = "https://$domain",
            isEnabled = rule?.rule?.isEnabled ?: false,
            todayLimitMinutes = limit,
            usedSecondsToday = used,
            isLoaded = rule != null,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TimedWebViewUiState(ruleId = ruleId, domain = domain, url = "https://$domain"),
    )

    fun onForegroundChanged(inForeground: Boolean) {
        if (inForeground) {
            startTicker()
        } else {
            stopAndFlushTicker()
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        activeDate = timeProvider.today()
        todayFlow.value = activeDate
        lastTickElapsedMs = timeProvider.elapsedRealtimeMs()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val nowElapsed = timeProvider.elapsedRealtimeMs()
                val deltaMs = (nowElapsed - lastTickElapsedMs).coerceIn(0L, 5_000L)
                lastTickElapsedMs = nowElapsed

                val rule = latestRule ?: continue
                if (!rule.rule.isEnabled) continue

                val today = timeProvider.today()
                if (today != activeDate) {
                    flushPending(activeDate)
                    activeDate = today
                    todayFlow.value = today
                    remainderMs = 0L
                }

                val limitMinutes = ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek)
                val dbUsed = latestDbUsage?.usedSeconds ?: 0
                if (isLimitReached(limitMinutes, dbUsed + pendingSeconds.value)) {
                    flushPending(today)
                    return@launch
                }

                remainderMs += deltaMs
                val wholeSeconds = (remainderMs / 1_000L).toInt()
                if (wholeSeconds > 0) {
                    remainderMs %= 1_000L
                    pendingSeconds.value += wholeSeconds
                }

                val totalUsed = dbUsed + pendingSeconds.value
                if (limitMinutes > 0) {
                    val remaining = limitMinutes * 60 - totalUsed
                    val usage = latestDbUsage
                    if (limitMinutes > 5 && remaining in 61..300 && usage != null && !usage.warning5mSent) {
                        repository.markWarning5mSent(ruleId, today)
                        notificationHelper.showWarningNotification(ruleId, rule.rule.name, 5)
                    }
                    if (limitMinutes > 1 && remaining in 1..60 && usage != null && !usage.warning1mSent) {
                        repository.markWarning1mSent(ruleId, today)
                        notificationHelper.showWarningNotification(ruleId, rule.rule.name, 1)
                    }
                }

                if (pendingSeconds.value >= FLUSH_INTERVAL_SECONDS || isLimitReached(limitMinutes, totalUsed)) {
                    flushPending(today)
                    if (isLimitReached(limitMinutes, totalUsed)) {
                        return@launch
                    }
                }
            }
        }
    }

    private fun stopAndFlushTicker() {
        tickerJob?.cancel()
        tickerJob = null
        val dateToFlush = activeDate
        viewModelScope.launch {
            flushPending(dateToFlush)
        }
    }

    private suspend fun flushPending(date: LocalDate) {
        val delta = pendingSeconds.value
        if (delta <= 0) return
        pendingSeconds.value = 0
        withContext(NonCancellable) {
            repository.recordUsageDelta(ruleId, date, delta)
        }
    }

    private fun isLimitReached(limitMinutes: Int, usedSeconds: Int): Boolean = when {
        limitMinutes == LimitValues.NO_LIMIT -> false
        limitMinutes <= LimitValues.ALWAYS_BLOCKED -> true
        else -> usedSeconds >= limitMinutes * 60
    }

    override fun onCleared() {
        val dateToFlush = activeDate
        val delta = pendingSeconds.value
        pendingSeconds.value = 0
        tickerJob?.cancel()
        if (delta > 0) {
            // Fire-and-forget flush inside NonCancellable if ViewModel clears with pending seconds.
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                repository.recordUsageDelta(ruleId, dateToFlush, delta)
            }
        }
        super.onCleared()
    }

    companion object {
        private const val FLUSH_INTERVAL_SECONDS = 5
    }
}
