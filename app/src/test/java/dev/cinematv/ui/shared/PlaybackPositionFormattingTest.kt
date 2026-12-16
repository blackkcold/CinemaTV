package dev.cinematv.ui.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionFormattingTest {
    @Test fun shortAndLongPositionsRemainReadable() {
        assertEquals("不到 1 秒", formatPlaybackPosition(0L))
        assertEquals("不到 1 秒", formatPlaybackPosition(999L))
        assertEquals("1 秒", formatPlaybackPosition(1_000L))
        assertEquals("59 秒", formatPlaybackPosition(59_999L))
        assertEquals("1 分钟", formatPlaybackPosition(60_000L))
        assertEquals("1 分钟 1 秒", formatPlaybackPosition(61_000L))
        assertEquals("1 小时", formatPlaybackPosition(3_600_000L))
        assertEquals("1 天 1 小时", formatPlaybackPosition(90_000_000L))
    }
}
