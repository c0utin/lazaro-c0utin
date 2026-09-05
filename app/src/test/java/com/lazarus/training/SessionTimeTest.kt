package com.lazarus.training

import com.lazarus.training.ui.sessionTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionTimeTest {
    @Test fun showsSecondsAndHoursWithoutWrapping() {
        assertEquals("00:00", sessionTime(1000, 1000))
        assertEquals("00:59", sessionTime(1000, 60_999))
        assertEquals("01:00", sessionTime(1000, 61_000))
        assertEquals("59:59", sessionTime(1000, 3_600_000))
        assertEquals("1:00:00", sessionTime(1000, 3_601_000))
        assertEquals("25:01:02", sessionTime(1000, 90_063_000))
    }
    @Test fun derivesFromStartAfterTimeAwayAndClampsFutureStart() {
        assertEquals("00:00", sessionTime(2000, 1000))
        assertEquals("12:34", sessionTime(1000, 755_000))
        assertEquals("1:12:34", sessionTime(1000, 4_355_000))
    }
}
