package io.xlist.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 手势层（pointerInput 状态机）交互测试：单击 / 双击 / 左右滑动 seek / 上下滑动音量亮度。
 *
 * 数学与状态各自的单测见 PlayerGestureMathTest / PlayerGestureControllerTest；
 * 这里只钉指针事件的接线（方向分类、死区、长按门槛不误触）。
 */
@RunWith(RobolectricTestRunner::class)
class PlayerGestureLayerTest {

    @get:Rule
    val rule = createComposeRule()

    private class Recorder {
        var taps = 0
        var doubleTaps = 0
        var doubleTapPos: Offset? = null
        var swipeStarts = 0
        var swipeEnds = 0
        var horizontal = 0f
        var verticalDy = 0f
        var verticalLeft: Boolean? = null
        var longPressStarts = 0
        var zooms = 0
        var viewport: IntSize? = null
    }

    private fun setContent(recorder: Recorder, locked: Boolean = false) {
        val callbacks = PlayerGestureCallbacks(
            isLocked = { locked },
            onTap = { recorder.taps++ },
            onDoubleTap = { pos, viewport ->
                recorder.doubleTaps++
                recorder.doubleTapPos = pos
                recorder.viewport = viewport
            },
            onLongPressStart = { recorder.longPressStarts++ },
            onSwipeStart = { recorder.swipeStarts++ },
            onVerticalSwipe = { dy, left, _ ->
                recorder.verticalDy += dy
                recorder.verticalLeft = left
            },
            onHorizontalSwipe = { totalDx, _ -> recorder.horizontal = totalDx },
            onSwipeEnd = { recorder.swipeEnds++ },
            onZoomStart = { recorder.zooms++ },
        )
        rule.setContent {
            GestureSurface(callbacks)
        }
    }

    @Composable
    private fun GestureSurface(callbacks: PlayerGestureCallbacks) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("surface")
                .playerGestureLayer(callbacks),
        )
    }

    @Test
    fun tapReportsSingleTap() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput { click(center) }
        // 单击要等双击超时窗口过去才回调（避免与双击互抢），推进主时钟
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assertEquals(1, recorder.taps)
        assertEquals(0, recorder.doubleTaps)
    }

    @Test
    fun doubleTapReportsPositionAndViewport() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput { doubleClick(centerLeft) }
        rule.waitForIdle()
        assertEquals(1, recorder.doubleTaps)
        assertEquals(0, recorder.taps)
        // 双击位置与视口都透传给页面（页面据此按模式分类）
        assertTrue(recorder.doubleTapPos!!.x < recorder.viewport!!.width / 2f)
    }

    @Test
    fun horizontalSwipeSeeksRightward() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput {
            // 从 80% 宽处向左滑到 20%（避开右侧 8% 系统返回手势死区）
            down(Offset(width * 0.8f, height * 0.5f))
            repeat(30) {
                moveBy(Offset(-width * 0.02f, 0f))
                advanceEventTime(16)
            }
            up()
        }
        rule.waitForIdle()
        assertTrue("应触发水平滑动，实际 dx=${recorder.horizontal}", recorder.horizontal < -50f)
        assertTrue(recorder.swipeStarts >= 1)
        assertTrue(recorder.swipeEnds >= 1)
    }

    @Test
    fun horizontalSwipeStartingInRightDeadZoneIsIgnored() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput {
            // 右侧 4%（8% 死区内）起手：系统返回手势区域，手势层不处理
            down(Offset(width * 0.96f, height * 0.5f))
            repeat(10) {
                moveBy(Offset(-width * 0.02f, 0f))
                advanceEventTime(16)
            }
            up()
        }
        rule.waitForIdle()
        assertEquals(0f, recorder.horizontal, 0.001f)
    }

    @Test
    fun verticalSwipeOnRightHalfAdjustsVolume() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput {
            // 右半屏中线上滑（避让顶部/底部 8% 死区）
            val x = width * 0.75f
            val startY = height * 0.6f
            down(Offset(x, startY))
            repeat(12) { step ->
                moveBy(Offset(0f, -height * 0.02f))
                advanceEventTime(16)
                if (step == 11) up()
            }
        }
        rule.waitForIdle()
        assertTrue("上滑应让纵向位移为负，实际 dy=${recorder.verticalDy}", recorder.verticalDy < -10f)
        assertEquals(false, recorder.verticalLeft) // 右半屏 = 音量
    }

    @Test
    fun verticalSwipeInTopDeadZoneIsIgnored() {
        val recorder = Recorder()
        setContent(recorder)
        rule.onNodeWithTag("surface").performTouchInput {
            // 顶部 3%（8% 死区内）起手：全面屏下拉通知栏区域，手势层不处理
            val x = width * 0.75f
            down(Offset(x, height * 0.03f))
            repeat(6) {
                moveBy(Offset(0f, height * 0.05f))
                advanceEventTime(16)
            }
            up()
        }
        rule.waitForIdle()
        assertEquals(0f, recorder.verticalDy, 0.001f)
    }

    @Test
    fun lockedLayerBlocksSwipe() {
        val recorder = Recorder()
        setContent(recorder, locked = true)
        rule.onNodeWithTag("surface").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertEquals(0f, recorder.verticalDy, 0.001f)
        assertEquals(0f, recorder.horizontal, 0.001f)
    }
}
