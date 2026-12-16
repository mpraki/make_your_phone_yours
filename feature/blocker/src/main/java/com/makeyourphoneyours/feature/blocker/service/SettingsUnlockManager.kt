package com.makeyourphoneyours.feature.blocker.service

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsUnlockManager @Inject constructor() {

    @Volatile
    private var unlockedUntilElapsedMs: Long = 0L

    fun isUnlocked(nowElapsedMs: Long): Boolean = nowElapsedMs < unlockedUntilElapsedMs

    fun grantTemporaryUnlock(
        nowElapsedMs: Long,
        durationMs: Long = DEFAULT_UNLOCK_DURATION_MS,
    ) {
        unlockedUntilElapsedMs = nowElapsedMs + durationMs
    }

    companion object {
        const val DEFAULT_UNLOCK_DURATION_MS = 5 * 60 * 1000L
    }
}
