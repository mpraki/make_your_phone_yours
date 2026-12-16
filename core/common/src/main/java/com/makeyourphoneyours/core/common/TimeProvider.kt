package com.makeyourphoneyours.core.common

import android.os.SystemClock
import java.time.DayOfWeek
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction over system clocks for deterministic testing and midnight rollover. */
interface TimeProvider {
    fun nowEpochMs(): Long
    fun elapsedRealtimeMs(): Long
    fun today(): LocalDate
    fun currentDayOfWeek(): DayOfWeek = today().dayOfWeek
}

@Singleton
class SystemTimeProvider @Inject constructor() : TimeProvider {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun today(): LocalDate = LocalDate.now()
}
