package io.xlist.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import io.xlist.player.DoubleTapMode
import io.xlist.player.PlayerGestureSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手势会话状态（[PlayerGestureController]）：双击/长按/水平 seek/竖直音量亮度/双指缩放/锁定态。
 *
 * 播放器与系统音量亮度全部用假实现 —— 不碰 ExoPlayer / AudioManager / Activity。
 */
class PlayerGestureControllerTest {

    private class FakePlayer(
        var position: Long = 30_000L,
        var duration: Long = 600_000L,
    ) : PlayerControl {
        var toggleCount = 0
        var lastSeek: Long? = null
        var seekCount = 0
        var lastSpeed: Float? = null

        override val positionMs: Long get() = position
        override val durationMs: Long get() = duration

        override fun togglePlayPause() {
            toggleCount++
        }

        override fun seekTo(positionMs: Long) {
            lastSeek = positionMs
            seekCount++
            position = positionMs
        }

        override fun setSpeed(speed: Float) {
            lastSpeed = speed
        }
    }

    private class FakeVolume(var value: Float = 50f) : SystemVolumeControl {
        override fun percent(): Float = value
        override fun setPercent(percent: Float) {
            value = percent.coerceIn(0f, 100f)
        }
    }

    private class FakeBrightness(var value: Float = 0.4f) : SystemBrightnessControl {
        override fun current(): Float = value
        override fun set(value: Float) {
            this.value = value
        }
    }

    private var settings = PlayerGestureSettings()
    private var clock = 0L
    private val player = FakePlayer()
    private val volume = FakeVolume()
    private val brightness = FakeBrightness()
    private val viewport = IntSize(1080, 1920)
    private val controller = PlayerGestureController(
        settings = { settings },
        player = player,
        volume = volume,
        brightness = brightness,
        now = { clock },
    )

    // ============ 控制层 / 锁定 ============

    @Test
    fun tapTogglesControls() {
        assertTrue(controller.controlsVisible)
        controller.onTap()
        assertFalse(controller.controlsVisible)
        controller.onTap()
        assertTrue(controller.controlsVisible)
    }

    @Test
    fun lockedTapTogglesUnlockButton() {
        controller.toggleLock()
        assertTrue(controller.locked)
        assertFalse(controller.controlsVisible)
        assertTrue(controller.unlockVisible)

        controller.onTap()
        assertFalse(controller.unlockVisible)
        controller.onTap()
        assertTrue(controller.unlockVisible)

        controller.unlock()
        assertFalse(controller.locked)
        assertTrue(controller.controlsVisible)
    }

    @Test
    fun autoHideIsIgnoredWhileLocked() {
        controller.toggleLock()
        controller.hideControls()
        assertFalse(controller.controlsVisible)
        // 锁定态不受控制层自动隐藏影响（解锁按钮单独计时）
        controller.hideUnlock()
        assertFalse(controller.unlockVisible)
    }

    @Test
    fun revealControlsRestoresHiddenBar() {
        controller.onTap() // 收起
        assertFalse(controller.controlsVisible)
        controller.revealControls()
        assertTrue(controller.controlsVisible)
        // 已可见时重复调用不改变状态
        controller.revealControls()
        assertTrue(controller.controlsVisible)
    }

    // ============ 双击 ============

    @Test
    fun doubleTapPauseModeTogglesPlayback() {
        settings = settings.copy(doubleTapMode = DoubleTapMode.PAUSE)
        controller.onDoubleTap(Offset(10f, 10f), viewport)
        assertEquals(1, player.toggleCount)
        assertNull(player.lastSeek)
    }

    @Test
    fun doubleTapSeekModeSeeksByConfiguredSeconds() {
        settings = settings.copy(doubleTapMode = DoubleTapMode.SEEK, seekSeconds = 15)
        // 左半屏 → 快退 15 秒
        controller.onDoubleTap(Offset(100f, 500f), viewport)
        assertEquals(15_000L, player.lastSeek)
        assertNotNull(controller.hud)
        assertEquals(GestureHudKind.SEEK_BACKWARD, controller.hud?.kind)

        // 右半屏 → 快进 15 秒
        controller.onDoubleTap(Offset(900f, 500f), viewport)
        assertEquals(30_000L, player.lastSeek)
        assertEquals(GestureHudKind.SEEK_FORWARD, controller.hud?.kind)
        assertEquals(0, player.toggleCount)
    }

    @Test
    fun doubleTapMidVideoPausesInsteadOfSeeking() {
        settings = settings.copy(doubleTapMode = DoubleTapMode.MIXED)
        controller.onDoubleTap(Offset(540f, 500f), viewport) // 中央 40%
        assertEquals(1, player.toggleCount)
        assertNull(player.lastSeek)
    }

    @Test
    fun doubleTapSeekClampsToVideoBounds() {
        settings = settings.copy(doubleTapMode = DoubleTapMode.SEEK, seekSeconds = 30)
        player.position = 5_000L
        controller.onDoubleTap(Offset(100f, 500f), viewport)
        assertEquals(0L, player.lastSeek)
    }

    @Test
    fun lockedDoubleTapIsBlockedUnlessExempt() {
        controller.toggleLock()
        controller.onDoubleTap(Offset(100f, 500f), viewport)
        assertEquals(0, player.toggleCount)
        assertNull(player.lastSeek)

        settings = settings.copy(lockGestureExempt = true)
        controller.onDoubleTap(Offset(100f, 500f), viewport)
        assertEquals(1, player.toggleCount)
        assertNull(player.lastSeek) // 豁免只放行播放/暂停
    }

    // ============ 竖直拖动：音量 / 亮度 ============

    @Test
    fun verticalSwipeRightHalfAdjustsVolume() {
        // 起始 50%，上滑 1/4 屏（灵敏度 1.0 → +25%）
        controller.onSwipeStart()
        controller.onVerticalSwipe(-480f, isLeftHalf = false, viewportHeight = 1920f)
        assertEquals(75f, volume.value, 0.5f)
        assertEquals(GestureHudKind.VOLUME, controller.hud?.kind)

        // 继续下滑半屏 → 25%
        controller.onVerticalSwipe(960f, isLeftHalf = false, viewportHeight = 1920f)
        assertEquals(25f, volume.value, 0.5f)
    }

    @Test
    fun volumeSensitivityIsApplied() {
        settings = settings.copy(volumeSensitivity = 2f)
        controller.onSwipeStart()
        controller.onVerticalSwipe(-480f, isLeftHalf = false, viewportHeight = 1920f)
        // 2 倍灵敏度：1/4 屏 = +50%
        assertEquals(100f, volume.value, 0.5f)
    }

    @Test
    fun verticalSwipeLeftHalfAdjustsBrightness() {
        brightness.value = 0.4f
        controller.onSwipeStart()
        controller.onVerticalSwipe(-480f, isLeftHalf = true, viewportHeight = 1920f)
        // 上滑 1/4 屏 → +0.25
        assertEquals(0.65f, brightness.value, 0.01f)
        assertEquals(GestureHudKind.BRIGHTNESS, controller.hud?.kind)
    }

    // ============ 水平拖动 seek ============

    @Test
    fun horizontalSwipeShowsPreviewAndSeeks() {
        clock = 1_000L
        controller.onSwipeStart()
        // 右滑 1/4 屏 = +22.5 秒
        controller.onHorizontalSwipe(270f, 1080f)
        val preview = controller.seekPreview
        assertNotNull(preview)
        assertTrue(preview!!.visible)
        assertEquals(52_500L, preview.targetMs)
        assertEquals(22_500L, preview.deltaMs)
        assertEquals(52_500L, player.lastSeek)
    }

    @Test
    fun horizontalSwipeSeekIsThrottled() {
        clock = 1_000L
        controller.onSwipeStart()
        controller.onHorizontalSwipe(270f, 1080f)
        assertEquals(1, player.seekCount)

        // 节流窗口内只更新预览，不重复下发 seek
        clock = 1_050L
        controller.onHorizontalSwipe(300f, 1080f)
        assertEquals(1, player.seekCount)
        assertEquals(55_000L, controller.seekPreview?.targetMs)

        // 超过节流间隔 → 下发最新目标
        clock = 1_200L
        controller.onHorizontalSwipe(330f, 1080f)
        assertEquals(2, player.seekCount)
        assertEquals(57_500L, player.lastSeek)
    }

    @Test
    fun swipeEndCommitsFinalTargetAndHidesPreview() {
        clock = 1_000L
        controller.onSwipeStart()
        controller.onHorizontalSwipe(270f, 1080f)
        clock = 1_010L
        controller.onHorizontalSwipe(324f, 1080f) // 节流窗口内
        controller.onSwipeEnd()
        // 松手补一次最终落点
        assertEquals(57_000L, player.lastSeek)
        assertFalse(controller.seekPreview!!.visible)
    }

    @Test
    fun swipeCancelRestoresStartPosition() {
        clock = 1_000L
        controller.onSwipeStart()
        controller.onHorizontalSwipe(540f, 1080f)
        controller.onSwipeCancel()
        // 撤销：回到手势起点
        assertEquals(30_000L, player.lastSeek)
        assertNull(controller.seekPreview)
    }

    @Test
    fun horizontalSwipeWithUnknownDurationIsIgnored() {
        player.duration = 0L
        controller.onSwipeStart()
        controller.onHorizontalSwipe(270f, 1080f)
        assertNull(controller.seekPreview)
    }

    // ============ 长按倍速 ============

    @Test
    fun longPressAppliesSpeedAndRestoresOnRelease() {
        settings = settings.copy(longPressSpeed = 2f)
        controller.onLongPressStart()
        assertEquals(2f, player.lastSpeed)
        assertEquals(2f, controller.longPressSpeed, 0.01f)
        assertFalse(controller.speedBarVisible)

        // 长按期间右滑 1/6 屏 → 走满整个动态区间（最高 4x）
        controller.onLongPressUpdate(Offset(500f, 500f), Offset(680f, 500f), 1080f)
        assertEquals(4f, player.lastSpeed)
        assertTrue(controller.speedBarVisible)

        controller.onLongPressEnd()
        assertEquals(1f, player.lastSpeed)
        assertEquals(0f, controller.longPressSpeed, 0.01f)
        assertFalse(controller.speedBarVisible)
    }

    @Test
    fun longPressLeftSwipeDropsToMinimumSpeed() {
        settings = settings.copy(longPressSpeed = 4f)
        controller.onLongPressStart()
        // 起点 4x，左滑一屏 → 最低档 1.5x
        controller.onLongPressUpdate(Offset(800f, 500f), Offset(0f, 500f), 1080f)
        assertEquals(1.5f, player.lastSpeed)
    }

    @Test
    fun lockedLongPressIsIgnored() {
        controller.toggleLock()
        controller.onLongPressStart()
        assertNull(player.lastSpeed)
        assertEquals(0f, controller.longPressSpeed, 0.01f)
    }

    // ============ 双指缩放 ============

    @Test
    fun zoomUpdateScalesAndClampsOffset() {
        controller.onZoomStart()
        controller.onZoomUpdate(
            centroid = Offset(540f, 960f),
            gestureZoom = 2f,
            pan = Offset.Zero,
            viewport = viewport,
        )
        assertEquals(2f, controller.zoom.scale, 0.01f)
        assertTrue(controller.zoom.isZoomed)

        // 平移越界 → 钳制到 ±(scale-1)*视口/2
        controller.onZoomUpdate(
            centroid = Offset(540f, 960f),
            gestureZoom = 1f,
            pan = Offset(10_000f, 10_000f),
            viewport = viewport,
        )
        assertEquals(540f, controller.zoom.offsetX, 1f)
        assertEquals(960f, controller.zoom.offsetY, 1f)

        controller.resetZoom()
        assertFalse(controller.zoom.isZoomed)
    }

    @Test
    fun lockedZoomIsIgnored() {
        controller.toggleLock()
        controller.onZoomUpdate(
            centroid = Offset(540f, 960f),
            gestureZoom = 2f,
            pan = Offset.Zero,
            viewport = viewport,
        )
        assertFalse(controller.zoom.isZoomed)
    }

    // ============ HUD ============

    @Test
    fun dismissHudClearsState() {
        settings = settings.copy(doubleTapMode = DoubleTapMode.SEEK)
        controller.onDoubleTap(Offset(100f, 500f), viewport)
        assertNotNull(controller.hud)
        controller.dismissHud()
        assertNull(controller.hud)
    }

    @Test
    fun dismissSeekPreviewOnlyWhenHidden() {
        clock = 1_000L
        controller.onSwipeStart()
        controller.onHorizontalSwipe(270f, 1080f)
        controller.dismissSeekPreview() // 拖动中（visible=true）不清理
        assertNotNull(controller.seekPreview)

        controller.onSwipeEnd()
        controller.dismissSeekPreview()
        assertNull(controller.seekPreview)
    }
}
