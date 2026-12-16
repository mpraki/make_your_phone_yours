package com.makeyourphoneyours.feature.blocker.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeyourphoneyours.core.common.DomainNormalizer
import com.makeyourphoneyours.core.common.DurationFormatters
import com.makeyourphoneyours.feature.blocker.data.apps.InstalledAppInfo
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.ui.patience.PatienceGateDialog
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditorScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RuleEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showAppPicker by remember { mutableStateOf(false) }
    var showWebsiteDialog by remember { mutableStateOf(false) }
    var editingDay by remember { mutableStateOf<DayOfWeek?>(null) }

    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) onBack()
    }

    state.pendingRuleSave?.let { pending ->
        PatienceGateDialog(
            totalSeconds = pending.waitSeconds,
            reasons = pending.reasons,
            confirmLabel = "Save Loosened Limit",
            onConfirm = viewModel::confirmPendingSave,
            onCancel = viewModel::cancelPendingSave,
        )
    }

    if (showAppPicker) {
        AppPickerDialog(
            apps = state.installedApps,
            selectedPackages = state.targets
                .filter { it.targetType == TargetType.APP }
                .map { it.identifier }
                .toSet(),
            assignedAppOwnerMap = state.assignedAppOwnerMap,
            onSelectApp = { app ->
                viewModel.addAppTarget(app)
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false },
        )
    }

    if (showWebsiteDialog) {
        AddWebsiteDialog(
            onAdd = { raw ->
                if (viewModel.addWebsiteTarget(raw)) {
                    showWebsiteDialog = false
                }
            },
            onDismiss = { showWebsiteDialog = false },
        )
    }

    editingDay?.let { day ->
        val currentLimit = state.dayLimits[day.value] ?: state.defaultLimitMinutes
        DayLimitPickerDialog(
            day = day,
            initialLimit = currentLimit,
            onConfirm = { newLimit ->
                viewModel.updateDayLimit(day.value, newLimit)
                editingDay = null
            },
            onDismiss = { editingDay = null },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(if (state.isEditMode) "Edit Rule" else "Create Rule") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::onSaveClicked) {
                        Text("Save")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            state.errorMessage?.let { error ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::updateName,
                    label = { Text("Rule or Group Name") },
                    placeholder = { Text("e.g. Instagram or Social Media") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Apps & Websites in this Rule", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Add one target for an individual timer, or combine apps & sites under one shared daily timer.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showAppPicker = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Add App")
                            }
                            OutlinedButton(
                                onClick = { showWebsiteDialog = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Add Website")
                            }
                        }

                        if (state.targets.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.targets.forEach { target ->
                                    InputChip(
                                        selected = true,
                                        onClick = { viewModel.removeTarget(target) },
                                        label = { Text(target.displayName) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (target.targetType == TargetType.APP) {
                                                    Icons.Outlined.Android
                                                } else {
                                                    Icons.Outlined.Language
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Remove ${target.displayName}",
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Same limit every day", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Turn off to customize each day (Mon–Sun)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = !state.useCustomDailySchedule,
                                onCheckedChange = { sameEveryDay ->
                                    viewModel.toggleCustomSchedule(!sameEveryDay)
                                },
                            )
                        }

                        if (!state.useCustomDailySchedule) {
                            DurationLimitPicker(
                                limitMinutes = state.defaultLimitMinutes,
                                onLimitChanged = viewModel::updateDefaultLimit,
                            )
                        } else {
                            DayOfWeek.entries.forEach { day ->
                                val dayLimit = state.dayLimits[day.value] ?: state.defaultLimitMinutes
                                Surface(
                                    onClick = { editingDay = day },
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = day.getDisplayName(TextStyle.FULL, Locale.US),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            text = DurationFormatters.formatLimitMinutes(dayLimit),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = viewModel::onSaveClicked,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.isEditMode) "Save Changes" else "Create Rule")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DurationLimitPicker(
    limitMinutes: Int,
    onLimitChanged: (Int) -> Unit,
) {
    val presets = listOf(0, 15, 30, 60, 120, 240, -1)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Daily allowance: ${DurationFormatters.formatLimitMinutes(limitMinutes)}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { preset ->
                FilterChip(
                    selected = limitMinutes == preset,
                    onClick = { onLimitChanged(preset) },
                    label = { Text(DurationFormatters.formatLimitMinutes(preset)) },
                )
            }
        }

        if (limitMinutes >= 0) {
            val steps = (LimitValues.MAX_TIMED_MINUTES / LimitValues.STEP_MINUTES) // 48 steps (0m .. 12h)
            val currentStep = if (limitMinutes == 0) 0 else (limitMinutes / LimitValues.STEP_MINUTES)
            Slider(
                value = currentStep.toFloat(),
                onValueChange = { raw ->
                    val stepped = raw.roundToInt().coerceIn(0, steps)
                    onLimitChanged(stepped * LimitValues.STEP_MINUTES)
                },
                valueRange = 0f..steps.toFloat(),
                steps = steps - 1,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val next = if (limitMinutes <= LimitValues.MIN_TIMED_MINUTES) {
                            LimitValues.ALWAYS_BLOCKED
                        } else {
                            limitMinutes - LimitValues.STEP_MINUTES
                        }
                        onLimitChanged(next)
                    },
                    enabled = limitMinutes > 0,
                ) {
                    Text("-15m")
                }
                Text(
                    text = "15m steps up to 12h",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        val next = (limitMinutes + LimitValues.STEP_MINUTES)
                            .coerceAtMost(LimitValues.MAX_TIMED_MINUTES)
                        onLimitChanged(next)
                    },
                    enabled = limitMinutes < LimitValues.MAX_TIMED_MINUTES,
                ) {
                    Text("+15m")
                }
            }
        }
    }
}

@Composable
private fun DayLimitPickerDialog(
    day: DayOfWeek,
    initialLimit: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(day, initialLimit) { mutableIntStateOf(initialLimit) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(day.getDisplayName(TextStyle.FULL, Locale.US)) },
        text = {
            DurationLimitPicker(
                limitMinutes = selected,
                onLimitChanged = { selected = it },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun AppPickerDialog(
    apps: List<InstalledAppInfo>,
    selectedPackages: Set<String>,
    assignedAppOwnerMap: Map<String, String>,
    onSelectApp: (InstalledAppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps else apps.filter {
            it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select an App") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search installed apps...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        val assignedTo = assignedAppOwnerMap[app.packageName]
                        val alreadyInThisRule = app.packageName in selectedPackages
                        val enabled = assignedTo == null && !alreadyInThisRule

                        Surface(
                            onClick = { if (enabled) onSelectApp(app) },
                            enabled = enabled,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (enabled) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                        },
                                    )
                                    val subtitle = when {
                                        alreadyInThisRule -> "Already added"
                                        assignedTo != null -> "In \"$assignedTo\""
                                        else -> app.packageName
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (enabled) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun AddWebsiteDialog(
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val normalizedPreview = remember(input) { DomainNormalizer.normalize(input) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Website") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Domain or URL") },
                    placeholder = { Text("e.g. instagram.com or music.youtube.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (normalizedPreview != null) {
                        "Will match: $normalizedPreview (and subdomains)"
                    } else {
                        "Enter a domain like x.com, reddit.com, or youtube.com"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (normalizedPreview != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(input) },
                enabled = normalizedPreview != null,
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
