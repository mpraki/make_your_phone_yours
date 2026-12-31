package com.makeyourphoneyours.feature.blocker.service

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.makeyourphoneyours.core.common.DispatcherProvider
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.feature.blocker.data.db.RuleWithDetails
import com.makeyourphoneyours.feature.blocker.data.db.TargetType
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettingsDataStore
import com.makeyourphoneyours.feature.blocker.data.repository.BlockerRepository
import com.makeyourphoneyours.feature.blocker.domain.TargetMatcher
import com.makeyourphoneyours.feature.blocker.ui.overlay.BlockedActivity
import com.makeyourphoneyours.feature.blocker.ui.overlay.PatienceGateActivity
import com.makeyourphoneyours.feature.blocker.ui.permissions.PermissionChecker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that tracks foreground Android apps via UsageStatsManager.
 * Uses no AccessibilityService so Google Pay and banking apps work without interference.
 */
@AndroidEntryPoint
class UsageMonitorService : Service() {

    @Inject lateinit var repository: BlockerRepository
    @Inject lateinit var settingsDataStore: BlockerSettingsDataStore
    @Inject lateinit var timeProvider: TimeProvider
    @Inject lateinit var dispatchers: DispatcherProvider
    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var settingsUnlockManager: SettingsUnlockManager

    private val serviceScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.io) }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val usageStatsManager by lazy { getSystemService(UsageStatsManager::class.java) }
    private val foregroundTracker = ForegroundAppTracker()

    private val sessionController by lazy {
        UsageSessionController(
            repository = repository,
            timeProvider = timeProvider,
            notificationHelper = notificationHelper,
            scope = serviceScope,
            isScreenInteractive = { powerManager.isInteractive },
            onEnforceBlock = ::enforceBlock,
        )
    }

    @Volatile
    private var settingsSnapshot: BlockerSettings = BlockerSettings()

    private var pollJob: Job? = null
    private var lastQueryTimestampMs: Long = 0L
    private var lastBlockedLaunchElapsedMs: Long = 0L
    private var lastBlockedRuleId: Long = -1L
    private var lastGuardLaunchElapsedMs: Long = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    foregroundTracker.clear()
                    serviceScope.launch { sessionController.pauseAndFlushSession() }
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_DATE_CHANGED -> {
                    serviceScope.launch {
                        sessionController.handleDateRolloverIfNeeded(timeProvider.today())
                        ensurePollingRunning()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        promoteToForeground()

        serviceScope.launch {
            repository.pruneOldUsage(timeProvider.today())
        }
        serviceScope.launch {
            repository.observeAllRules().collect { rules ->
                sessionController.rulesSnapshot = rules
            }
        }
        serviceScope.launch {
            settingsDataStore.settings.collect { settings ->
                settingsSnapshot = settings
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        registerReceiver(systemReceiver, filter)
        ensurePollingRunning()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()
        if (!PermissionChecker.hasUsageAccess(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensurePollingRunning()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        runCatching { unregisterReceiver(systemReceiver) }
        pollJob?.cancel()
        sessionController.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground() {
        val notification = notificationHelper.buildMonitorNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, MONITOR_NOTIFICATION_ID, notification, fgsType)
    }

    private fun ensurePollingRunning() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            while (isActive) {
                if (!PermissionChecker.hasUsageAccess(this@UsageMonitorService)) {
                    sessionController.pauseAndFlushSession()
                    stopSelf()
                    return@launch
                }
                if (!powerManager.isInteractive) {
                    foregroundTracker.clear()
                    sessionController.pauseAndFlushSession()
                    delay(SCREEN_OFF_POLL_INTERVAL_MS)
                    continue
                }

                evaluateForegroundApp()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun evaluateForegroundApp() {
        val nowMs = timeProvider.nowEpochMs()
        val queryStartMs = if (lastQueryTimestampMs == 0L || foregroundTracker.currentForegroundPackage == null) {
            (nowMs - INITIAL_LOOKBACK_MS).coerceAtLeast(0L)
        } else {
            (lastQueryTimestampMs - INCREMENTAL_OVERLAP_MS).coerceAtLeast(0L)
        }

        val samples = queryUsageSamples(queryStartMs, nowMs)
        lastQueryTimestampMs = nowMs

        val foregroundPkg = foregroundTracker.processEvents(samples) ?: run {
            sessionController.pauseAndFlushSession()
            return
        }

        if (foregroundPkg == packageName) {
            // In-app TimedWebViewScreen handles website usage directly.
            sessionController.pauseAndFlushSession()
            return
        }

        // Optional Self-Control Guard for Android Settings & Package Installer.
        val settings = settingsSnapshot
        if (settings.selfControlGuardEnabled &&
            foregroundPkg in GUARDED_PACKAGES &&
            !settingsUnlockManager.isUnlocked(timeProvider.elapsedRealtimeMs())
        ) {
            sessionController.pauseAndFlushSession()
            launchSelfControlGuard(settings.patienceGateSeconds)
            return
        }

        val matched = TargetMatcher.matchApp(foregroundPkg, sessionController.rulesSnapshot)
        if (matched == null) {
            sessionController.pauseAndFlushSession()
            return
        }

        sessionController.onTargetMatched(
            rule = matched.rule,
            targetType = matched.target.targetType,
            targetDisplay = matched.target.displayName,
        )
    }

    private fun queryUsageSamples(startMs: Long, endMs: Long): List<UsageEventSample> {
        val manager = usageStatsManager ?: return emptyList()
        val usageEvents = runCatching { manager.queryEvents(startMs, endMs) }.getOrNull() ?: return emptyList()
        val event = UsageEvents.Event()
        val result = mutableListOf<UsageEventSample>()

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                event.eventType == UsageEvents.Event.KEYGUARD_SHOWN
            ) {
                result += UsageEventSample(
                    packageName = event.packageName.orEmpty(),
                    eventType = event.eventType,
                    timestampMs = event.timeStamp,
                )
            }
        }
        return result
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

        mainHandler.post {
            runCatching {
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
        }
    }

    private fun launchSelfControlGuard(waitSeconds: Int) {
        val nowElapsed = timeProvider.elapsedRealtimeMs()
        if (nowElapsed - lastGuardLaunchElapsedMs < BLOCK_DEBOUNCE_MS) return
        lastGuardLaunchElapsedMs = nowElapsed

        mainHandler.post {
            runCatching {
                startActivity(
                    PatienceGateActivity.createSettingsUnlockIntent(
                        context = this,
                        waitSeconds = waitSeconds,
                    ),
                )
            }
        }
    }

    companion object {
        private const val MONITOR_NOTIFICATION_ID = 2001
        private const val POLL_INTERVAL_MS = 1_000L
        private const val SCREEN_OFF_POLL_INTERVAL_MS = 3_000L
        private const val INITIAL_LOOKBACK_MS = 10 * 60 * 1000L
        private const val INCREMENTAL_OVERLAP_MS = 2_000L
        private const val BLOCK_DEBOUNCE_MS = 700L

        private val GUARDED_PACKAGES = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
        )

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startIfPermitted(context: Context) {
            if (!PermissionChecker.hasUsageAccess(context)) return
            val intent = Intent(context, UsageMonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, UsageMonitorService::class.java))
        }
    }
}
