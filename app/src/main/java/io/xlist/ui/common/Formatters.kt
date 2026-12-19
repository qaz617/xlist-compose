package io.xlist.ui.common

import java.util.Locale

/** 展示格式化（照搬 Flutter 版 CommonUtils.formatFileSize / formatFileName）。 */
object Formatters {

    fun fileSize(size: Long?): String {
        val s = size ?: 0L
        return when {
            s < 1024 -> "${s}B"
            s < 1024 * 1024 -> String.format(Locale.US, "%.2fKB", s / 1024.0)
            s < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.2fMB", s / 1024.0 / 1024.0)
            else -> String.format(Locale.US, "%.2fGB", s / 1024.0 / 1024.0 / 1024.0)
        }
    }

    /** 去扩展名的文件名（basenameWithoutExtension） */
    fun fileName(name: String): String =
        name.substringBeforeLast('.', name)

    /**
     * 播放时间：不足 1 小时 `mm:ss`，超过 1 小时 `h:mm:ss`（对应 Flutter 版 formatDuration）。
     */
    fun duration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** 带符号的滑动手势偏移：正数 `+0:10`，负数 `-0:10`（分钟不补零） */
    fun signedDuration(ms: Long): String {
        val sign = if (ms >= 0L) "+" else "-"
        val totalSeconds = kotlin.math.abs(ms) / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "$sign$minutes:${String.format(Locale.US, "%02d", seconds)}"
    }
}
