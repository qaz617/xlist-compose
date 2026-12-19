package io.xlist.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import io.xlist.player.PlayerGestureSettings
import kotlin.math.roundToInt

/** 播放器控制（由播放页用 ExoPlayer / ViewModel 实现） */
interface PlayerControl {
    val positionMs: Long
    val durationMs: Long
    fun togglePlayPause()
    fun seekTo(positionMs: Long)

    /** 临时倍速（长按倍速 / 恢复用户倍速） */
    fun setSpeed(speed: Float)
}

/** 系统音量（百分比 0 – 100，播放页用 AudioManager 实现） */
interface SystemVolumeControl {
    fun percent(): Float
    fun setPercent(percent: Float)
}

/** 窗口亮度（0 – 1；-1f = 跟随系统，播放页用 Activity window 实现） */
interface SystemBrightnessControl {
    fun current(): Float
    fun set(value: Float)
}

/** 手势 HUD 种类 */
enum class GestureHudKind { VOLUME, BRIGHTNESS, SEEK_BACKWARD, SEEK_FORWARD }

/**
 * 手势反馈 HUD：[progress] 为音量/亮度进度（0..1），[text] 为展示文案
 * （音量/亮度显示百分比，快进快退显示「快进 10 秒」）。
 */
data class GestureHud(
    val kind: GestureHudKind,
    val text: String,
    val progress: Float = 0f,
)

/** 水平滑动 seek 预览（目标位置 + 相对起点的位移；[visible] 松手后淡出） */
data class SwipeSeekPreview(val targetMs: Long, val deltaMs: Long, val visible: Boolean)

/**
 * 播放页手势会话状态（移植自 xiaomiao-player 的 PlayerSessionState 手势子集）。
 *
 * 把「必须跨手势帧保持一致」的累加器与系统副作用收敛到一处：
 * 音量/亮度（起始值 + 累计位移）、水平滑动 seek（起点 + 目标 + 节流）、
 * 长按倍速（起始档位 + 动态档位）、双指缩放（倍率 + 平移 + 边界钳制），
 * 以及控制层显隐 / 锁定态。
 *
 * **可测性**：对播放器与系统的副作用全部经接口注入（[PlayerControl] /
 * [SystemVolumeControl] / [SystemBrightnessControl]），时间也注入 —— 单测可传假实现，
 * 不碰 ExoPlayer / AudioManager / Activity。
 */
class PlayerGestureController(
    private val settings: () -> PlayerGestureSettings,
    private val player: PlayerControl,
    private val volume: SystemVolumeControl,
    private val brightness: SystemBrightnessControl,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    // ── 控制层 / 锁定态 ────────────────────────────────────

    var controlsVisible by mutableStateOf(true)
        private set

    var locked by mutableStateOf(false)
        private set

    /** 锁定态下呼出的解锁按钮（单击切换，3 秒后自动收回） */
    var unlockVisible by mutableStateOf(false)
        private set

    /** 控制层自动隐藏计时令牌：每次交互 +1，UI 侧 LaunchedEffect(tick) 重新计时 */
    var controlsTick by mutableIntStateOf(0)
        private set

    var unlockTick by mutableIntStateOf(0)
        private set

    // ── HUD ───────────────────────────────────────────────

    var hud by mutableStateOf<GestureHud?>(null)
        private set

    /** HUD 自动隐藏计时令牌（拖动中持续更新即自动续期） */
    var hudTick by mutableIntStateOf(0)
        private set

    // ── 水平滑动 seek ──────────────────────────────────────

    var seekPreview by mutableStateOf<SwipeSeekPreview?>(null)
        private set

    private var seekStartMs = 0L
    private var pendingSeekMs: Long? = null
    private var lastSeekAt = 0L

    // ── 竖直拖动（音量 / 亮度） ────────────────────────────

    private var volumeStartPercent = 0f
    private var brightnessStart = -1f
    private var verticalDy = 0f

    // ── 长按倍速 ──────────────────────────────────────────

    /** 长按期间的当前倍速（0 = 未长按） */
    var longPressSpeed by mutableFloatStateOf(0f)
        private set

    var speedBarVisible by mutableStateOf(false)
        private set

    private var speedStartIndex = 0

    // ── 双指缩放 ──────────────────────────────────────────

    var zoom by mutableStateOf(PlayerGestureMath.ZoomTransform())
        private set

    // ============ 控制层 / 锁定 ============

    fun onTap() {
        if (locked) {
            unlockVisible = !unlockVisible
            unlockTick++
            return
        }
        controlsVisible = !controlsVisible
        controlsTick++
    }

    fun toggleLock() {
        locked = !locked
        if (locked) {
            controlsVisible = false
            unlockVisible = true
            unlockTick++
        } else {
            unlockVisible = false
            controlsVisible = true
            controlsTick++
        }
    }

    fun unlock() {
        if (locked) toggleLock()
    }

    /** 用户操作控制层（点按钮 / 拖进度条）后重新计时自动隐藏 */
    fun notifyInteraction() {
        controlsTick++
    }

    /** 自动隐藏计时到点：控制层收起（锁定态不收起，解锁按钮单独计时） */
    fun hideControls() {
        if (locked) return
        controlsVisible = false
    }

    /** 显式呼出控制层（暂停时用：播完/手动暂停都让用户看到播放键） */
    fun revealControls() {
        if (locked || controlsVisible) return
        controlsVisible = true
        controlsTick++
    }

    /** 解锁按钮自动收回 */
    fun hideUnlock() {
        if (!locked) return
        unlockVisible = false
    }

    // ============ 双击 ============

    fun onDoubleTap(position: Offset, viewport: IntSize) {
        val s = settings()
        val action = PlayerGestureMath.resolveDoubleTap(
            locked = locked,
            lockExempt = s.lockGestureExempt,
            dx = position.x,
            width = viewport.width.toFloat(),
            mode = s.doubleTapMode,
        )
        when (action) {
            null -> Unit
            DoubleTapGesture.PAUSE_TOGGLE -> player.togglePlayPause()
            DoubleTapGesture.SEEK_BACKWARD -> seekBySeconds(-s.seekSeconds, GestureHudKind.SEEK_BACKWARD)
            DoubleTapGesture.SEEK_FORWARD -> seekBySeconds(s.seekSeconds, GestureHudKind.SEEK_FORWARD)
        }
    }

    private fun seekBySeconds(seconds: Int, kind: GestureHudKind) {
        val target = PlayerGestureMath.seekBy(player.positionMs, seconds * 1000L, player.durationMs)
        player.seekTo(target)
        val text = if (kind == GestureHudKind.SEEK_FORWARD) "快进 $seconds 秒" else "快退 $seconds 秒"
        showHud(GestureHud(kind = kind, text = text))
    }

    // ============ 长按倍速 ============

    fun onLongPressStart() {
        if (locked) return
        val s = settings()
        val presets = PlayerGestureMath.dynamicSpeedPresets()
        speedStartIndex = PlayerGestureMath.nearestSpeedPresetIndex(s.longPressSpeed, presets)
        longPressSpeed = s.longPressSpeed
        speedBarVisible = false
        player.setSpeed(s.longPressSpeed)
        controlsTick++ // 长按期间不自动隐藏控制层
    }

    /** 长按期间左右滑动：临时调整长按倍速（1.5 – 4.0，间隔 0.5，离散） */
    fun onLongPressUpdate(down: Offset, current: Offset, viewportWidth: Float) {
        if (locked || longPressSpeed <= 0f) return
        val presets = PlayerGestureMath.dynamicSpeedPresets()
        val index = PlayerGestureMath.dynamicSpeedIndex(
            dxPixels = current.x - down.x,
            widthPx = viewportWidth,
            startIndex = speedStartIndex,
            presetCount = presets.size,
        )
        val speed = presets[index]
        if (kotlin.math.abs(speed - longPressSpeed) < 0.01f) return
        longPressSpeed = speed
        player.setSpeed(speed)
        speedBarVisible = true
    }

    fun onLongPressEnd() {
        if (longPressSpeed <= 0f) return
        longPressSpeed = 0f
        speedBarVisible = false
        player.setSpeed(1f) // 恢复用户倍速（当前无倍速面板，基准 = 1.0x）
        controlsTick++
    }

    // ============ 单指方向滑动 ============

    fun onSwipeStart() {
        if (locked) return
        seekStartMs = player.positionMs
        verticalDy = 0f
        volumeStartPercent = volume.percent()
        brightnessStart = brightness.current()
        controlsTick++
    }

    fun onHorizontalSwipe(totalDx: Float, viewportWidth: Float) {
        if (locked) return
        val duration = player.durationMs
        if (duration <= 0L) return
        val target = PlayerGestureMath.seekTargetMs(seekStartMs, totalDx, viewportWidth, duration)
        pendingSeekMs = target
        seekPreview = SwipeSeekPreview(target, target - seekStartMs, visible = true)
        commitSeekIfDue()
    }

    fun onVerticalSwipe(dy: Float, isLeftHalf: Boolean, viewportHeight: Float) {
        if (locked) return
        verticalDy += dy
        val s = settings()
        if (isLeftHalf) {
            val value = PlayerGestureMath.brightnessFromDrag(
                start = brightnessStart,
                dragDy = verticalDy,
                heightPx = viewportHeight,
                sensitivity = s.brightnessSensitivity,
            )
            brightness.set(value)
            showHud(
                GestureHud(
                    kind = GestureHudKind.BRIGHTNESS,
                    text = "亮度 ${(value * 100).roundToInt()}%",
                    progress = value,
                ),
            )
        } else {
            val percent = PlayerGestureMath.volumePercentFromDrag(
                startPercent = volumeStartPercent,
                dragDy = verticalDy,
                heightPx = viewportHeight,
                sensitivity = s.volumeSensitivity,
            )
            volume.setPercent(percent)
            showHud(
                GestureHud(
                    kind = GestureHudKind.VOLUME,
                    text = "音量 ${percent.roundToInt()}%",
                    progress = percent / 100f,
                ),
            )
        }
    }

    fun onSwipeEnd() {
        pendingSeekMs?.let { player.seekTo(it) }
        pendingSeekMs = null
        seekPreview = seekPreview?.copy(visible = false)
        controlsTick++
    }

    /** 单指滑动被双指打断（意图改为缩放）：撤销已发生的 seek */
    fun onSwipeCancel() {
        if (seekPreview != null) {
            player.seekTo(seekStartMs)
            pendingSeekMs = null
        }
        seekPreview = null
    }

    /** 拖动中节流下发 seek（ExoPlayer 的 seek 是串行队列，按帧发会越排越长） */
    private fun commitSeekIfDue() {
        val target = pendingSeekMs ?: return
        val t = now()
        if (t - lastSeekAt < SEEK_THROTTLE_MS) return
        lastSeekAt = t
        player.seekTo(target)
    }

    /** 预览浮层淡出后清理（UI 延迟调用） */
    fun dismissSeekPreview() {
        if (seekPreview?.visible == false) seekPreview = null
    }

    fun dismissHud() {
        hud = null
    }

    private fun showHud(state: GestureHud) {
        hud = state
        hudTick++
    }

    // ============ 双指缩放 ============

    fun onZoomStart() {
        if (locked) return
        controlsTick++
    }

    fun onZoomUpdate(centroid: Offset, gestureZoom: Float, pan: Offset, viewport: IntSize) {
        if (locked) return
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        zoom = PlayerGestureMath.zoomStep(
            current = zoom,
            gestureZoom = gestureZoom,
            centroidX = centroid.x - w / 2f,
            centroidY = centroid.y - h / 2f,
            panX = pan.x,
            panY = pan.y,
            viewportWidth = w,
            viewportHeight = h,
            allowShrink = settings().enableShrinkVideo,
        )
    }

    fun onZoomEnd() {
        controlsTick++
    }

    fun resetZoom() {
        zoom = PlayerGestureMath.ZoomTransform()
    }

    companion object {
        /** 拖动 seek 的节流间隔 */
        const val SEEK_THROTTLE_MS = 150L

        /** HUD 自动隐藏延迟 */
        const val HUD_HIDE_DELAY_MS = 1_200L

        /** 控制层自动隐藏延迟（播放中） */
        const val CONTROLS_HIDE_DELAY_MS = 3_000L
    }
}
