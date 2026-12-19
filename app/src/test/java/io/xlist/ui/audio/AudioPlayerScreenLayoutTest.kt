package io.xlist.ui.audio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.xlist.data.api.ObjectModel
import io.xlist.player.PlayMode
import io.xlist.player.SleepTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 播放页控件排布验证。
 *
 * 老大的原话是「播放/暂停显示靠右，不协调」—— 这是纯视觉问题，只断言
 * 「按钮存在」抓不到，必须量控件在屏幕上的实际坐标。这里钉住：
 *   1. 播放/暂停键的中心 = 屏幕水平中心
 *   2. 从左到右：循环 → 上一首 → 播放/暂停 → 下一首 → 队列
 *   3. 点击各自触发对应回调
 *   4. 定时按钮在顶栏，启用时显示剩余时间
 *
 * 注意：Robolectric 里 Compose 的 layout 是异步的，取 bounds 前必须
 * `waitForIdle()`，否则所有节点 boundsInRoot 都是 0（本测试曾因此全绿假象）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AudioPlayerScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun baseState(
        isPlaying: Boolean = true,
        playMode: Int = PlayMode.LIST_LOOP,
        queueSize: Int = 3,
        sleepTimer: SleepTimerState = SleepTimerState(),
    ) = AudioPlayerUiState(
        isLoading = false,
        name = "test.mp3",
        isPlaying = isPlaying,
        positionMs = 30_000,
        durationMs = 180_000,
        queue = List(queueSize) { ObjectModel(name = "s$it.mp3", type = 3, size = 1) },
        currentIndex = 0,
        playMode = playMode,
        isActive = true,
        sleepTimer = sleepTimer,
    )

    private fun setScreen(
        state: AudioPlayerUiState = baseState(),
        onTogglePlay: () -> Unit = {},
        onNextPlayMode: () -> Unit = {},
        onOpenQueue: () -> Unit = {},
    ) {
        composeRule.setContent {
            AudioPlayerScreen(
                uiState = state,
                onBack = {},
                onTogglePlay = onTogglePlay,
                onSeek = {},
                onNextPlayMode = onNextPlayMode,
                onDismissError = {},
                onOpenQueue = onOpenQueue,
                hasQueue = state.queue.size > 1,
            )
        }
        composeRule.waitForIdle()
    }

    private fun centerX(description: String): Float {
        val bounds = composeRule.onNodeWithContentDescription(description)
            .fetchSemanticsNode().boundsInRoot
        return (bounds.left + bounds.right) / 2f
    }

    @Test
    fun playPauseButtonIsHorizontallyCentered() {
        setScreen()

        val screenWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        assertTrue("屏幕宽应为正数（layout 未完成？）: $screenWidth", screenWidth > 0f)

        val buttonCenterX = centerX("暂停")
        assertTrue("播放键中心应为正数（layout 未完成？）: $buttonCenterX", buttonCenterX > 0f)

        // 等宽分槽后理论误差为 0；留 2dp 余量防止像素取整
        val tolerance = with(composeRule.density) { 2.dp.toPx() }
        assertEquals(
            "播放/暂停键应水平居中（屏幕宽 $screenWidth，键中心 $buttonCenterX）",
            screenWidth / 2f,
            buttonCenterX,
            tolerance,
        )
    }

    @Test
    fun controlOrderIsModePreviousPlayNextQueue() {
        setScreen()

        val modeX = centerX("列表循环")
        val prevX = centerX("上一首")
        val playX = centerX("暂停")
        val nextX = centerX("下一首")
        val queueX = centerX("播放队列")

        assertTrue("循环($modeX) 应在上一首($prevX) 左侧", modeX < prevX)
        assertTrue("上一首($prevX) 应在播放键($playX) 左侧", prevX < playX)
        assertTrue("播放键($playX) 应在下一首($nextX) 左侧", playX < nextX)
        assertTrue("下一首($nextX) 应在队列($queueX) 左侧", nextX < queueX)
    }

    @Test
    fun queueIsInRightHalfAndModeIsInLeftHalf() {
        setScreen()

        val screenWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        assertTrue("循环应在左半屏", centerX("列表循环") < screenWidth / 2f)
        assertTrue("队列应在右半屏", centerX("播放队列") > screenWidth / 2f)
    }

    @Test
    fun clicksReachCallbacks() {
        var toggled = 0
        var modeChanged = 0
        var queueOpened = 0

        setScreen(
            onTogglePlay = { toggled++ },
            onNextPlayMode = { modeChanged++ },
            onOpenQueue = { queueOpened++ },
        )

        composeRule.onNodeWithContentDescription("暂停").performClick()
        composeRule.onNodeWithContentDescription("列表循环").performClick()
        composeRule.onNodeWithContentDescription("播放队列").performClick()

        assertEquals(1, toggled)
        assertEquals(1, modeChanged)
        assertEquals(1, queueOpened)
    }

    @Test
    fun playModeIconSwitchesWithMode() {
        setScreen(baseState(playMode = PlayMode.LIST_LOOP))
        composeRule.onNodeWithContentDescription("列表循环").assertExists()
        composeRule.onNodeWithContentDescription("单曲循环").assertDoesNotExist()
    }

    @Test
    fun singleLoopModeShowsRepeatOneIcon() {
        setScreen(baseState(playMode = PlayMode.SINGLE_LOOP))
        composeRule.onNodeWithContentDescription("单曲循环").assertExists()
    }

    @Test
    fun shuffleModeShowsShuffleIcon() {
        setScreen(baseState(playMode = PlayMode.SHUFFLE))
        composeRule.onNodeWithContentDescription("随机播放").assertExists()
    }

    @Test
    fun playPauseLabelFollowsPlaybackState() {
        setScreen(baseState(isPlaying = true))
        composeRule.onNodeWithContentDescription("暂停").assertExists()
    }

    @Test
    fun sleepTimerIconExistsInTopBar() {
        setScreen()
        composeRule.onNodeWithContentDescription("定时停止播放").assertExists()
    }

    @Test
    fun sleepTimerLabelShowsRemainingTime() {
        setScreen(baseState(sleepTimer = SleepTimerState.minutes(30)))
        composeRule.onNodeWithText("30:00").assertExists()
    }

    @Test
    fun sleepTimerEndOfTrackShowsLabel() {
        setScreen(baseState(sleepTimer = SleepTimerState.endOfTrack()))
        composeRule.onNodeWithText("本曲").assertExists()
    }

    @Test
    fun sleepTimerOffShowsNoPresetLabel() {
        setScreen(baseState(sleepTimer = SleepTimerState.off()))
        // 只看预设时长的文本是否出现；进度条本身也会渲染 mm:ss，
        // 所以不能粗暴断言「没有冒号」，要断言具体预设值不存在
        listOf("15:00", "30:00", "60:00", "90:00", "1:00:00", "1:30:00", "本曲").forEach { label ->
            assertEquals(
                "未启用定时不该出现「$label」",
                0,
                composeRule.onAllNodesWithText(label).fetchSemanticsNodes().size,
            )
        }
    }

    @Test
    fun queueSheetIsNotShownByDefault() {
        setScreen()
        composeRule.onNodeWithText("播放队列").assertDoesNotExist()
    }

    @Test
    fun queueVisibleStateShowsSheet() {
        setScreen(baseState(queueSize = 3).copy(isQueueVisible = true))
        // sheet 标题与「3 首」都要出现
        composeRule.onNodeWithText("播放队列").assertExists()
        composeRule.onNodeWithText("3 首").assertExists()
    }
}
