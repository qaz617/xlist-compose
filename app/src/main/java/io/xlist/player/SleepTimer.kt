package io.xlist.player

/**
 * 定时停止播放（睡眠定时器）的纯逻辑。
 *
 * 为什么单独抽出来：真实实现要跑 `delay`，测起来是虚拟时钟 + 时序脆弱；
 * 这里只算「剩余毫秒 → 显示文本」「该不该触发」，UI 层定时器只负责喂 [nowMs]。
 *
 * 两种模式语义不同，不能合并成一个倒计时：
 *   - [SleepTimerMode.MINUTES]：墙钟倒计时，到点就暂停（不管放到第几首）
 *   - [SleepTimerMode.END_OF_TRACK]：没有倒计时，播完**当前这首**才暂停
 *     （对应「听完这首就睡」—— 用户不想让歌放到一半被切掉）
 */
enum class SleepTimerMode {
    /** 未启用 */
    OFF,

    /** 倒计时 N 分钟 */
    MINUTES,

    /** 播完当前曲目 */
    END_OF_TRACK,
}

/**
 * @param mode 当前模式
 * @param totalMs 设定的总时长（[SleepTimerMode.MINUTES] 才有效）
 * @param remainingMs 剩余毫秒（UI 每 500ms 刷新）
 */
data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val totalMs: Long = 0,
    val remainingMs: Long = 0,
) {
    val isActive: Boolean get() = mode != SleepTimerMode.OFF

    /** 到点（仅倒计时模式；播完当前曲目由播放器 STATE_ENDED 触发） */
    val isDue: Boolean
        get() = mode == SleepTimerMode.MINUTES && remainingMs <= 0

    /**
     * 剩余时间显示：
     * - 未启用 → 空串（按钮显示纯图标）
     * - 播完当前曲目 → "本曲"
     * - 倒计时 → mm:ss（超过 1 小时用 h:mm:ss）
     */
    fun label(): String = when (mode) {
        SleepTimerMode.OFF -> ""
        SleepTimerMode.END_OF_TRACK -> "本曲"
        SleepTimerMode.MINUTES -> {
            val totalSeconds = (remainingMs.coerceAtLeast(0) + 999) / 1000 // 向上取整：1ms 也要显示 00:01
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            if (hours > 0) {
                String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }

    companion object {
        /** 定时选项（分钟）：0 = 关闭，-1 = 播完当前曲目 */
        val PRESET_MINUTES = listOf(15, 30, 60, 90)

        const val END_OF_TRACK = -1

        fun off(): SleepTimerState = SleepTimerState()

        fun minutes(minutes: Int): SleepTimerState {
            require(minutes > 0) { "定时分钟数必须为正: $minutes" }
            val ms = minutes * 60_000L
            return SleepTimerState(SleepTimerMode.MINUTES, totalMs = ms, remainingMs = ms)
        }

        fun endOfTrack(): SleepTimerState =
            SleepTimerState(SleepTimerMode.END_OF_TRACK)

        /** 从选项值构造（0 = 关闭，-1 = 本曲，正数 = 分钟） */
        fun fromOption(option: Int): SleepTimerState = when {
            option == 0 -> off()
            option == END_OF_TRACK -> endOfTrack()
            option > 0 -> minutes(option)
            else -> off()
        }
    }
}

/**
 * 用绝对截止时间算剩余，而不是每 tick 减 500ms —— 后者在系统调度延迟/后台
 * 节流下会越走越慢（真机上 30 分钟可能实际 35 分钟才停）。
 */
fun SleepTimerState.tick(nowMs: Long, deadlineMs: Long): SleepTimerState {
    if (mode != SleepTimerMode.MINUTES) return this
    return copy(remainingMs = (deadlineMs - nowMs).coerceAtLeast(0))
}
