package io.xlist.ui.common

import io.xlist.data.constants.PreviewTypes

/** 文件类型判定（对应 Flutter 版 PreviewHelper；类型集合来自 DataStore 偏好或默认值）。 */
object FileTypeChecker {

    fun isVideo(name: String, videoSupportTypes: Set<String> = PreviewTypes.VIDEO): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "strm") return true // 硬编码，不依赖偏好
        return videoSupportTypes.contains(ext)
    }

    fun isImage(name: String, imageSupportTypes: Set<String> = PreviewTypes.IMAGE): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return imageSupportTypes.contains(ext)
    }

    fun isAudio(name: String, audioSupportTypes: Set<String> = PreviewTypes.AUDIO): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return audioSupportTypes.contains(ext)
    }
}
