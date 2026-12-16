package com.makeyourphoneyours.feature.blocker.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeyourphoneyours.core.common.DomainNormalizer
import com.makeyourphoneyours.feature.blocker.data.apps.InstalledAppInfo
import com.makeyourphoneyours.feature.blocker.data.apps.InstalledAppsProvider
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.data.repository.ProposedRule
import com.makeyourphoneyours.feature.blocker.data.repository.TargetDraft
import com.makeyourphoneyours.feature.blocker.domain.FrictionDecision
import com.makeyourphoneyours.feature.blocker.domain.LooseningDetector
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingRuleSave(
    val proposedRule: ProposedRule,
    val reasons: List<String>,
    val waitSeconds: Int,
)

data class RuleEditorUiState(
    val isEditMode: Boolean = false,
    val isLoading: Boolean = true,
    val name: String = "",
    val isEnabled: Boolean = true,
    val useCustomDailySchedule: Boolean = false,
    val defaultLimitMinutes: Int = 30,
    val dayLimits: Map<Int, Int> = DayOfWeek.entries.associate { it.value to 30 },
    val targets: List<TargetDraft> = emptyList(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val assignedAppOwnerMap: Map<String, String> = emptyMap(),
    val assignedWebsiteOwnerMap: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val pendingRuleSave: PendingRuleSave? = null,
    val savedSuccessfully: Boolean = false,
)

@HiltViewModel
class RuleEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BlockerRepository,
    private val settingsDataStore: BlockerSettingsDataStore,
    private val installedAppsProvider: InstalledAppsProvider,
) : ViewModel() {

    private val editingRuleId: Long = savedStateHandle.get<Long>("ruleId") ?: 0L
    private var existingRule: RuleWithDetails? = null

    private val _uiState = MutableStateFlow(RuleEditorUiState(isEditMode = editingRuleId > 0L))
    val uiState: StateFlow<RuleEditorUiState> = _uiState.asStateFlow()

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val allRules = repository.observeAllRules().first()
            val apps = installedAppsProvider.getLaunchableApps()

            val loaded = if (editingRuleId > 0L) {
                allRules.firstOrNull { it.rule.id == editingRuleId }
            } else {
                null
            }
            existingRule = loaded

            val appOwners = mutableMapOf<String, String>()
            val webOwners = mutableMapOf<String, String>()
            allRules.forEach { rule ->
                if (rule.rule.id != editingRuleId) {
                    rule.targets.forEach { target ->
                        when (target.targetType) {
                            TargetType.APP -> appOwners[target.identifier] = rule.rule.name
                            TargetType.WEBSITE -> webOwners[target.identifier] = rule.rule.name
                        }
                    }
                }
            }

            if (loaded != null) {
                val resolvedDays = DayOfWeek.entries.associate { day ->
                    day.value to ScheduleResolver.effectiveLimitForDay(loaded, day)
                }
                _uiState.update {
                    it.copy(
                        isEditMode = true,
                        isLoading = false,
                        name = loaded.rule.name,
                        isEnabled = loaded.rule.isEnabled,
                        useCustomDailySchedule = loaded.rule.useCustomDailySchedule,
                        defaultLimitMinutes = loaded.rule.defaultLimitMinutes,
                        dayLimits = resolvedDays,
                        targets = loaded.targets.map { target ->
                            TargetDraft(target.targetType, target.identifier, target.displayName)
                        },
                        installedApps = apps,
                        assignedAppOwnerMap = appOwners,
                        assignedWebsiteOwnerMap = webOwners,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isEditMode = false,
                        isLoading = false,
                        installedApps = apps,
                        assignedAppOwnerMap = appOwners,
                        assignedWebsiteOwnerMap = webOwners,
                    )
                }
            }
        }
    }

    fun updateName(name: String) {
        _uiState.update { it.copy(name = name, errorMessage = null) }
    }

    fun toggleCustomSchedule(useCustom: Boolean) {
        _uiState.update { current ->
            val updatedDayLimits = if (useCustom && !current.useCustomDailySchedule) {
                DayOfWeek.entries.associate { it.value to current.defaultLimitMinutes }
            } else {
                current.dayLimits
            }
            current.copy(
                useCustomDailySchedule = useCustom,
                dayLimits = updatedDayLimits,
                errorMessage = null,
            )
        }
    }

    fun updateDefaultLimit(limitMinutes: Int) {
        val valid = LimitValues.coerceToValidLimit(limitMinutes)
        _uiState.update { it.copy(defaultLimitMinutes = valid, errorMessage = null) }
    }

    fun updateDayLimit(dayOfWeek: Int, limitMinutes: Int) {
        val valid = LimitValues.coerceToValidLimit(limitMinutes)
        _uiState.update { current ->
            current.copy(
                dayLimits = current.dayLimits.toMutableMap().apply { put(dayOfWeek, valid) },
                errorMessage = null,
            )
        }
    }

    fun addAppTarget(app: InstalledAppInfo) {
        _uiState.update { current ->
            if (current.assignedAppOwnerMap.containsKey(app.packageName)) {
                return@update current.copy(
                    errorMessage = "${app.appName} is already in \"${current.assignedAppOwnerMap[app.packageName]}\".",
                )
            }
            val alreadyPresent = current.targets.any {
                it.targetType == TargetType.APP && it.identifier == app.packageName
            }
            if (alreadyPresent) return@update current

            val updatedTargets = current.targets + TargetDraft(
                targetType = TargetType.APP,
                identifier = app.packageName,
                displayName = app.appName,
            )
            val suggestedName = if (current.name.isBlank()) app.appName else current.name
            current.copy(
                name = suggestedName,
                targets = updatedTargets,
                errorMessage = null,
            )
        }
    }

    fun addWebsiteTarget(rawDomain: String): Boolean {
        val normalized = DomainNormalizer.normalize(rawDomain)
        if (normalized == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid website domain (e.g. instagram.com).") }
            return false
        }
        val state = _uiState.value
        val existingOwner = state.assignedWebsiteOwnerMap[normalized]
        if (existingOwner != null) {
            _uiState.update { it.copy(errorMessage = "$normalized is already in \"$existingOwner\".") }
            return false
        }
        if (state.targets.any { it.targetType == TargetType.WEBSITE && it.identifier == normalized }) {
            _uiState.update { it.copy(errorMessage = "$normalized is already added.") }
            return false
        }

        _uiState.update { current ->
            val updatedTargets = current.targets + TargetDraft(
                targetType = TargetType.WEBSITE,
                identifier = normalized,
                displayName = normalized,
            )
            val suggestedName = if (current.name.isBlank()) normalized else current.name
            current.copy(
                name = suggestedName,
                targets = updatedTargets,
                errorMessage = null,
            )
        }
        return true
    }

    fun removeTarget(target: TargetDraft) {
        _uiState.update { current ->
            current.copy(
                targets = current.targets.filterNot {
                    it.targetType == target.targetType && it.identifier == target.identifier
                },
                errorMessage = null,
            )
        }
    }

    fun onSaveClicked() {
        val state = _uiState.value
        if (state.targets.isEmpty()) {
            val message = if (state.isEditMode) {
                "A rule must keep at least 1 target. To remove all targets, delete the rule from its detail screen."
            } else {
                "Select at least 1 app or website."
            }
            _uiState.update { it.copy(errorMessage = message) }
            return
        }

        val resolvedName = state.name.trim().ifBlank {
            state.targets.first().displayName
        }

        val proposed = ProposedRule(
            existingId = editingRuleId,
            name = resolvedName,
            isEnabled = state.isEnabled,
            useCustomDailySchedule = state.useCustomDailySchedule,
            defaultLimitMinutes = state.defaultLimitMinutes,
            targets = state.targets,
            daySchedules = state.dayLimits,
        )

        when (val decision = LooseningDetector.evaluateRuleSave(existingRule, proposed)) {
            FrictionDecision.Instant -> {
                persistRule(proposed)
            }
            is FrictionDecision.RequiresPatienceGate -> {
                viewModelScope.launch {
                    val waitSeconds = settingsDataStore.settings.first().patienceGateSeconds
                    _uiState.update {
                        it.copy(
                            pendingRuleSave = PendingRuleSave(
                                proposedRule = proposed,
                                reasons = decision.reasons,
                                waitSeconds = waitSeconds,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun confirmPendingSave() {
        val pending = _uiState.value.pendingRuleSave ?: return
        _uiState.update { it.copy(pendingRuleSave = null) }
        persistRule(pending.proposedRule)
    }

    fun cancelPendingSave() {
        _uiState.update { it.copy(pendingRuleSave = null) }
    }

    private fun persistRule(proposed: ProposedRule) {
        viewModelScope.launch {
            runCatching {
                repository.saveRule(proposed)
            }.onSuccess {
                _uiState.update { it.copy(savedSuccessfully = true) }
            }.onFailure { throwable ->
                _uiState.update {
                    it.copy(errorMessage = throwable.localizedMessage ?: "Failed to save rule.")
                }
            }
        }
    }
}
