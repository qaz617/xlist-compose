package io.xlist.player

/**
 * 一首播完后该做什么（照搬 Flutter 版 CompletedAction，纯函数便于单测）。
 *
 * 注意「原地重播」与「什么都不做」是两种不同结果：前者要继续播，后者要停住
 * （播完暂停）。早期实现把两者都当成 null 处理，会让「播完暂停」变成循环播放。
 */
sealed class CompletedAction private constructor() {

    /** 原地重播当前这首（单曲循环 / 单曲队列） */
    object Replay : CompletedAction()

    /** 什么都不做（播完暂停等） */
    object Stop : CompletedAction()

    /** 切到指定下标 */
    data class SwitchTo(val index: Int) : CompletedAction()

    companion object {
        fun switchTo(index: Int) = SwitchTo(index)
    }
}

// PlayMode（与 Flutter 版 constants/common.dart 一致）
object PlayMode {
    const val LIST_LOOP = 0
    const val SINGLE_LOOP = 1
    const val PLAY_PAUSE = 2
    const val SHUFFLE = 3
}

/**
 * 播完动作决策（照搬 nextActionOnCompleted）。
 *
 * 队列只有一首：无论什么模式都原地重播（避免无限切歌）。
 */
fun nextActionOnCompleted(
    currentIndex: Int,
    queueLength: Int,
    playMode: Int,
    randomPicker: (Int) -> Int = { len -> (0 until len).random() },
): CompletedAction {
    if (queueLength <= 1) return CompletedAction.Replay

    return when (playMode) {
        PlayMode.SINGLE_LOOP -> CompletedAction.Replay
        PlayMode.LIST_LOOP -> CompletedAction.switchTo(
            if (currentIndex >= queueLength - 1) 0 else currentIndex + 1,
        )
        PlayMode.SHUFFLE -> CompletedAction.switchTo(randomPicker(queueLength))
        else -> CompletedAction.Stop // PLAY_PAUSE 等：播完即停
    }
}
