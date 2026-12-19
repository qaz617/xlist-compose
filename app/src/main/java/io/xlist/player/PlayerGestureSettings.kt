package io.xlist.player

/**
 * 双击手势模式（对应 xiaomiao-player 的 DoubleTapMode）。
 *
 * - [PAUSE]：任意位置双击都是播放/暂停；
 * - [SEEK]：左半屏快退、右半屏快进；
 * - [MIXED]：中央 40% 播放/暂停，左右各 30% 快退/快进（「并非绝对中间，而是一个区域」）。
 */
enum class DoubleTapMode {
    PAUSE,
    SEEK,
    MIXED,
    ;

    companion object {
        fun fromIndex(index: Int): DoubleTapMode = entries.getOrElse(index) { MIXED }
    }
}

/**
 * 播放页手势配置（对应 xiaomiao-player 的 PlayerControlsSettings 手势子集）。
 *
 * 由设置页写入 DataStore，播放页随 uiState 一起取用；默认值对齐源项目：
 * 双击 = 混合（中央 40% 暂停、两侧 30% 进退）、快进/快退 10 秒、
 * 长按倍速 2.0x、音量/亮度灵敏度 1.0、锁定状态不豁免双击。
 */
data class PlayerGestureSettings(
    val doubleTapMode: DoubleTapMode = DoubleTapMode.MIXED,
    /** 双击快进/快退秒数 */
    val seekSeconds: Int = 10,
    /** 长按（500ms）期间的临时倍速 */
    val longPressSpeed: Float = 2f,
    /** 音量手势灵敏度（满屏滑动对应的量程倍率，0.5 – 2.0） */
    val volumeSensitivity: Float = 1f,
    /** 亮度手势灵敏度（同上） */
    val brightnessSensitivity: Float = 1f,
    /** 锁定状态豁免双击（锁定时仍可播放/暂停，其余手势全拦） */
    val lockGestureExempt: Boolean = false,
    /** 允许双指缩小画面（关闭则最小 1.0x） */
    val enableShrinkVideo: Boolean = true,
) {
    companion object {
        /** 设置页「快进秒数」可选档位（秒） */
        val seekSecondsOptions = listOf(5, 10, 15, 30)

        /** 设置页「长按倍速」可选档位 */
        val longPressSpeedOptions = listOf(1.5f, 2f, 2.5f, 3f, 3.5f, 4f)

        /** 设置页「手势灵敏度」可选档位 */
        val sensitivityOptions = listOf(0.5f, 1f, 1.5f, 2f)
    }
}
