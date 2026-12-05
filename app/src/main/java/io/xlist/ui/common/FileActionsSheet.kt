package io.xlist.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector

/** 文件操作项 */
data class FileAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * 文件操作底部菜单（对应 Flutter 版 MoreBottomSheet）：
 * 重命名/复制链接/收藏/移动/复制/删除。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionsSheet(
    name: String,
    onAction: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val actions = listOf(
        FileAction("rename", "重命名", Icons.Filled.Edit),
        FileAction("copy_link", "复制链接", Icons.AutoMirrored.Filled.InsertDriveFile),
        FileAction("favorite", "收藏", Icons.Filled.Star),
        FileAction("move", "移动", Icons.Filled.DriveFileMove),
        FileAction("copy", "复制", Icons.Filled.ContentCopy),
        FileAction("remove", "删除", Icons.Filled.Delete),
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = name,
            modifier = Modifier.padding(16.dp),
        )
        actions.forEach { action ->
            ListItem(
                headlineContent = { Text(action.label) },
                leadingContent = { Icon(action.icon, contentDescription = null) },
                modifier = Modifier.clickable { onAction(action.id); onDismiss() },
            )
        }
    }
}
