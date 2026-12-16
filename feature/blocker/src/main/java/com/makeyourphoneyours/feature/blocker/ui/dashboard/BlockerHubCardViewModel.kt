package com.makeyourphoneyours.feature.blocker.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class BlockerHubCardUiState(
    val activeRulesCount: Int = 0,
    val totalRulesCount: Int = 0,
    val blockedTodayCount: Int = 0,
    val totalUsedSecondsToday: Int = 0,
)

@HiltViewModel
class BlockerHubCardViewModel @Inject constructor(
    repository: BlockerRepository,
    timeProvider: TimeProvider,
) : ViewModel() {

    private val today = timeProvider.today()

    val uiState: StateFlow<BlockerHubCardUiState> = combine(
        repository.observeAllRules(),
        repository.observeUsageForDate(today),
    ) { rules, usages ->
        val usageMap = usages.associateBy { it.ruleId }
        val activeRules = rules.filter { it.rule.isEnabled }
        val dayOfWeek = today.dayOfWeek
        val blockedCount = activeRules.count { rule ->
            val limit = ScheduleResolver.effectiveLimitForDay(rule, dayOfWeek)
            val used = usageMap[rule.rule.id]?.usedSeconds ?: 0
            limit == LimitValues.ALWAYS_BLOCKED || (limit > 0 && used >= limit * 60)
        }
        BlockerHubCardUiState(
            activeRulesCount = activeRules.size,
            totalRulesCount = rules.size,
            blockedTodayCount = blockedCount,
            totalUsedSecondsToday = usages.sumOf { it.usedSeconds },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BlockerHubCardUiState(),
    )
}
