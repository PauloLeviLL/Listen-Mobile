package com.paulolevill.listen.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTimeFormatTest {
    @Test
    fun zeroPositionAndUnknownDurationHaveDistinctDisplays() {
        assertEquals("0:00", formatPlaybackTime(0L))
        assertEquals("0:00", formatPlaybackTime(-1L))
        assertEquals("--:--", formatPlaybackDuration(0L))
    }

    @Test
    fun formatsMinutesAndLongDurations() {
        assertEquals("1:05", formatPlaybackTime(65_000L))
        assertEquals("125:00", formatPlaybackTime(7_500_000L))
    }
}
