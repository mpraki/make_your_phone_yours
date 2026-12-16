package com.makeyourphoneyours.feature.blocker.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.FrictionDecision
import com.makeyourphoneyours.feature.blocker.domain.LooseningDetector
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DailyHistoryBar(
    val date: LocalDate,
    val dayLabel: String,
    val usedSeconds: Int,
    val limitMinutes: Int,
)

sealed interface DetailPendingAction {
    data class ToggleEnabled(val newEnabled: Boolean, val reasons: List<String>) : DetailPendingAction
    data class DeleteRule(val reasons: List<String>) : DetailPendingAction
}

data class RuleDetailUiState(
    val ruleWithDetails: RuleWithDetails? = null,
    val todayLimitMinutes: Int = 0,
    val usedSecondsToday: Int = 0,
    val weeklyLimits: Map<DayOfWeek, Int> = emptyMap(),
    val last7Days: List<DailyHistoryBar> = emptyList(),
    val patienceGateSeconds: Int = 120,
    val pendingAction: DetailPendingAction? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class RuleDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BlockerRepository,
    settingsDataStore: BlockerSettingsDataStore,
    timeProvider: TimeProvider,
) : ViewModel() {

    private val ruleId: Long = savedStateHandle.get<Long>("ruleId") ?: 0L
    private val today = timeProvider.today()

    private val pendingAction = MutableStateFlow<DetailPendingAction?>(null)
    private val deleted = MutableStateFlow(false)

    val uiState: StateFlow<RuleDetailUiState> = combine(
        repository.observeRule(ruleId),
        repository.observeUsageForLastDays(ruleId, days = 7, today = today),
        settingsDataStore.settings,
        pendingAction,
        deleted,
    ) { rule, usages, settings, pending, isDeleted ->
        val usageByDate = usages.associateBy { it.dateIso }
        val bars = (6 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            val limit = if (rule != null) ScheduleResolver.effectiveLimitForDay(rule, date.dayOfWeek) else 0
            DailyHistoryBar(
                date = date,
                dayLabel = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US),
                usedSeconds = usageByDate[date.toString()]?.usedSeconds ?: 0,
                limitMinutes = limit,
            )
        }

        RuleDetailUiState(
            ruleWithDetails = rule,
            todayLimitMinutes = if (rule != null) ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek) else 0,
            usedSecondsToday = usageByDate[today.toString()]?.usedSeconds ?: 0,
            weeklyLimits = if (rule != null) ScheduleResolver.effectiveLimitsByDay(rule) else emptyMap(),
            last7Days = bars,
            patienceGateSeconds = settings.patienceGateSeconds,
            pendingAction = pending,
            deleted = isDeleted,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RuleDetailUiState(),
    )

    fun onToggleEnabled(newEnabled: Boolean) {
        val rule = uiState.value.ruleWithDetails ?: return
        when (val decision = LooseningDetector.evaluateRuleToggle(rule, newEnabled)) {
            FrictionDecision.Instant -> {
                viewModelScope.launch {
                    repository.setRuleEnabled(rule.rule.id, newEnabled)
                }
            }
            is FrictionDecision.RequiresPatienceGate -> {
                pendingAction.value = DetailPendingAction.ToggleEnabled(newEnabled, decision.reasons)
            }
        }
    }

    fun onRequestDelete() {
        val rule = uiState.value.ruleWithDetails ?: return
        val decision = LooseningDetector.evaluateRuleDelete(rule)
        if (decision is FrictionDecision.RequiresPatienceGate) {
            pendingAction.value = DetailPendingAction.DeleteRule(decision.reasons)
        }
    }

    fun confirmPendingAction() {
        val action = pendingAction.value ?: return
        pendingAction.value = null
        viewModelScope.launch {
            when (action) {
                is DetailPendingAction.ToggleEnabled -> {
                    repository.setRuleEnabled(ruleId, action.newEnabled)
                }
                is DetailPendingAction.DeleteRule -> {
                    repository.deleteRule(ruleId)
                    deleted.value = true
                }
            }
        }
    }

    fun cancelPendingAction() {
        pendingAction.value = null
    }
}
