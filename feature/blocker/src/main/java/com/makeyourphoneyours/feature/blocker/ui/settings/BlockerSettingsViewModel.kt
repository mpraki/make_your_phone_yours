package com.makeyourphoneyours.feature.blocker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.domain.FrictionDecision
import com.makeyourphoneyours.feature.blocker.domain.LooseningDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PendingSettingsGate(
    val proposed: BlockerSettings,
    val waitSeconds: Int,
    val reasons: List<String>,
)

data class BlockerSettingsUiState(
    val settings: BlockerSettings = BlockerSettings(),
    val pendingGate: PendingSettingsGate? = null,
)

@HiltViewModel
class BlockerSettingsViewModel @Inject constructor(
    private val settingsDataStore: BlockerSettingsDataStore,
) : ViewModel() {

    private val pendingGate = MutableStateFlow<PendingSettingsGate?>(null)

    val uiState: StateFlow<BlockerSettingsUiState> = combine(
        settingsDataStore.settings,
        pendingGate,
    ) { settings, gate ->
        BlockerSettingsUiState(settings = settings, pendingGate = gate)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BlockerSettingsUiState(),
    )

    fun updatePatienceGateSeconds(newSeconds: Int) {
        val current = uiState.value.settings
        val proposed = current.copy(
            patienceGateSeconds = newSeconds.coerceIn(
                BlockerSettings.MIN_PATIENCE_GATE_SECONDS,
                BlockerSettings.MAX_PATIENCE_GATE_SECONDS,
            ),
        )
        applyOrGate(current, proposed)
    }

    fun updateSelfControlGuard(enabled: Boolean) {
        val current = uiState.value.settings
        val proposed = current.copy(selfControlGuardEnabled = enabled)
        applyOrGate(current, proposed)
    }

    private fun applyOrGate(current: BlockerSettings, proposed: BlockerSettings) {
        if (current == proposed) return
        when (val decision = LooseningDetector.evaluateSettingsChange(current, proposed)) {
            FrictionDecision.Instant -> {
                viewModelScope.launch {
                    settingsDataStore.updateSettings(proposed)
                }
            }
            is FrictionDecision.RequiresPatienceGate -> {
                pendingGate.value = PendingSettingsGate(
                    proposed = proposed,
                    waitSeconds = current.patienceGateSeconds,
                    reasons = decision.reasons,
                )
            }
        }
    }

    fun confirmPendingChange() {
        val gate = pendingGate.value ?: return
        pendingGate.value = null
        viewModelScope.launch {
            settingsDataStore.updateSettings(gate.proposed)
        }
    }

    fun cancelPendingChange() {
        pendingGate.value = null
    }
}
