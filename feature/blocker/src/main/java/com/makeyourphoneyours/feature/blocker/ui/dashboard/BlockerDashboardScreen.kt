package com.makeyourphoneyours.feature.blocker.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeyourphoneyours.core.common.DurationFormatters
import com.makeyourphoneyours.core.ui.components.ProgressMetricBar
import com.makeyourphoneyours.core.ui.components.StatusChip
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.service.UsageMonitorService
import com.makeyourphoneyours.feature.blocker.ui.patience.PatienceGateDialog
import com.makeyourphoneyours.feature.blocker.ui.permissions.PermissionChecker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockerDashboardScreen(
    onBack: () -> Unit,
    onAddRule: () -> Unit,
    onOpenRuleDetail: (Long) -> Unit,
    onOpenWebsite: (Long, String) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BlockerDashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionStatus by remember { mutableStateOf(PermissionChecker.check(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                UsageMonitorService.startIfPermitted(context)
                permissionStatus = PermissionChecker.check(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    state.pendingToggleGate?.let { gate ->
        PatienceGateDialog(
            totalSeconds = gate.waitSeconds,
            reasons = gate.reasons,
            confirmLabel = "Pause Rule",
            onConfirm = viewModel::confirmPendingToggle,
            onCancel = viewModel::cancelPendingToggle,
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("App & Web Blocker") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenPermissions) {
                        Icon(Icons.Outlined.Security, contentDescription = "Permissions")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Blocker Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddRule,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add Rule") },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!permissionStatus.allRequiredGranted) {
                item {
                    OutlinedCard(
                        onClick = onOpenPermissions,
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Permissions required for blocking",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Enable Usage Access and Display Over Other Apps to track and block apps safely with Google Pay.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = onOpenPermissions) {
                                Text("Fix")
                            }
                        }
                    }
                }
            }

            if (state.rules.isEmpty()) {
                item {
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No rules yet",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Add an app (like Instagram), a website (like instagram.com), or group multiple apps and websites under one shared daily timer.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = state.rules,
                    key = { it.ruleWithDetails.rule.id },
                ) { item ->
                    DashboardRuleCard(
                        item = item,
                        onOpen = { onOpenRuleDetail(item.ruleWithDetails.rule.id) },
                        onOpenWebsite = { domain -> onOpenWebsite(item.ruleWithDetails.rule.id, domain) },
                        onToggle = { enabled -> viewModel.onToggleRule(item.ruleWithDetails, enabled) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardRuleCard(
    item: DashboardRuleItem,
    onOpen: () -> Unit,
    onOpenWebsite: (String) -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val rule = item.ruleWithDetails.rule
    val targets = item.ruleWithDetails.targets
    val targetsSummary = when {
        targets.isEmpty() -> "No targets"
        targets.size <= 2 -> targets.joinToString(" • ") { it.displayName }
        else -> "${targets.take(2).joinToString(" • ") { it.displayName }} +${targets.size - 2} more"
    }

    ElevatedCard(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = targetsSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = onToggle,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(
                    text = "Today: ${DurationFormatters.formatLimitMinutes(item.todayLimitMinutes)}",
                )
                if (!rule.isEnabled) {
                    StatusChip(
                        text = "Paused",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (item.isBlockedNow) {
                    StatusChip(
                        text = "Blocked",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            when {
                item.todayLimitMinutes == LimitValues.NO_LIMIT -> {
                    Text(
                        text = "Used today: ${DurationFormatters.formatUsedSeconds(item.usedSecondsToday)} • No Limit today",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item.todayLimitMinutes == LimitValues.ALWAYS_BLOCKED -> {
                    ProgressMetricBar(
                        progress = 1f,
                        leftLabel = "Always blocked today",
                        rightLabel = if (rule.isEnabled) "Blocked" else "Paused",
                        isExceeded = rule.isEnabled,
                    )
                }
                else -> {
                    ProgressMetricBar(
                        progress = item.progressFraction,
                        leftLabel = "${DurationFormatters.formatUsedSeconds(item.usedSecondsToday)} used",
                        rightLabel = if (item.remainingSeconds == 0) {
                            "0s left"
                        } else {
                            DurationFormatters.formatRemainingSeconds(item.remainingSeconds)
                        },
                        isWarning = item.remainingSeconds in 1..300,
                        isExceeded = item.remainingSeconds == 0,
                    )
                }
            }

            val websiteTargets = targets.filter { it.targetType == TargetType.WEBSITE }
            if (websiteTargets.isNotEmpty()) {
                Spacer(modifier = Modifier.size(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    websiteTargets.forEach { webTarget ->
                        AssistChip(
                            onClick = { onOpenWebsite(webTarget.identifier) },
                            label = { Text("Open ${webTarget.displayName}") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = null,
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
