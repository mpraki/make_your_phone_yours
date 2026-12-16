package com.makeyourphoneyours.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationFormattersTest {

    @Test
    fun `formatLimitMinutes handles special values and hours`() {
        assertEquals("No Limit", DurationFormatters.formatLimitMinutes(-1))
        assertEquals("Always Blocked", DurationFormatters.formatLimitMinutes(0))
        assertEquals("15m", DurationFormatters.formatLimitMinutes(15))
        assertEquals("1h", DurationFormatters.formatLimitMinutes(60))
        assertEquals("1h 30m", DurationFormatters.formatLimitMinutes(90))
        assertEquals("12h", DurationFormatters.formatLimitMinutes(720))
    }

    @Test
    fun `formatCountdown formats mm_ss cleanly`() {
        assertEquals("2:00", DurationFormatters.formatCountdown(120))
        assertEquals("0:09", DurationFormatters.formatCountdown(9))
        assertEquals("0:00", DurationFormatters.formatCountdown(0))
        assertEquals("0:00", DurationFormatters.formatCountdown(-5))
    }
}
