package com.makeyourphoneyours.feature.blocker.ui.detail

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeyourphoneyours.core.common.DurationFormatters
import com.makeyourphoneyours.core.ui.components.ProgressMetricBar
import com.makeyourphoneyours.core.ui.components.StatusChip
import com.makeyourphoneyours.feature.blocker.data.db.RuleTargetEntity
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.ui.patience.PatienceGateDialog
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleDetailScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpenWebsite: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RuleDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ruleWithDetails = state.ruleWithDetails

    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    state.pendingAction?.let { action ->
        val (reasons, label) = when (action) {
            is DetailPendingAction.ToggleEnabled -> action.reasons to "Pause Rule"
            is DetailPendingAction.DeleteRule -> action.reasons to "Delete Rule"
        }
        PatienceGateDialog(
            totalSeconds = state.patienceGateSeconds,
            reasons = reasons,
            confirmLabel = label,
            onConfirm = viewModel::confirmPendingAction,
            onCancel = viewModel::cancelPendingAction,
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(ruleWithDetails?.rule?.name ?: "Rule Detail") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (ruleWithDetails != null) {
                        IconButton(onClick = { onEdit(ruleWithDetails.rule.id) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit rule")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (ruleWithDetails == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
            ) {
                Text("Rule not found.", style = MaterialTheme.typography.bodyMedium)
            }
            return@Scaffold
        }

        val rule = ruleWithDetails.rule
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                            Column {
                                Text("Today's Usage", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Limit: ${DurationFormatters.formatLimitMinutes(state.todayLimitMinutes)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StatusChip(text = if (rule.isEnabled) "Active" else "Paused")
                                Switch(
                                    checked = rule.isEnabled,
                                    onCheckedChange = viewModel::onToggleEnabled,
                                )
                            }
                        }

                        when (state.todayLimitMinutes) {
                            LimitValues.NO_LIMIT -> {
                                Text(
                                    text = "${DurationFormatters.formatUsedSeconds(state.usedSecondsToday)} used today (No Limit)",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            LimitValues.ALWAYS_BLOCKED -> {
                                ProgressMetricBar(
                                    progress = 1f,
                                    leftLabel = "Always blocked today",
                                    rightLabel = if (rule.isEnabled) "Blocked" else "Paused",
                                    isExceeded = rule.isEnabled,
                                )
                            }
                            else -> {
                                val totalLimitSecs = state.todayLimitMinutes * 60
                                val remaining = (totalLimitSecs - state.usedSecondsToday).coerceAtLeast(0)
                                ProgressMetricBar(
                                    progress = state.usedSecondsToday.toFloat() / totalLimitSecs.toFloat(),
                                    leftLabel = "${DurationFormatters.formatUsedSeconds(state.usedSecondsToday)} used",
                                    rightLabel = if (remaining == 0) {
                                        "0s left"
                                    } else {
                                        DurationFormatters.formatRemainingSeconds(remaining)
                                    },
                                    isWarning = remaining in 1..300,
                                    isExceeded = remaining == 0,
                                )
                            }
                        }
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Targets (${ruleWithDetails.targets.size})", style = MaterialTheme.typography.titleMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ruleWithDetails.targets.forEach { target ->
                                TargetBadgeChip(
                                    target = target,
                                    onClick = if (target.targetType == TargetType.WEBSITE) {
                                        { onOpenWebsite(rule.id, target.identifier) }
                                    } else {
                                        null
                                    },
                                )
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
                        Text("Last 7 Days", style = MaterialTheme.typography.titleMedium)
                        SevenDayBarChart(bars = state.last7Days)
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (rule.useCustomDailySchedule) "Weekly Schedule (Custom)" else "Weekly Schedule (Same Every Day)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        DayOfWeek.entries.forEach { day ->
                            val limit = state.weeklyLimits[day] ?: rule.defaultLimitMinutes
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = day.getDisplayName(TextStyle.FULL, Locale.US),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = DurationFormatters.formatLimitMinutes(limit),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = viewModel::onRequestDelete,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Delete Rule")
                }
            }
        }
    }
}

@Composable
private fun TargetBadgeChip(
    target: RuleTargetEntity,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val appDrawable: Drawable? = remember(target.identifier, target.targetType) {
        if (target.targetType == TargetType.APP) {
            runCatching { context.packageManager.getApplicationIcon(target.identifier) }.getOrNull()
        } else {
            null
        }
    }
    val bitmap = remember(appDrawable) {
        appDrawable?.let { runCatching { it.toBitmap(48, 48).asImageBitmap() }.getOrNull() }
    }

    AssistChip(
        onClick = { onClick?.invoke() },
        enabled = onClick != null || target.targetType == TargetType.APP,
        label = {
            Text(
                if (target.targetType == TargetType.WEBSITE) {
                    "Open ${target.displayName}"
                } else {
                    target.displayName
                },
            )
        },
        leadingIcon = {
            when {
                bitmap != null -> Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                target.targetType == TargetType.APP -> Icon(
                    Icons.Outlined.Android,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                else -> Icon(
                    Icons.Outlined.Language,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
    )
}

@Composable
private fun SevenDayBarChart(bars: List<DailyHistoryBar>) {
    if (bars.isEmpty()) return

    val maxMinutes = max(
        30,
        bars.maxOf { bar ->
            val usedMins = (bar.usedSeconds + 59) / 60
            val limitMins = if (bar.limitMinutes > 0) bar.limitMinutes else 0
            max(usedMins, limitMins)
        },
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val limitLineColor = MaterialTheme.colorScheme.outline

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
        ) {
            val count = bars.size
            val slotWidth = size.width / count
            val barWidth = slotWidth * 0.45f

            bars.forEachIndexed { index, bar ->
                val centerX = slotWidth * index + slotWidth / 2f
                val left = centerX - barWidth / 2f

                // Track background
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = CornerRadius(12f, 12f),
                )

                val usedMins = bar.usedSeconds / 60f
                val usedRatio = (usedMins / maxMinutes.toFloat()).coerceIn(0f, 1f)
                val barHeight = size.height * usedRatio
                val exceeded = bar.limitMinutes == 0 || (bar.limitMinutes > 0 && bar.usedSeconds >= bar.limitMinutes * 60)

                if (barHeight > 0f) {
                    drawRoundRect(
                        color = if (exceeded) errorColor else primaryColor,
                        topLeft = Offset(left, size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(12f, 12f),
                    )
                }

                if (bar.limitMinutes > 0) {
                    val limitRatio = (bar.limitMinutes.toFloat() / maxMinutes.toFloat()).coerceIn(0f, 1f)
                    val lineY = size.height - (size.height * limitRatio)
                    drawLine(
                        color = limitLineColor,
                        start = Offset(left - 6f, lineY),
                        end = Offset(left + barWidth + 6f, lineY),
                        strokeWidth = 3f,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            bars.forEach { bar ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = bar.dayLabel,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = "${bar.usedSeconds / 60}m",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
