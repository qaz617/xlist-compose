package io.xlist.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播完动作决策（照搬 Flutter 版同名测试的分支覆盖 —— 播放模式是最易错的分支）。
 */
class CompletedActionTest {

    @Test
    fun singleItemQueueAlwaysReplays() {
        // 队列只有一首：无论什么模式都原地重播（避免无限切歌）
        for (mode in listOf(PlayMode.LIST_LOOP, PlayMode.SINGLE_LOOP, PlayMode.PLAY_PAUSE, PlayMode.SHUFFLE)) {
            val action = nextActionOnCompleted(currentIndex = 0, queueLength = 1, playMode = mode)
            assertTrue("mode=$mode expect Replay, got $action", action is CompletedAction.Replay)
        }
    }

    @Test
    fun singleLoopReplays() {
        val action = nextActionOnCompleted(currentIndex = 2, queueLength = 5, playMode = PlayMode.SINGLE_LOOP)
        assertTrue(action is CompletedAction.Replay)
    }

    @Test
    fun listLoopAdvances() {
        val action = nextActionOnCompleted(currentIndex = 1, queueLength = 5, playMode = PlayMode.LIST_LOOP)
        assertEquals(CompletedAction.switchTo(2), action)
    }

    @Test
    fun listLoopWrapsToFirst() {
        val action = nextActionOnCompleted(currentIndex = 4, queueLength = 5, playMode = PlayMode.LIST_LOOP)
        assertEquals(CompletedAction.switchTo(0), action)
    }

    @Test
    fun playPauseStops() {
        // 播完暂停：停住，不切歌（与原地重播是两种结果）
        val action = nextActionOnCompleted(currentIndex = 1, queueLength = 5, playMode = PlayMode.PLAY_PAUSE)
        assertTrue(action is CompletedAction.Stop)
    }

    @Test
    fun shufflePicksRandom() {
        var called = 0
        val action = nextActionOnCompleted(
            currentIndex = 1, queueLength = 5, playMode = PlayMode.SHUFFLE,
            randomPicker = { len -> called++; if (len != 5) error("bad len"); 3 },
        )
        assertEquals(CompletedAction.switchTo(3), action)
        assertEquals(1, called)
    }

    @Test
    fun shuffleCanPickSameIndex() {
        // 随机模式可能抽到当前这首（allowSameIndex 语义）
        val action = nextActionOnCompleted(
            currentIndex = 2, queueLength = 5, playMode = PlayMode.SHUFFLE,
            randomPicker = { 2 },
        )
        assertEquals(CompletedAction.switchTo(2), action)
    }

    @Test
    fun unknownModeStops() {
        val action = nextActionOnCompleted(currentIndex = 0, queueLength = 5, playMode = 99)
        assertTrue(action is CompletedAction.Stop)
    }
}
