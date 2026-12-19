package io.xlist.ui.player

import io.xlist.player.DoubleTapMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** 双击手势判定结果 */
enum class DoubleTapGesture {
    /** 切换播放/暂停 */
    PAUSE_TOGGLE,

    /** 快退 */
    SEEK_BACKWARD,

    /** 快进 */
    SEEK_FORWARD,
}

/**
 * 视频播放手势的数值计算（纯函数，UI 无关，便于单测）。
 *
 * 语义对齐 xiaomiao-player（MX Player / PiliPlus 口径）：
 * - 水平拖动 = 实时 seek，整屏宽度对应固定 90 秒（绝对量，长片短片手感一致）；
 * - 左半屏竖滑 = 屏幕亮度、右半屏竖滑 = 媒体音量（整屏高度 = 满量程，可乘灵敏度倍率）；
 * - 双击 = 暂停 / 左退右进 / 混合（中央 40% 暂停，两侧各 30% 进退）；
 * - 长按 500ms 倍速，长按期间左右滑动动态调速（1.5x – 4.0x，间隔 0.5x，满屏 6 个跨度）；
 * - 双指 = 缩放 + 平移画面（0.75x – 4x，缩放/平移边界不露黑边）。
 */
object PlayerGestureMath {

    /** 水平滑动 seek：满屏宽度对应的秒数（PiliPlus 默认绝对档位 90 秒） */
    const val SWIPE_SEEK_SECONDS_PER_FULL_WIDTH = 90f

    /** 单指位移判定阈值（px）：超过才分类方向 */
    const val DRAG_SLOP_PX = 20f

    /** 方向确认延迟：给第二根手指留加入时间（防双指捏合误判为滑动） */
    const val CLASSIFY_DELAY_MS = 80L

    /** 长按倍速触发时长 */
    const val LONG_PRESS_MS = 500L

    /** 顶部/底部垂直手势死区（避让下拉通知栏/上滑手势） */
    const val VERTICAL_DEAD_ZONE_RATIO = 0.08f

    /** 右侧水平手势死区（避让系统返回手势） */
    const val HORIZONTAL_DEAD_ZONE_RATIO = 0.08f

    /** 亮度下限：全黑后看不见 HUD，留一点可见度 */
    const val MIN_BRIGHTNESS = 0.02f

    /** 双指缩放最小/最大倍率 */
    const val MIN_ZOOM = 0.75f
    const val MAX_ZOOM = 4f

    /** 长按动态调速档位区间与间隔 */
    const val MIN_DYNAMIC_SPEED = 1.5f
    const val MAX_DYNAMIC_SPEED = 4f
    const val DYNAMIC_SPEED_STEP = 0.5f

    /** 动态调速灵敏度：满屏宽度映射多少个「满区间跨度」（1/6 屏即可扫完整个区间） */
    const val DYNAMIC_SPEED_STEPS_PER_SCREEN_WIDTH = 6f

    /** 混合双击模式的中央区域占比（30% – 70%） */
    const val MIXED_CENTER_START = 0.3f
    const val MIXED_CENTER_END = 0.7f

    /** 边界容差（Float 十进制小数的比较误差） */
    private const val EDGE_EPSILON = 0.5f

    // ============ 双击 ============

    /** 根据双击横坐标 [dx]（相对宽度 [width]）与手势模式 [mode] 判定动作。 */
    fun classifyDoubleTap(dx: Float, width: Float, mode: DoubleTapMode): DoubleTapGesture = when (mode) {
        DoubleTapMode.PAUSE -> DoubleTapGesture.PAUSE_TOGGLE
        DoubleTapMode.SEEK ->
            if (dx < width / 2f) DoubleTapGesture.SEEK_BACKWARD else DoubleTapGesture.SEEK_FORWARD
        // 边界用容差包含：0.3f 这类十进制小数在 Float 里不精确（800f*0.3f = 240.00001），
        // 直接 >= 比较会把正好落在 30% 线上的点误判成快退。
        DoubleTapMode.MIXED -> when {
            dx >= width * MIXED_CENTER_START - EDGE_EPSILON &&
                dx <= width * MIXED_CENTER_END + EDGE_EPSILON -> DoubleTapGesture.PAUSE_TOGGLE
            dx < width * MIXED_CENTER_START -> DoubleTapGesture.SEEK_BACKWARD
            else -> DoubleTapGesture.SEEK_FORWARD
        }
    }

    /**
     * 解析一次双击的**最终动作**（锁定态豁免的唯一裁决点）：
     *
     * - 未锁定：与 [classifyDoubleTap] 完全一致；
     * - 锁定 + [lockExempt] 关闭：返回 null（不动作，保持「锁定 = 手势全拦」）；
     * - 锁定 + [lockExempt] 开启：恒为播放/暂停（跳进度正是锁定要防的误触，
     *   而播放/暂停误触的代价只是暂停一下）。
     */
    fun resolveDoubleTap(
        locked: Boolean,
        lockExempt: Boolean,
        dx: Float,
        width: Float,
        mode: DoubleTapMode,
    ): DoubleTapGesture? {
        if (locked) return if (lockExempt) DoubleTapGesture.PAUSE_TOGGLE else null
        return classifyDoubleTap(dx, width, mode)
    }

    /** 快进/快退：以 [startMs] 为起点位移 [deltaMs]，钳制在 [0, durationMs]。 */
    fun seekBy(startMs: Long, deltaMs: Long, durationMs: Long): Long {
        val target = startMs + deltaMs
        if (durationMs <= 0L) return target.coerceAtLeast(0L)
        return target.coerceIn(0L, durationMs)
    }

    // ============ 水平拖动 seek ============

    /** 每像素对应的 seek 毫秒数（整屏宽度 = [SWIPE_SEEK_SECONDS_PER_FULL_WIDTH] 秒） */
    fun swipeSeekMsPerPixel(widthPx: Float): Float {
        if (widthPx <= 0f) return 0f
        return SWIPE_SEEK_SECONDS_PER_FULL_WIDTH * 1000f / widthPx
    }

    /**
     * 水平拖动后的目标播放位置：以 [startMs] 为起点，滑动 [dragDx] 像素
     * （右滑为正 → 快进），钳制在 [0, durationMs]。
     */
    fun seekTargetMs(startMs: Long, dragDx: Float, widthPx: Float, durationMs: Long): Long {
        if (widthPx <= 0f) return startMs
        if (durationMs <= 0L) return startMs
        val deltaMs = (swipeSeekMsPerPixel(widthPx) * dragDx).toLong()
        return (startMs + deltaMs).coerceIn(0L, durationMs)
    }

    // ============ 竖直拖动：音量 / 亮度 ============

    /**
     * 音量：以 [startVolume]（档位）为起点，上滑（[dragDy] 为负）增大，
     * 整屏高度 = 满量程 × [sensitivity]。
     */
    fun volumeFromDrag(
        startVolume: Int,
        dragDy: Float,
        heightPx: Float,
        maxVolume: Int,
        sensitivity: Float = 1f,
    ): Int {
        if (heightPx <= 0f || maxVolume <= 0) return startVolume
        val delta = (-dragDy / heightPx * maxVolume * sensitivity).toInt()
        return (startVolume + delta).coerceIn(0, maxVolume)
    }

    /** 音量百分比（0 – 100）→ 系统音量档位 */
    fun volumeStepsOf(percent: Int, maxVolume: Int): Int {
        if (maxVolume <= 0) return 0
        return (percent.coerceIn(0, 100) / 100f * maxVolume).roundToInt().coerceIn(0, maxVolume)
    }

    /** 系统音量档位 → 百分比（0 – 100） */
    fun volumePercentOf(steps: Int, maxVolume: Int): Int {
        if (maxVolume <= 0) return 0
        return (steps.coerceIn(0, maxVolume) * 100f / maxVolume).roundToInt()
    }

    /**
     * 音量百分比手势：以 [startPercent]（0 – 100）为起点，累计纵向位移 [dragDy]，
     * 整屏高度 = 满量程 × [sensitivity]。
     */
    fun volumePercentFromDrag(
        startPercent: Float,
        dragDy: Float,
        heightPx: Float,
        sensitivity: Float = 1f,
    ): Float {
        if (heightPx <= 0f) return startPercent.coerceIn(0f, 100f)
        return (startPercent - dragDy / heightPx * 100f * sensitivity).coerceIn(0f, 100f)
    }

    /** 亮度：以 [start]（0..1；-1f = 跟随系统）为起点，上滑变亮。下限 [MIN_BRIGHTNESS]。 */
    fun brightnessFromDrag(
        start: Float,
        dragDy: Float,
        heightPx: Float,
        sensitivity: Float = 1f,
    ): Float {
        val base = if (start < 0f) 0.5f else start // -1f = 系统默认亮度，取中值起步
        if (heightPx <= 0f) return base.coerceIn(MIN_BRIGHTNESS, 1f)
        return (base - dragDy / heightPx * sensitivity).coerceIn(MIN_BRIGHTNESS, 1f)
    }

    // ============ 长按动态调速 ============

    /** 长按动态调速档位（1.5 – 4.0，间隔 0.5，离散） */
    fun dynamicSpeedPresets(
        min: Float = MIN_DYNAMIC_SPEED,
        max: Float = MAX_DYNAMIC_SPEED,
        step: Float = DYNAMIC_SPEED_STEP,
    ): List<Float> {
        if (step <= 0f || max < min) return listOf(min)
        val count = ((max - min) / step).roundToInt() + 1
        return List(count) { min + it * step }
    }

    /**
     * 动态调速：从 [startIndex] 档开始，横向滑动 [dxPixels] 像素后的目标档位索引。
     * 满屏宽度映射 `(presetCount - 1) × DYNAMIC_SPEED_STEPS_PER_SCREEN_WIDTH` 个档位跨度，
     * 即滑动约 1/6 屏即可跨越整个动态区间。
     */
    fun dynamicSpeedIndex(
        dxPixels: Float,
        widthPx: Float,
        startIndex: Int,
        presetCount: Int,
    ): Int {
        if (widthPx <= 0f || presetCount <= 0) return startIndex.coerceAtLeast(0)
        val range = presetCount - 1
        if (range <= 0) return 0
        val indexDelta = dxPixels / widthPx * range * DYNAMIC_SPEED_STEPS_PER_SCREEN_WIDTH
        return (startIndex + indexDelta.roundToInt()).coerceIn(0, range)
    }

    /** 取与 [speed] 最接近的档位索引（超出范围时钳制到边界） */
    fun nearestSpeedPresetIndex(speed: Float, presets: List<Float>): Int {
        if (presets.isEmpty()) return 0
        var best = 0
        var bestDist = Float.MAX_VALUE
        presets.forEachIndexed { index, preset ->
            val dist = abs(preset - speed)
            if (dist < bestDist) {
                bestDist = dist
                best = index
            }
        }
        return best
    }

    // ============ 双指缩放 / 平移 ============

    /** 画面缩放/平移状态（[offsetX]/[offsetY] 为相对视口中心的像素偏移） */
    data class ZoomTransform(
        val scale: Float = 1f,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
    ) {
        val isZoomed: Boolean
            get() = scale != 1f || offsetX != 0f || offsetY != 0f
    }

    /** 新的缩放倍率：以手势起始倍率 × 本次手势缩放因子，钳制最小（可禁缩小）与 4x */
    fun zoomScale(startScale: Float, gestureZoom: Float, allowShrink: Boolean = true): Float {
        val min = if (allowShrink) MIN_ZOOM else 1f
        return (startScale * gestureZoom).coerceIn(min, MAX_ZOOM)
    }

    /** 以双指焦点为锚缩放后的偏移（单轴，未钳制；[ratio] = 新倍率 / 旧倍率） */
    fun zoomOffsetAfterScale(offset: Float, focal: Float, ratio: Float): Float =
        focal - (focal - offset) * ratio

    /**
     * 双指缩放/平移一步（PiliPlus 同款）：以双指焦点为锚缩放，再跟随焦点移动平移，
     * 最后按「画面不露黑边」钳制。
     *
     * [centroidX]/[centroidY] 为**相对视口中心**的双指焦点坐标；[panX]/[panY] 为本次
     * 焦点位移；[viewportWidth]/[viewportHeight] 为视口尺寸。
     */
    fun zoomStep(
        current: ZoomTransform,
        gestureZoom: Float,
        centroidX: Float,
        centroidY: Float,
        panX: Float,
        panY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        allowShrink: Boolean = true,
    ): ZoomTransform {
        val min = if (allowShrink) MIN_ZOOM else 1f
        val factor = if (gestureZoom.isFinite() && gestureZoom > 0f) gestureZoom else 1f
        val newScale = (current.scale * factor).coerceIn(min, MAX_ZOOM)
        val ratio = if (current.scale > 0f) newScale / current.scale else 1f
        val ox = zoomOffsetAfterScale(current.offsetX, centroidX, ratio) + panX
        val oy = zoomOffsetAfterScale(current.offsetY, centroidY, ratio) + panY
        return ZoomTransform(
            scale = newScale,
            offsetX = clampZoomOffsetX(ox, newScale, viewportWidth),
            offsetY = clampZoomOffsetY(oy, newScale, viewportHeight),
        )
    }

    /** 缩放平移边界：画面不能露出黑边（缩放 1 倍时归中） */
    fun clampZoomOffsetX(offsetX: Float, scale: Float, viewportWidth: Float): Float {
        if (viewportWidth <= 0f) return offsetX
        val maxDx = abs(scale - 1f) * viewportWidth / 2f
        return offsetX.coerceIn(-maxDx, maxDx)
    }

    fun clampZoomOffsetY(offsetY: Float, scale: Float, viewportHeight: Float): Float {
        if (viewportHeight <= 0f) return offsetY
        val maxDy = abs(scale - 1f) * viewportHeight / 2f
        return offsetY.coerceIn(-maxDy, maxDy)
    }

    // ============ 死区 ============

    /** 顶部/底部 8% 为垂直手势死区（全面屏下拉通知栏/上滑手势不处理） */
    fun isVerticalGestureAllowed(downY: Float, heightPx: Float): Boolean {
        if (heightPx <= 0f) return false
        return downY >= heightPx * VERTICAL_DEAD_ZONE_RATIO &&
            downY <= heightPx * (1f - VERTICAL_DEAD_ZONE_RATIO)
    }

    /** 右侧 8% 为水平手势死区（系统返回手势不处理） */
    fun isHorizontalGestureAllowed(downX: Float, widthPx: Float): Boolean {
        if (widthPx <= 0f) return false
        return downX <= widthPx * (1f - HORIZONTAL_DEAD_ZONE_RATIO)
    }
}
