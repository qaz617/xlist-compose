package io.xlist.ui.common

import io.xlist.data.constants.PreviewTypes

/** 文档类型判定（照搬 Flutter 版 PreviewHelper 的 Android 分支语义）。 */
object DocumentTypeChecker {

    /** md 单独走渲染分支（同时命中 isCode —— 渲染时优先 markdown，见 Flutter 版注释） */
    fun isMarkdown(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() == "md"

    fun isHtml(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext == "html" || ext == "htm"
    }

    /**
     * 代码类型（kSupportPreviewCodeTypes 与用户偏好的交集）。
     * 注意集合用 CODE 而非 DOCUMENT —— DOCUMENT 含 pdf/docx 等，
     * 用它会把 pdf 判成代码（实测：pdf 走进 CODE 分支显示二进制）。
     */
    fun isCode(name: String, documentSupportTypes: Set<String> = PreviewTypes.CODE): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "md" || isHtml(name)) return false // md/html 走各自分支
        return documentSupportTypes.contains(ext)
    }

    /** Android 只支持代码和 pdf 预览（照搬 Flutter 版 GetPlatform.isAndroid 分支）。
     *  md/html 必须显式算进来 —— isCode 排除它们，漏了会把 md 顶进视频播放器。 */
    fun isDocument(name: String, documentSupportTypes: Set<String> = PreviewTypes.DOCUMENT): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return isMarkdown(name) || isHtml(name) || isCode(name, documentSupportTypes) || ext == "pdf"
    }

    fun isPdf(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() == "pdf"
}
