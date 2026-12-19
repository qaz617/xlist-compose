package io.xlist.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.max

/**
 * 播放页手势回调集合。
 *
 * 整包用 `rememberUpdatedState` 包裹 —— `pointerInput` 的 block 只在组合时创建一次，
 * 直接捕获 lambda 会永远用首帧的引用（旧的 uiState / 回调）。
 */
class PlayerGestureCallbacks(
    /** 控制层是否锁定（锁定后只放行单击 + 由页面裁决的双击） */
    val isLocked: () -> Boolean = { false },
    /** 单击（任意态都回调，页面自己处理锁定分支） */
    val onTap: () -> Unit = {},
    /** 双击（**任意态都回调**，锁定豁免由页面用 [PlayerGestureMath.resolveDoubleTap] 裁决） */
    val onDoubleTap: (position: Offset, viewport: IntSize) -> Unit = { _, _ -> },
    /** 长按开始（500ms 无移动），参数为按下位置 */
    val onLongPressStart: (position: Offset) -> Unit = {},
    /** 长按期间手指移动（[down] 按下点、[current] 当前位置、[viewportWidth] 视口宽） */
    val onLongPressUpdate: (down: Offset, current: Offset, viewportWidth: Float) -> Unit = { _, _, _ -> },
    /** 长按结束 / 取消 */
    val onLongPressEnd: () -> Unit = {},
    /** 单指方向滑动开始（页面记录 seek 起点 / 重置累加器） */
    val onSwipeStart: () -> Unit = {},
    /** 方向滑动被双指打断（意图改为缩放）：页面撤销已发生的 seek */
    val onSwipeCancel: () -> Unit = {},
    /** 垂直滑动：本次纵向位移（向上为负）+ 起始点是否左半屏 + 视口高度 */
    val onVerticalSwipe: (dy: Float, isLeftHalf: Boolean, viewportHeight: Float) -> Unit = { _, _, _ -> },
    /** 水平滑动：自手势开始的累计横向位移（右滑为正）+ 视口宽度 */
    val onHorizontalSwipe: (totalDx: Float, viewportWidth: Float) -> Unit = { _, _ -> },
    /** 单指滑动结束 */
    val onSwipeEnd: () -> Unit = {},
    /** 双指手势开始 */
    val onZoomStart: () -> Unit = {},
    /** 双指缩放/平移：[centroid] 视口内焦点、[zoom] 本次缩放因子、[pan] 本次平移 */
    val onZoomUpdate: (centroid: Offset, zoom: Float, pan: Offset, viewport: IntSize) -> Unit =
        { _, _, _, _ -> },
    /** 双指手势结束 */
    val onZoomEnd: () -> Unit = {},
)

/** 单指手势方向 */
private enum class SwipeKind { NONE, HORIZONTAL, VERTICAL_LEFT, VERTICAL_RIGHT, ZOOM }

/**
 * 播放页手势层（移植自 xiaomiao-player 的 PlayerGestureLayer，思路对齐 PiliPlus 的
 * `MouseInteractiveViewer` + 裸手势识别器方案，避免多识别器竞争导致的判定漂移）：
 *
 * - **单击**：切换控制层显隐（锁定态由页面自行处理解锁按钮）；
 * - **双击**：按设置执行暂停 / 快退快进（锁定态由页面裁决是否豁免）；
 * - **长按（500ms 无移动）**：进入长按倍速，长按期间手指横向移动通过
 *   [PlayerGestureCallbacks.onLongPressUpdate] 逐帧回调（动态调速），松手恢复原速；
 * - **单指滑动**：位移超过 20px 后延迟 80ms 再确认方向（垂直/水平），给第二根手指
 *   留出加入时间，双指捏合不再误触发滑动；垂直按起始横坐标分左右（左=亮度、右=音量）；
 *   顶部/底部 8% 为垂直手势死区、右侧 8% 为水平手势死区（避让全面屏系统手势）；
 * - **双指**：缩放 + 平移画面，若滑动中途加入第二指先回调
 *   [PlayerGestureCallbacks.onSwipeCancel] 供页面撤销 seek。
 *
 * 锁定态（[PlayerGestureCallbacks.isLocked]）只放行单击 + 页面裁决的双击，其余手势一律拦截。
 *
 * 命中层次：本层应声明在控制层（顶栏/底栏/Slider）**之下**；`awaitFirstDown` 用
 * `requireUnconsumed = true` —— 被控件消费的按下不会启动手势，控件优先。
 */
fun Modifier.playerGestureLayer(callbacks: PlayerGestureCallbacks): Modifier = composed {
    val latest = rememberUpdatedState(callbacks)
    pointerInput(Unit) {
        val vc = viewConfiguration
        val viewport = size
        detectPlayerGestures(vc, viewport) { latest.value }
    }
}

private suspend fun PointerInputScope.detectPlayerGestures(
    vc: ViewConfiguration,
    viewport: IntSize,
    callbacks: () -> PlayerGestureCallbacks,
) {
    awaitEachGesture {
        val cb = callbacks()
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()

        val first = awaitFirstDown(requireUnconsumed = true)
        val downPos = first.position

        // 手势计时用「事件时间轴」：down 起累计 = (最近事件 uptime 差) + (自那次事件以来的真实耗时)。
        // 真机上两者一致；注入式输入（测试 advanceEventTime）只有 uptime 会走，
        // 用 System.currentTimeMillis 会让方向确认/长按判定在测试里永远不触发。
        val downUptime = first.uptimeMillis
        var lastUptime = first.uptimeMillis
        var lastReal = System.currentTimeMillis()
        fun elapsedMs(): Long = (lastUptime - downUptime) + (System.currentTimeMillis() - lastReal)

        var kind = SwipeKind.NONE
        var seenMulti = false
        var longPressed = false
        var tapCandidate = true
        var totalDx = 0f
        var lastPos = downPos
        var classifyDueAtMs = -1L

        while (true) {
            // 先结算「已到点」的定时事件：快速拖动时事件连续到达，
            // withTimeoutOrNull 会一直拿到事件而永不超时 —— 方向确认/长按不能只挂在超时分支上。
            val elapsed = elapsedMs()
            if (classifyDueAtMs >= 0L && elapsed >= classifyDueAtMs) {
                classifyDueAtMs = -1L
                if (kind == SwipeKind.NONE && !cb.isLocked()) {
                    when (val confirmed = classifyDirection(downPos, lastPos, width, height)) {
                        SwipeKind.HORIZONTAL -> {
                            kind = confirmed
                            totalDx = lastPos.x - downPos.x
                            cb.onSwipeStart()
                            cb.onHorizontalSwipe(totalDx, width)
                        }
                        SwipeKind.VERTICAL_LEFT, SwipeKind.VERTICAL_RIGHT -> {
                            kind = confirmed
                            cb.onSwipeStart()
                            cb.onVerticalSwipe(
                                lastPos.y - downPos.y,
                                confirmed == SwipeKind.VERTICAL_LEFT,
                                height,
                            )
                        }
                        else -> Unit // 死区：本次手势作废（不再分类）
                    }
                }
            }
            if (!longPressed && tapCandidate && !seenMulti && kind == SwipeKind.NONE &&
                elapsed >= PlayerGestureMath.LONG_PRESS_MS
            ) {
                longPressed = true
                tapCandidate = false
                classifyDueAtMs = -1L
                cb.onLongPressStart(downPos)
            }

            val longPressDueAt =
                if (tapCandidate && !longPressed && !seenMulti && kind == SwipeKind.NONE) {
                    PlayerGestureMath.LONG_PRESS_MS
                } else {
                    Long.MAX_VALUE
                }
            val dueAt = minOf(
                if (classifyDueAtMs >= 0L) classifyDueAtMs else Long.MAX_VALUE,
                longPressDueAt,
            )
            val event = if (dueAt == Long.MAX_VALUE) {
                awaitPointerEvent()
            } else {
                val remaining = (dueAt - elapsedMs()).coerceAtLeast(1L)
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            }

            // 超时（无事件到达）：回到循环顶部，由上面的「已到点」分支结算
            if (event == null) continue

            lastUptime = event.changes.first().uptimeMillis
            lastReal = System.currentTimeMillis()

            val pressed = event.changes.filter { it.pressed }
            val pointerCount = pressed.size

            // ── 全部抬起：收尾 + 点击/双击识别 ──
            if (pointerCount == 0) {
                if (longPressed) {
                    longPressed = false
                    cb.onLongPressEnd()
                }
                when (kind) {
                    SwipeKind.ZOOM -> cb.onZoomEnd()
                    SwipeKind.NONE -> Unit
                    else -> cb.onSwipeEnd()
                }
                val wasTap = tapCandidate && kind == SwipeKind.NONE && !seenMulti
                kind = SwipeKind.NONE
                if (wasTap) {
                    // 双击识别：等一小段时间看有没有第二击，没有才算单击
                    val second = withTimeoutOrNull(vc.doubleTapTimeoutMillis.coerceAtLeast(40L)) {
                        awaitFirstDown(requireUnconsumed = false)
                    }
                    if (second != null) {
                        // 第二击必须是「原地抬起」才算双击：第二下直接开拖（快划）
                        // 若判成双击会吞掉整段滑动，手感变成「划不动」。
                        val slop = vc.touchSlop.coerceAtLeast(PlayerGestureMath.DRAG_SLOP_PX / 2f)
                        var confirmedTap = true
                        while (true) {
                            val e = awaitPointerEvent()
                            val stillPressed = e.changes.filter { it.pressed }
                            if (stillPressed.isEmpty()) break
                            val moved = stillPressed.first().let { change ->
                                (change.position.x - second.position.x).let(::abs) > slop ||
                                    (change.position.y - second.position.y).let(::abs) > slop
                            }
                            if (moved) {
                                confirmedTap = false
                                e.changes.forEach { it.consume() }
                                // 等手指抬起，避免残留事件启动下一轮手势
                                while (true) {
                                    val tail = awaitPointerEvent()
                                    tail.changes.forEach { it.consume() }
                                    if (tail.changes.none { it.pressed }) break
                                }
                                break
                            }
                            e.changes.forEach { it.consume() }
                        }
                        if (confirmedTap) cb.onDoubleTap(second.position, viewport)
                    } else {
                        cb.onTap()
                    }
                }
                break
            }

            // ── 双指：缩放 / 平移 ──
            if (kind == SwipeKind.ZOOM) {
                if (pointerCount >= 2) {
                    cb.onZoomUpdate(
                        event.calculateCentroid(useCurrent = true),
                        event.calculateZoom(),
                        event.calculatePan(),
                        viewport,
                    )
                }
                event.changes.forEach { if (it.pressed) it.consume() }
                continue
            }
            if (pointerCount >= 2) {
                event.changes.forEach { if (it.pressed) it.consume() }
                if (cb.isLocked()) continue // 锁定：双指一律拦截
                seenMulti = true
                tapCandidate = false
                classifyDueAtMs = -1L
                if (kind != SwipeKind.NONE) {
                    cb.onSwipeCancel()
                    kind = SwipeKind.NONE
                }
                if (longPressed) {
                    longPressed = false
                    cb.onLongPressEnd()
                }
                kind = SwipeKind.ZOOM
                cb.onZoomStart()
                cb.onZoomUpdate(
                    event.calculateCentroid(useCurrent = true),
                    event.calculateZoom(),
                    event.calculatePan(),
                    viewport,
                )
                continue
            }

            // ── 单指 ──
            val change = pressed.first()
            val pos = change.position
            val delta = change.positionChange()
            lastPos = pos

            // 长按已生效：逐帧回调（动态调速），不再分类方向
            if (longPressed) {
                if (!cb.isLocked()) cb.onLongPressUpdate(downPos, pos, width)
                change.consume()
                continue
            }

            // 尚未分类：过阈值后排入一次方向确认（延迟 80ms 给第二指留时间）
            if (kind == SwipeKind.NONE) {
                if (tapCandidate) {
                    val dx = pos.x - downPos.x
                    val dy = pos.y - downPos.y
                    if (max(abs(dx), abs(dy)) > PlayerGestureMath.DRAG_SLOP_PX) {
                        tapCandidate = false
                        if (!seenMulti && classifyDueAtMs < 0L) {
                            classifyDueAtMs = elapsedMs() + PlayerGestureMath.CLASSIFY_DELAY_MS
                        }
                    }
                }
                continue
            }

            when (kind) {
                SwipeKind.HORIZONTAL -> {
                    change.consume()
                    totalDx += delta.x
                    cb.onHorizontalSwipe(totalDx, width)
                }
                SwipeKind.VERTICAL_LEFT -> {
                    change.consume()
                    cb.onVerticalSwipe(delta.y, true, height)
                }
                SwipeKind.VERTICAL_RIGHT -> {
                    change.consume()
                    cb.onVerticalSwipe(delta.y, false, height)
                }
                SwipeKind.NONE, SwipeKind.ZOOM -> Unit
            }
        }
    }
}

/**
 * 吞掉整片区域的所有指针事件（给控制层容器用）。
 *
 * 手势层靠 `awaitFirstDown(requireUnconsumed = true)` 判断「这次按下归控件」，
 * 而 Material 的 Slider/IconButton 在 down 阶段并不消费事件 —— 不显式拦住的话，
 * 从进度条上起手拖动会同时触发手势层的水平 seek，两个 seek 互相打。
 */
fun Modifier.consumePointerEvents(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        // 等一次按下再开始消费：直接 while(awaitPointerEvent()) 会把 hover 也算上
        awaitFirstDown(requireUnconsumed = false)
        while (true) {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}

/**
 * 方向确认（含死区检查）：返回确认后的方向；[SwipeKind.NONE] = 停在死区/未过阈值（本次手势作废）。
 */
private fun classifyDirection(
    down: Offset,
    current: Offset,
    width: Float,
    height: Float,
): SwipeKind {
    val dx = current.x - down.x
    val dy = current.y - down.y
    val slop = PlayerGestureMath.DRAG_SLOP_PX
    return when {
        abs(dy) > abs(dx) && abs(dy) > slop -> {
            if (!PlayerGestureMath.isVerticalGestureAllowed(down.y, height)) return SwipeKind.NONE
            if (down.x < width / 2f) SwipeKind.VERTICAL_LEFT else SwipeKind.VERTICAL_RIGHT
        }
        abs(dx) > abs(dy) && abs(dx) > slop -> {
            if (!PlayerGestureMath.isHorizontalGestureAllowed(down.x, width)) return SwipeKind.NONE
            SwipeKind.HORIZONTAL
        }
        else -> SwipeKind.NONE
    }
}
