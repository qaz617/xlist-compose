package io.xlist.ui.common

import androidx.compose.foundation.layout.size
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.InsertDriveFile
import io.xlist.ui.icons.AudioFile
import io.xlist.ui.icons.Code
import io.xlist.ui.icons.Description
import io.xlist.ui.icons.Folder
import io.xlist.ui.icons.Image
import io.xlist.ui.icons.Language
import io.xlist.ui.icons.PictureAsPdf
import io.xlist.ui.icons.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import io.xlist.data.api.ObjectModel

/**
 * 文件类型 → 图标（对应 Flutter 版 FileType.getIcon 的判定顺序：
 * 目录 → 图 → 视频 → 音频 → 文档 → 未知；图标换 Material 家族）。
 */
object FileIcons {

    /** Office 系（DOCUMENT 集合里除代码/pdf 的部分） */
    private val OFFICE = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")

    fun of(type: Int, name: String?): ImageVector {
        if (type == 1) return Icons.Filled.Folder
        val n = name ?: ""
        return when {
            FileTypeChecker.isImage(n) -> Icons.Filled.Image
            FileTypeChecker.isVideo(n) -> Icons.Filled.VideoFile
            FileTypeChecker.isAudio(n) -> Icons.Filled.AudioFile
            DocumentTypeChecker.isPdf(n) -> Icons.Filled.PictureAsPdf
            DocumentTypeChecker.isMarkdown(n) ||
                n.substringAfterLast('.', "").lowercase() == "txt" ->
                Icons.Filled.Description
            DocumentTypeChecker.isHtml(n) -> Icons.Filled.Language
            DocumentTypeChecker.isCode(n) -> Icons.Filled.Code
            OFFICE.contains(n.substringAfterLast('.', "").lowercase()) ->
                Icons.Filled.Description
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }
    }
}

/**
 * 列表/网格的文件图标：类型专属图标 + 统一染色
 * （目录 primary，文件 outline —— 与既有列表观感一致）。
 */
@Composable
fun FileIcon(obj: ObjectModel, size: Dp) {
    Icon(
        imageVector = FileIcons.of(obj.type ?: 0, obj.name),
        contentDescription = null,
        tint = if (obj.type == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(size),
    )
}
