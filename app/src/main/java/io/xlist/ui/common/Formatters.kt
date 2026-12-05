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
}
