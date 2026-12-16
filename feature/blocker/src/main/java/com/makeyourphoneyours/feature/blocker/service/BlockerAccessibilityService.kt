package com.makeyourphoneyours.feature.blocker.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.makeyourphoneyours.core.common.DispatcherProvider
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.DailyUsageEntity
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.model.LimitValues
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.MatchedRuleTarget
import com.makeyourphoneyours.feature.blocker.domain.ScheduleResolver
import com.makeyourphoneyours.feature.blocker.domain.TargetMatcher
import com.makeyourphoneyours.feature.blocker.ui.overlay.BlockedActivity
import com.makeyourphoneyours.feature.blocker.ui.overlay.PatienceGateActivity
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@AndroidEntryPoint
class BlockerAccessibilityService : AccessibilityService() {

    @Inject lateinit var repository: BlockerRepository
    @Inject lateinit var settingsDataStore: BlockerSettingsDataStore
    @Inject lateinit var timeProvider: TimeProvider
    @Inject lateinit var dispatchers: DispatcherProvider
    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var settingsUnlockManager: SettingsUnlockManager

    private val serviceScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.io) }
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }

    @Volatile
    private var rulesSnapshot: List<RuleWithDetails> = emptyList()

    @Volatile
    private var settingsSnapshot: BlockerSettings = BlockerSettings()

    private val sessionLock = Any()
    private var activeRuleId: Long? = null
    private var activeTargetType: TargetType? = null
    private var activeTargetDisplay: String = ""
    private var activeDate: LocalDate = LocalDate.now()
    private var pendingUnflushedSeconds: Int = 0
    private var lastTickElapsedMs: Long = 0L
    private var remainderMs: Long = 0L
    private var tickerJob: Job? = null

    private var lastBlockedLaunchElapsedMs: Long = 0L
    private var lastBlockedRuleId: Long = -1L
    private var lastGuardLaunchElapsedMs: Long = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    serviceScope.launch { pauseAndFlushSession() }
                }
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_DATE_CHANGED -> {
                    serviceScope.launch {
                        handleDateRolloverIfNeeded(timeProvider.today())
                        evaluateForegroundWindows()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannel()

        serviceScope.launch {
            repository.observeAllRules().collect { rules ->
                rulesSnapshot = rules
                evaluateForegroundWindows()
            }
        }
        serviceScope.launch {
            settingsDataStore.settings.collect { settings ->
                settingsSnapshot = settings
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        registerReceiver(systemReceiver, filter)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope.launch {
            repository.pruneOldUsage(timeProvider.today())
            evaluateForegroundWindows()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }
        serviceScope.launch {
            evaluateForegroundWindows()
        }
    }

    override fun onInterrupt() {
        serviceScope.launch { pauseAndFlushSession() }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(systemReceiver) }
        tickerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun evaluateForegroundWindows() {
        if (!powerManager.isInteractive) {
            pauseAndFlushSession()
            return
        }

        val activeWindows = runCatching { windows.orEmpty() }.getOrDefault(emptyList())
        val appRoots = activeWindows
            .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root }
            .ifEmpty { listOfNotNull(rootInActiveWindow) }

        val foregroundPackages = appRoots.mapNotNull { it.packageName?.toString() }.distinct()
        if (foregroundPackages.any { it == packageName }) {
            // Do not count usage or guard while Make Your Phone Yours itself is in front.
            pauseAndFlushSession()
            return
        }

        // 1. Optional Self-Control Guard check.
        val settings = settingsSnapshot
        if (settings.selfControlGuardEnabled &&
            !settingsUnlockManager.isUnlocked(timeProvider.elapsedRealtimeMs())
        ) {
            for (root in appRoots) {
                val pkg = root.packageName?.toString().orEmpty()
                if (SelfControlGuardDetector.isGuardedPackage(pkg)) {
                    val texts = collectVisibleTexts(root)
                    if (SelfControlGuardDetector.isProtectedWindow(pkg, texts)) {
                        pauseAndFlushSession()
                        launchSelfControlGuard(settings.patienceGateSeconds)
                        return
                    }
                }
            }
        }

        // 2. Match foreground apps or browser URLs against enabled rules.
        val rules = rulesSnapshot
        var matched: MatchedRuleTarget? = null

        for (root in appRoots) {
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg.isBlank()) continue

            val appMatch = TargetMatcher.matchApp(pkg, rules)
            if (appMatch != null) {
                matched = appMatch
                break
            }

            if (BrowserUrlExtractor.isSupportedBrowser(pkg)) {
                val host = BrowserUrlExtractor.extractHost(root, pkg)
                if (host != null) {
                    val webMatch = TargetMatcher.matchWebsite(host, rules)
                    if (webMatch != null) {
                        matched = webMatch
                        break
                    }
                }
            }
        }

        if (matched == null) {
            pauseAndFlushSession()
            return
        }

        val today = timeProvider.today()
        handleDateRolloverIfNeeded(today)

        val rule = matched.rule
        val limitMinutes = ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek)
        val usage = repository.getOrCreateUsage(rule.rule.id, today)

        if (isLimitReached(limitMinutes, usage.usedSeconds)) {
            pauseAndFlushSession()
            enforceBlock(
                rule = rule,
                targetType = matched.target.targetType,
                targetDisplay = matched.target.displayName,
                usedSeconds = usage.usedSeconds,
                limitMinutes = limitMinutes,
            )
            return
        }

        // Unlimited day still does not enforce a cutoff; no need to tick unless tracking is desired.
        if (limitMinutes == LimitValues.NO_LIMIT) {
            startOrContinueSession(rule.rule.id, matched.target.targetType, matched.target.displayName, today)
            return
        }

        checkAndSendWarnings(rule, usage, limitMinutes, today)
        startOrContinueSession(rule.rule.id, matched.target.targetType, matched.target.displayName, today)
    }

    private fun startOrContinueSession(
        ruleId: Long,
        targetType: TargetType,
        targetDisplay: String,
        today: LocalDate,
    ) {
        var needsFlushOldRule: Pair<Long, Int>? = null
        synchronized(sessionLock) {
            if (activeRuleId != null && activeRuleId != ruleId && pendingUnflushedSeconds > 0) {
                needsFlushOldRule = activeRuleId!! to pendingUnflushedSeconds
                pendingUnflushedSeconds = 0
            }
            if (activeRuleId != ruleId) {
                activeRuleId = ruleId
                activeTargetType = targetType
                activeTargetDisplay = targetDisplay
                activeDate = today
                lastTickElapsedMs = timeProvider.elapsedRealtimeMs()
                remainderMs = 0L
            }
            if (tickerJob?.isActive != true) {
                tickerJob = serviceScope.launch { runTickerLoop() }
            }
        }

        needsFlushOldRule?.let { (oldRuleId, delta) ->
            serviceScope.launch {
                repository.recordUsageDelta(oldRuleId, today, delta)
            }
        }
    }

    private suspend fun pauseAndFlushSession() {
        val toFlush: Triple<Long, LocalDate, Int>?
        synchronized(sessionLock) {
            tickerJob?.cancel()
            tickerJob = null
            toFlush = if (activeRuleId != null && pendingUnflushedSeconds > 0) {
                Triple(activeRuleId!!, activeDate, pendingUnflushedSeconds)
            } else {
                null
            }
            activeRuleId = null
            activeTargetType = null
            activeTargetDisplay = ""
            pendingUnflushedSeconds = 0
            remainderMs = 0L
        }

        toFlush?.let { (ruleId, date, delta) ->
            repository.recordUsageDelta(ruleId, date, delta)
        }
    }

    private suspend fun handleDateRolloverIfNeeded(today: LocalDate) {
        val previousFlush: Triple<Long, LocalDate, Int>?
        var rolledOver = false
        synchronized(sessionLock) {
            previousFlush = if (activeDate != today && activeRuleId != null && pendingUnflushedSeconds > 0) {
                Triple(activeRuleId!!, activeDate, pendingUnflushedSeconds)
            } else {
                null
            }
            if (activeDate != today) {
                activeDate = today
                pendingUnflushedSeconds = 0
                remainderMs = 0L
                rolledOver = true
            }
        }
        previousFlush?.let { (ruleId, oldDate, delta) ->
            repository.recordUsageDelta(ruleId, oldDate, delta)
        }
        if (rolledOver) {
            repository.pruneOldUsage(today)
        }
    }

    private suspend fun runTickerLoop() {
        while (serviceScope.isActive) {
            delay(1_000L)
            if (!powerManager.isInteractive) {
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
                val deltaMs = (nowElapsed - lastTickElapsedMs).coerceIn(0L, 5_000L)
                lastTickElapsedMs = nowElapsed
                remainderMs += deltaMs
                val wholeSeconds = (remainderMs / 1_000L).toInt()
                if (wholeSeconds > 0) {
                    remainderMs %= 1_000L
                    pendingUnflushedSeconds += wholeSeconds
                }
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
                repository.recordUsageDelta(ruleId, today, flushDelta)
            }

            val currentUsage = repository.getOrCreateUsage(ruleId, today)
            val totalUsedSeconds = currentUsage.usedSeconds + synchronized(sessionLock) { pendingUnflushedSeconds }
            val limitMinutes = ScheduleResolver.effectiveLimitForDay(rule, today.dayOfWeek)

            if (isLimitReached(limitMinutes, totalUsedSeconds)) {
                pauseAndFlushSession()
                enforceBlock(
                    rule = rule,
                    targetType = targetTypeSnapshot ?: TargetType.APP,
                    targetDisplay = targetDisplaySnapshot,
                    usedSeconds = totalUsedSeconds,
                    limitMinutes = limitMinutes,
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

    private fun enforceBlock(
        rule: RuleWithDetails,
        targetType: TargetType,
        targetDisplay: String,
        usedSeconds: Int,
        limitMinutes: Int,
    ) {
        val nowElapsed = timeProvider.elapsedRealtimeMs()
        if (rule.rule.id == lastBlockedRuleId && nowElapsed - lastBlockedLaunchElapsedMs < BLOCK_DEBOUNCE_MS) {
            return
        }
        lastBlockedRuleId = rule.rule.id
        lastBlockedLaunchElapsedMs = nowElapsed

        if (targetType == TargetType.WEBSITE) {
            // Step browser back off the blocked URL so unblocked sites/tabs stay usable.
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        startActivity(
            BlockedActivity.createIntent(
                context = this,
                ruleId = rule.rule.id,
                ruleName = rule.rule.name,
                targetDisplay = targetDisplay,
                usedSeconds = usedSeconds,
                limitMinutes = limitMinutes,
            ),
        )
    }

    private fun launchSelfControlGuard(waitSeconds: Int) {
        val nowElapsed = timeProvider.elapsedRealtimeMs()
        if (nowElapsed - lastGuardLaunchElapsedMs < BLOCK_DEBOUNCE_MS) return
        lastGuardLaunchElapsedMs = nowElapsed

        startActivity(
            PatienceGateActivity.createSettingsUnlockIntent(
                context = this,
                waitSeconds = waitSeconds,
            ),
        )
    }

    private fun isLimitReached(limitMinutes: Int, usedSeconds: Int): Boolean = when {
        limitMinutes == LimitValues.NO_LIMIT -> false
        limitMinutes <= LimitValues.ALWAYS_BLOCKED -> true
        else -> usedSeconds >= limitMinutes * 60
    }

    private fun collectVisibleTexts(root: AccessibilityNodeInfo): List<String> {
        val texts = mutableListOf<String>()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < 80) {
            val (node, depth) = queue.removeFirst()
            visited++
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }

            if (depth < 8) {
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return texts
    }

    companion object {
        private const val FLUSH_INTERVAL_SECONDS = 10
        private const val BLOCK_DEBOUNCE_MS = 700L
    }
}
