package io.xlist.ui.player

import io.xlist.player.DoubleTapMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视频手势数值计算（移植自 xiaomiao-player 的 player_gestures）：
 * 双击模式分类、水平 seek 灵敏度、音量/亮度映射、长按动态调速、双指缩放钳制、手势死区。
 */
class PlayerGestureMathTest {

    private val w = 800f
    private val h = 1000f

    // ============ 双击：三种模式 ============

    @Test
    fun doubleTapPauseModeTogglesAnywhere() {
        listOf(0f, 400f, 799f).forEach { dx ->
            assertEquals(
                DoubleTapGesture.PAUSE_TOGGLE,
                PlayerGestureMath.classifyDoubleTap(dx, w, DoubleTapMode.PAUSE),
            )
        }
    }

    @Test
    fun doubleTapSeekModeSplitsAtHalf() {
        assertEquals(
            DoubleTapGesture.SEEK_BACKWARD,
            PlayerGestureMath.classifyDoubleTap(0f, w, DoubleTapMode.SEEK),
        )
        assertEquals(
            DoubleTapGesture.SEEK_BACKWARD,
            PlayerGestureMath.classifyDoubleTap(399f, w, DoubleTapMode.SEEK),
        )
        assertEquals(
            DoubleTapGesture.SEEK_FORWARD,
            PlayerGestureMath.classifyDoubleTap(400f, w, DoubleTapMode.SEEK),
        )
        assertEquals(
            DoubleTapGesture.SEEK_FORWARD,
            PlayerGestureMath.classifyDoubleTap(799f, w, DoubleTapMode.SEEK),
        )
    }

    @Test
    fun doubleTapMixedModeCenter40PercentPauses() {
        // 左 30%：快退
        assertEquals(
            DoubleTapGesture.SEEK_BACKWARD,
            PlayerGestureMath.classifyDoubleTap(100f, w, DoubleTapMode.MIXED),
        )
        // 0.3w 边界（含）→ 暂停
        assertEquals(
            DoubleTapGesture.PAUSE_TOGGLE,
            PlayerGestureMath.classifyDoubleTap(240f, w, DoubleTapMode.MIXED),
        )
        // 中央任意位置 → 暂停
        assertEquals(
            DoubleTapGesture.PAUSE_TOGGLE,
            PlayerGestureMath.classifyDoubleTap(400f, w, DoubleTapMode.MIXED),
        )
        // 0.7w 边界（含）→ 暂停
        assertEquals(
            DoubleTapGesture.PAUSE_TOGGLE,
            PlayerGestureMath.classifyDoubleTap(560f, w, DoubleTapMode.MIXED),
        )
        // 右 30%：快进
        assertEquals(
            DoubleTapGesture.SEEK_FORWARD,
            PlayerGestureMath.classifyDoubleTap(600f, w, DoubleTapMode.MIXED),
        )
    }

    // ============ 双击：锁定态豁免 ============

    @Test
    fun resolveDoubleTapMatchesClassifyWhenUnlocked() {
        val samples = listOf(0f, 100f, 240f, 400f, 560f, 799f)
        DoubleTapMode.entries.forEach { mode ->
            samples.forEach { dx ->
                assertEquals(
                    "未锁定不应受豁免开关影响（mode=$mode dx=$dx）",
                    PlayerGestureMath.classifyDoubleTap(dx, w, mode),
                    PlayerGestureMath.resolveDoubleTap(
                        locked = false,
                        lockExempt = false,
                        dx = dx,
                        width = w,
                        mode = mode,
                    ),
                )
            }
        }
    }

    @Test
    fun resolveDoubleTapLockedWithoutExemptIsNoop() {
        DoubleTapMode.entries.forEach { mode ->
            listOf(0f, 400f, 799f).forEach { dx ->
                assertNull(
                    "豁免关闭时锁定态必须无动作（mode=$mode dx=$dx）",
                    PlayerGestureMath.resolveDoubleTap(
                        locked = true,
                        lockExempt = false,
                        dx = dx,
                        width = w,
                        mode = mode,
                    ),
                )
            }
        }
    }

    @Test
    fun resolveDoubleTapLockedWithExemptAlwaysTogglesPlayback() {
        DoubleTapMode.entries.forEach { mode ->
            listOf(0f, 240f, 400f, 799f).forEach { dx ->
                assertEquals(
                    "锁定 + 豁免只放行播放/暂停，绝不跳进度（mode=$mode dx=$dx）",
                    DoubleTapGesture.PAUSE_TOGGLE,
                    PlayerGestureMath.resolveDoubleTap(
                        locked = true,
                        lockExempt = true,
                        dx = dx,
                        width = w,
                        mode = mode,
                    ),
                )
            }
        }
    }

    // ============ 双击快进/快退 ============

    @Test
    fun seekByClampsToBounds() {
        assertEquals(20_000L, PlayerGestureMath.seekBy(10_000L, 10_000L, 600_000L))
        assertEquals(0L, PlayerGestureMath.seekBy(5_000L, -10_000L, 600_000L))
        assertEquals(600_000L, PlayerGestureMath.seekBy(595_000L, 10_000L, 600_000L))
        // 片长未知：只保证不为负
        assertEquals(0L, PlayerGestureMath.seekBy(3_000L, -10_000L, 0L))
    }

    // ============ 水平拖动 seek（整屏 = 90 秒，绝对量） ============

    @Test
    fun swipeSeekScalesWithAbsoluteSecondsPerScreen() {
        // 整屏宽 1000px = 90 秒：右拖半屏 = +45s
        assertEquals(45_000L, PlayerGestureMath.seekTargetMs(0L, 500f, 1000f, 600_000L))
        // 与片长无关（长片短片手感一致）
        assertEquals(90_000L, PlayerGestureMath.seekTargetMs(0L, 1000f, 1000f, 3_600_000L))
        // 左拖回退
        assertEquals(55_000L, PlayerGestureMath.seekTargetMs(100_000L, -500f, 1000f, 600_000L))
    }

    @Test
    fun swipeSeekClampsAndHandlesDegenerateInputs() {
        // 钳制到头/到尾
        assertEquals(600_000L, PlayerGestureMath.seekTargetMs(590_000L, 5_000f, 1000f, 600_000L))
        assertEquals(0L, PlayerGestureMath.seekTargetMs(3_000L, -5_000f, 1000f, 600_000L))
        // 片长未知 / 宽度为 0：不产生位移
        assertEquals(5_000L, PlayerGestureMath.seekTargetMs(5_000L, 500f, 1000f, 0L))
        assertEquals(5_000L, PlayerGestureMath.seekTargetMs(5_000L, 500f, 0f, 600_000L))
    }

    // ============ 音量 ============

    @Test
    fun volumeSwipeUpIncreasesAndClamps() {
        // 上滑（dy 负）增大；整屏高 1000px、15 格：半屏 = 7~8 格
        assertEquals(8, PlayerGestureMath.volumeFromDrag(1, -500f, 1000f, 15))
        // 钳制 0..max
        assertEquals(15, PlayerGestureMath.volumeFromDrag(10, -5_000f, 1000f, 15))
        assertEquals(0, PlayerGestureMath.volumeFromDrag(5, 5_000f, 1000f, 15))
    }

    @Test
    fun volumeSensitivityScalesDelta() {
        // 灵敏度 2.0：半屏 = 满量程
        assertEquals(15, PlayerGestureMath.volumeFromDrag(0, -500f, 1000f, 15, sensitivity = 2f))
        // 灵敏度 0.5：半屏 = 1/4 量程（7.5 档按档位截断，与 Flutter 版 truncate 一致）
        assertEquals(3, PlayerGestureMath.volumeFromDrag(0, -500f, 1000f, 15, sensitivity = 0.5f))
    }

    @Test
    fun volumeHandlesDegenerateInputs() {
        assertEquals(3, PlayerGestureMath.volumeFromDrag(3, -500f, 0f, 15))
        assertEquals(3, PlayerGestureMath.volumeFromDrag(3, -500f, 1000f, 0))
    }

    @Test
    fun volumePercentConversionRoundTrips() {
        // 15 档 ↔ 百分比：0 / 50 / 100
        assertEquals(0, PlayerGestureMath.volumeStepsOf(0, 15))
        assertEquals(8, PlayerGestureMath.volumeStepsOf(50, 15))
        assertEquals(15, PlayerGestureMath.volumeStepsOf(100, 15))
        assertEquals(0, PlayerGestureMath.volumePercentOf(0, 15))
        assertEquals(100, PlayerGestureMath.volumePercentOf(15, 15))
        // 退化输入
        assertEquals(0, PlayerGestureMath.volumeStepsOf(50, 0))
        assertEquals(0, PlayerGestureMath.volumePercentOf(5, 0))
    }

    @Test
    fun volumePercentFromDragClampsAndUsesSensitivity() {
        // 上滑半屏 = +50%
        assertEquals(50f, PlayerGestureMath.volumePercentFromDrag(0f, -500f, 1000f), 1e-3f)
        // 上限 / 下限钳制
        assertEquals(100f, PlayerGestureMath.volumePercentFromDrag(90f, -5_000f, 1000f), 1e-3f)
        assertEquals(0f, PlayerGestureMath.volumePercentFromDrag(10f, 5_000f, 1000f), 1e-3f)
        // 2 倍灵敏度：半屏走满
        assertEquals(100f, PlayerGestureMath.volumePercentFromDrag(0f, -500f, 1000f, 2f), 1e-3f)
        // 高度为 0：保持起始值
        assertEquals(30f, PlayerGestureMath.volumePercentFromDrag(30f, -500f, 0f), 1e-3f)
    }

    // ============ 亮度 ============

    @Test
    fun brightnessSwipeUpIncreasesAndClamps() {
        assertEquals(0.75f, PlayerGestureMath.brightnessFromDrag(0.25f, -500f, 1000f), 1e-4f)
        // 防全黑下限 0.02，到顶 1
        assertEquals(0.02f, PlayerGestureMath.brightnessFromDrag(0.3f, 5_000f, 1000f), 1e-4f)
        assertEquals(1f, PlayerGestureMath.brightnessFromDrag(0.9f, -5_000f, 1000f), 1e-4f)
    }

    @Test
    fun brightnessDefaultsFromMidWhenSystemDefault() {
        // -1f = 跟随系统亮度：取 0.5 起步
        assertEquals(0.75f, PlayerGestureMath.brightnessFromDrag(-1f, -250f, 1000f), 1e-4f)
    }

    @Test
    fun brightnessSensitivityScalesDelta() {
        // 灵敏度 2.0：上滑 250px = +0.5
        assertEquals(1f, PlayerGestureMath.brightnessFromDrag(0.5f, -250f, 1000f, 2f), 1e-4f)
        // 灵敏度 0.5：上滑 250px = +0.125
        assertEquals(0.625f, PlayerGestureMath.brightnessFromDrag(0.5f, -250f, 1000f, 0.5f), 1e-4f)
    }

    // ============ 长按动态调速 ============

    @Test
    fun dynamicSpeedPresetsCoverRange() {
        val presets = PlayerGestureMath.dynamicSpeedPresets()
        assertEquals(listOf(1.5f, 2f, 2.5f, 3f, 3.5f, 4f), presets)
    }

    @Test
    fun dynamicSpeedIndexScalesAtSixSpansPerScreen() {
        val presets = PlayerGestureMath.dynamicSpeedPresets()
        val range = presets.size - 1
        // 从最低档起步：1/6 屏 ≈ 走满整个区间
        assertEquals(range, PlayerGestureMath.dynamicSpeedIndex(w / 6f, w, 0, presets.size))
        // 不滑动：保持起始档
        assertEquals(2, PlayerGestureMath.dynamicSpeedIndex(0f, w, 2, presets.size))
        // 左滑钳制到最低档
        assertEquals(0, PlayerGestureMath.dynamicSpeedIndex(-w, w, 3, presets.size))
        // 右滑钳制到最高档
        assertEquals(range, PlayerGestureMath.dynamicSpeedIndex(w, w, 0, presets.size))
        // 退化输入
        assertEquals(2, PlayerGestureMath.dynamicSpeedIndex(100f, 0f, 2, presets.size))
    }

    @Test
    fun nearestSpeedPresetPicksClosest() {
        val presets = PlayerGestureMath.dynamicSpeedPresets()
        assertEquals(0, PlayerGestureMath.nearestSpeedPresetIndex(1.4f, presets))
        assertEquals(1, PlayerGestureMath.nearestSpeedPresetIndex(2.0f, presets))
        assertEquals(1, PlayerGestureMath.nearestSpeedPresetIndex(2.1f, presets))
        assertEquals(5, PlayerGestureMath.nearestSpeedPresetIndex(9f, presets))
        assertEquals(0, PlayerGestureMath.nearestSpeedPresetIndex(2f, emptyList()))
    }

    // ============ 双指缩放 ============

    @Test
    fun zoomScaleClampsToRange() {
        assertEquals(2f, PlayerGestureMath.zoomScale(1f, 2f), 1e-4f)
        // 最大 4x
        assertEquals(4f, PlayerGestureMath.zoomScale(1f, 10f), 1e-4f)
        // 允许缩小：最小 0.75x
        assertEquals(0.75f, PlayerGestureMath.zoomScale(1f, 0.2f), 1e-4f)
        // 禁止缩小：最小 1.0x
        assertEquals(1f, PlayerGestureMath.zoomScale(1f, 0.2f, allowShrink = false), 1e-4f)
    }

    @Test
    fun zoomStepKeepsFocalPointAnchored() {
        // 1x → 2x，焦点在视口中心（0）：偏移保持 0
        val centered = PlayerGestureMath.zoomStep(
            current = PlayerGestureMath.ZoomTransform(),
            gestureZoom = 2f,
            centroidX = 0f,
            centroidY = 0f,
            panX = 0f,
            panY = 0f,
            viewportWidth = 1000f,
            viewportHeight = 1000f,
        )
        assertEquals(2f, centered.scale, 1e-4f)
        assertEquals(0f, centered.offsetX, 1e-4f)
        assertEquals(0f, centered.offsetY, 1e-4f)

        // 焦点在中心右侧 100px：放大后偏移 = 100 - (100 - 0) * 2 = -100
        val offset = PlayerGestureMath.zoomStep(
            current = PlayerGestureMath.ZoomTransform(),
            gestureZoom = 2f,
            centroidX = 100f,
            centroidY = 0f,
            panX = 0f,
            panY = 0f,
            viewportWidth = 1000f,
            viewportHeight = 1000f,
        )
        assertEquals(-100f, offset.offsetX, 1e-4f)
    }

    @Test
    fun zoomOffsetIsClampedToViewport() {
        // 2x 缩放：最大偏移 ±(2-1)*1000/2 = ±500
        assertEquals(500f, PlayerGestureMath.clampZoomOffsetX(9_999f, 2f, 1000f), 1e-4f)
        assertEquals(-500f, PlayerGestureMath.clampZoomOffsetX(-9_999f, 2f, 1000f), 1e-4f)
        // 1x：归中
        assertEquals(0f, PlayerGestureMath.clampZoomOffsetX(120f, 1f, 1000f), 1e-4f)
        // 视口为 0：原样返回
        assertEquals(120f, PlayerGestureMath.clampZoomOffsetX(120f, 2f, 0f), 1e-4f)
    }

    @Test
    fun zoomStepIgnoresInvalidZoomFactor() {
        val state = PlayerGestureMath.ZoomTransform(scale = 2f, offsetX = 10f, offsetY = 0f)
        val step = PlayerGestureMath.zoomStep(
            current = state,
            gestureZoom = Float.NaN,
            centroidX = 0f,
            centroidY = 0f,
            panX = 0f,
            panY = 0f,
            viewportWidth = 1000f,
            viewportHeight = 1000f,
        )
        // NaN 视为 1（不缩放），偏移不变
        assertEquals(2f, step.scale, 1e-4f)
        assertEquals(10f, step.offsetX, 1e-4f)
    }

    @Test
    fun zoomTransformReportsZoomedState() {
        assertFalse(PlayerGestureMath.ZoomTransform().isZoomed)
        assertTrue(PlayerGestureMath.ZoomTransform(scale = 1.5f).isZoomed)
        assertTrue(PlayerGestureMath.ZoomTransform(offsetX = 3f).isZoomed)
    }

    // ============ 死区 ============

    @Test
    fun verticalDeadZonesAtTopAndBottomEightPercent() {
        // 8% – 92% 之间允许
        assertTrue(PlayerGestureMath.isVerticalGestureAllowed(500f, h))
        assertTrue(PlayerGestureMath.isVerticalGestureAllowed(80f, h))
        assertTrue(PlayerGestureMath.isVerticalGestureAllowed(920f, h))
        // 顶部/底部 8% 拦截
        assertFalse(PlayerGestureMath.isVerticalGestureAllowed(10f, h))
        assertFalse(PlayerGestureMath.isVerticalGestureAllowed(990f, h))
        // 高度为 0：拦截
        assertFalse(PlayerGestureMath.isVerticalGestureAllowed(100f, 0f))
    }

    @Test
    fun horizontalDeadZoneAtRightEightPercent() {
        assertTrue(PlayerGestureMath.isHorizontalGestureAllowed(100f, w))
        assertTrue(PlayerGestureMath.isHorizontalGestureAllowed(736f, w))
        // 右侧 8% 拦截（系统返回手势）
        assertFalse(PlayerGestureMath.isHorizontalGestureAllowed(790f, w))
        assertFalse(PlayerGestureMath.isHorizontalGestureAllowed(100f, 0f))
    }
}
