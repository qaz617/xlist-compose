package io.xlist.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定时停止播放的纯逻辑测试。
 *
 * 这些点是真机上最容易出错、又最难用眼睛验证的：
 * 倒计时怎么显示、到点判定、以及「播完本曲」不能退化成无限循环。
 */
class SleepTimerTest {

    // ---------- 构造 ----------

    @Test
    fun offIsInactive() {
        val t = SleepTimerState.off()
        assertEquals(SleepTimerMode.OFF, t.mode)
        assertFalse(t.isActive)
        assertFalse(t.isDue)
        assertEquals("", t.label())
    }

    @Test
    fun minutesSetsFullRemaining() {
        val t = SleepTimerState.minutes(30)
        assertEquals(SleepTimerMode.MINUTES, t.mode)
        assertEquals(30 * 60_000L, t.totalMs)
        assertEquals(30 * 60_000L, t.remainingMs)
        assertTrue(t.isActive)
    }

    @Test(expected = IllegalArgumentException::class)
    fun minutesRejectsNonPositive() {
        SleepTimerState.minutes(0)
    }

    @Test
    fun endOfTrackHasNoCountdown() {
        val t = SleepTimerState.endOfTrack()
        assertEquals(SleepTimerMode.END_OF_TRACK, t.mode)
        assertEquals(0L, t.remainingMs)
        assertTrue(t.isActive)
        // 关键：「播完本曲」不能被 isDue 判成到点，否则会立刻暂停
        assertFalse(t.isDue)
    }

    @Test
    fun fromOptionMapsAllThreeKinds() {
        assertEquals(SleepTimerMode.OFF, SleepTimerState.fromOption(0).mode)
        assertEquals(SleepTimerMode.END_OF_TRACK, SleepTimerState.fromOption(-1).mode)
        assertEquals(SleepTimerMode.MINUTES, SleepTimerState.fromOption(15).mode)
        // 负数里只有 -1 有意义，其余按关闭处理（防御非法输入）
        assertEquals(SleepTimerMode.OFF, SleepTimerState.fromOption(-2).mode)
    }

    // ---------- 显示 ----------

    @Test
    fun labelFormatsMinutesAndSeconds() {
        assertEquals("30:00", SleepTimerState.minutes(30).label())
        assertEquals("15:00", SleepTimerState.minutes(15).label())
        assertEquals("01:30", SleepTimerState.minutes(1).copy(remainingMs = 90_000).label())
        assertEquals("00:01", SleepTimerState.minutes(1).copy(remainingMs = 500).label())
    }

    @Test
    fun labelRoundsUpSoOneMillisecondStillShowsOneSecond() {
        // 向上取整：剩余 1ms 时显示 00:01 而不是 00:00，
        // 否则最后一秒会先跳成 00:00 再停，看着像卡住
        assertEquals("00:01", SleepTimerState.minutes(1).copy(remainingMs = 1).label())
        assertEquals("00:01", SleepTimerState.minutes(1).copy(remainingMs = 1000).label())
    }

    @Test
    fun labelShowsHoursWhenOverAnHour() {
        val t = SleepTimerState.minutes(90)
        assertEquals("1:30:00", t.label())
        // 小时位不补零
        val t2 = SleepTimerState.minutes(60).copy(remainingMs = 60 * 60_000L)
        assertEquals("1:00:00", t2.label())
    }

    @Test
    fun endOfTrackLabelIsNotACountdown() {
        assertEquals("本曲", SleepTimerState.endOfTrack().label())
    }

    // ---------- 到点判定 ----------

    @Test
    fun minutesDueOnlyWhenRemainingHitsZero() {
        val t = SleepTimerState.minutes(5)
        assertFalse(t.copy(remainingMs = 1).isDue)
        assertTrue(t.copy(remainingMs = 0).isDue)
        assertTrue(t.copy(remainingMs = -1000).isDue) // coerce 之前的防御
    }

    // ---------- tick（绝对截止时刻） ----------

    @Test
    fun tickComputesFromDeadlineNotAccumulatedDeltas() {
        val t = SleepTimerState.minutes(10) // 600_000ms
        val deadline = 1_000_000L
        val after = t.tick(nowMs = 1_000_000L - 90_000L, deadlineMs = deadline)
        assertEquals(90_000L, after.remainingMs)
    }

    @Test
    fun tickClampsToZeroNotNegative() {
        val t = SleepTimerState.minutes(1)
        val after = t.tick(nowMs = 5_000_000L, deadlineMs = 1_000_000L)
        assertEquals(0L, after.remainingMs)
        assertTrue(after.isDue)
    }

    @Test
    fun tickIsIdempotentForNonCountdownModes() {
        // 「播完本曲」和「关闭」不该被 tick 改动
        val eot = SleepTimerState.endOfTrack()
        assertEquals(eot, eot.tick(nowMs = 999_999_999L, deadlineMs = 0L))

        val off = SleepTimerState.off()
        assertEquals(off, off.tick(nowMs = 999_999_999L, deadlineMs = 0L))
    }

    @Test
    fun tickSurvivesClockSkewBackwards() {
        // 系统时间被往回拨（NTP 校正）：剩余可能大于 total，不应崩也不该变负
        val t = SleepTimerState.minutes(1)
        val after = t.tick(nowMs = 0L, deadlineMs = 10_000_000L)
        assertEquals(10_000_000L, after.remainingMs)
        assertFalse(after.isDue)
    }

    // ---------- 与播放模式共存 ----------

    @Test
    fun endOfTrackIsDistinguishableFromSingleLoop() {
        // 单曲循环时播完会重播；「播完本曲」要停住。两者靠 mode 区分，
        // ViewModel 里必须先看 sleepTimer 再看 playMode，这里钉住判据
        val timer = SleepTimerState.endOfTrack()
        assertEquals(SleepTimerMode.END_OF_TRACK, timer.mode)
        assertTrue(timer.isActive)
        assertFalse(timer.isDue)
        // 单曲循环本身不产生任何 sleepTimer 状态
        assertFalse(SleepTimerState.off().isActive)
    }
}
