package com.makeyourphoneyours.feature.blocker.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.FrictionDecision
import com.makeyourphoneyours.feature.blocker.domain.LooseningDetector
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardRuleItem(
    val ruleWithDetails: RuleWithDetails,
    val todayLimitMinutes: Int,
    val usedSecondsToday: Int,
) {
    val isBlockedNow: Boolean
        get() = ruleWithDetails.rule.isEnabled && (
            todayLimitMinutes == LimitValues.ALWAYS_BLOCKED ||
                (todayLimitMinutes > 0 && usedSecondsToday >= todayLimitMinutes * 60)
            )

    val progressFraction: Float
        get() = when {
            todayLimitMinutes == LimitValues.ALWAYS_BLOCKED -> 1f
            todayLimitMinutes <= 0 -> 0f
            else -> (usedSecondsToday.toFloat() / (todayLimitMinutes * 60f)).coerceIn(0f, 1f)
        }

    val remainingSeconds: Int
        get() = if (todayLimitMinutes > 0) {
            (todayLimitMinutes * 60 - usedSecondsToday).coerceAtLeast(0)
        } else {
            0
        }
}

data class PendingToggleGate(
    val rule: RuleWithDetails,
    val newEnabled: Boolean,
    val waitSeconds: Int,
    val reasons: List<String>,
)

data class BlockerDashboardUiState(
    val rules: List<DashboardRuleItem> = emptyList(),
    val patienceGateSeconds: Int = 120,
    val pendingToggleGate: PendingToggleGate? = null,
)

@HiltViewModel
class BlockerDashboardViewModel @Inject constructor(
    private val repository: BlockerRepository,
    settingsDataStore: BlockerSettingsDataStore,
    timeProvider: TimeProvider,
) : ViewModel() {

    private val today = timeProvider.today()
    private val pendingToggle = MutableStateFlow<PendingToggleGate?>(null)

    val uiState: StateFlow<BlockerDashboardUiState> = combine(
        repository.observeAllRules(),
        repository.observeUsageForDate(today),
        settingsDataStore.settings,
        pendingToggle,
    ) { rules, usages, settings, gate ->
        val usageMap = usages.associateBy { it.ruleId }
        val dayOfWeek = today.dayOfWeek
        val items = rules.map { rule ->
            DashboardRuleItem(
                ruleWithDetails = rule,
                todayLimitMinutes = ScheduleResolver.effectiveLimitForDay(rule, dayOfWeek),
                usedSecondsToday = usageMap[rule.rule.id]?.usedSeconds ?: 0,
            )
        }
        BlockerDashboardUiState(
            rules = items,
            patienceGateSeconds = settings.patienceGateSeconds,
            pendingToggleGate = gate,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BlockerDashboardUiState(),
    )

    fun onToggleRule(rule: RuleWithDetails, newEnabled: Boolean) {
        when (val decision = LooseningDetector.evaluateRuleToggle(rule, newEnabled)) {
            FrictionDecision.Instant -> {
                viewModelScope.launch {
                    repository.setRuleEnabled(rule.rule.id, newEnabled)
                }
            }
            is FrictionDecision.RequiresPatienceGate -> {
                pendingToggle.value = PendingToggleGate(
                    rule = rule,
                    newEnabled = newEnabled,
                    waitSeconds = uiState.value.patienceGateSeconds,
                    reasons = decision.reasons,
                )
            }
        }
    }

    fun confirmPendingToggle() {
        val gate = pendingToggle.value ?: return
        pendingToggle.value = null
        viewModelScope.launch {
            repository.setRuleEnabled(gate.rule.rule.id, gate.newEnabled)
        }
    }

    fun cancelPendingToggle() {
        pendingToggle.value = null
    }
}
