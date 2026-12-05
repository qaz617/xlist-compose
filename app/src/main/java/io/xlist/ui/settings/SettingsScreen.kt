package io.xlist.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xlist.data.db.ServerEntity

/**
 * 设置页（对应 Flutter 版 setting/view.dart + server/view.dart）：
 * 服务器管理（切换/删除）+ 播放偏好开关 + 排序/布局 + 下载入口。
 */
@Composable
fun SettingsRoute(
    onBack: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // 删除确认（对应 showOkCancelAlertDialog）
    var pendingDelete by remember { mutableStateOf<ServerEntity?>(null) }

    SettingsScreen(
        uiState = uiState,
        onBack = onBack,
        onOpenDownloads = onOpenDownloads,
        onToggleAutoPlay = viewModel::setAutoPlay,
        onToggleBackgroundPlay = viewModel::setBackgroundPlay,
        onToggleHardwareDecode = viewModel::setHardwareDecode,
        onToggleShowPreview = viewModel::setShowPreview,
        onSortType = viewModel::setSortType,
        onLayoutType = viewModel::setLayoutType,
        onSwitchServer = viewModel::switchServer,
        onRequestDelete = { pendingDelete = it },
    )

    pendingDelete?.let { server ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除服务器") },
            text = { Text("确定删除 ${server.url} 吗？相关浏览记录会一并清除。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteServer(server.id ?: 0)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onToggleAutoPlay: (Boolean) -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onToggleHardwareDecode: (Boolean) -> Unit,
    onToggleShowPreview: (Boolean) -> Unit,
    onSortType: (Int) -> Unit,
    onLayoutType: (Int) -> Unit,
    onSwitchServer: (ServerEntity, (Boolean) -> Unit) -> Unit,
    onRequestDelete: (ServerEntity) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            // ============ 服务器 ============
            item {
                SectionTitle("服务器")
            }
            if (uiState.servers.isEmpty()) {
                item {
                    Text(
                        "暂无服务器",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            } else {
                items(uiState.servers, key = { it.id ?: it.url }) { server ->
                    ServerRow(
                        server = server,
                        isCurrent = server.id == uiState.serverId,
                        onSwitch = { onSwitchServer(server) { } },
                        onDelete = { onRequestDelete(server) },
                    )
                }
            }

            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }

            // ============ 播放偏好 ============
            item { SectionTitle("播放") }
            item {
                SwitchRow("自动播放", uiState.isAutoPlay, onToggleAutoPlay)
                SwitchRow("后台播放", uiState.isBackgroundPlay, onToggleBackgroundPlay)
                SwitchRow("硬件解码", uiState.isHardwareDecode, onToggleHardwareDecode)
                SwitchRow("显示预览图", uiState.isShowPreview, onToggleShowPreview)
            }

            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }

            // ============ 浏览 ============
            item { SectionTitle("浏览") }
            item {
                SortTypeRow(uiState.sortType, onSortType)
                LayoutTypeRow(uiState.layoutType, onLayoutType)
            }

            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }

            // ============ 其他 ============
            item { SectionTitle("其他") }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDownloads)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Text("下载管理", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ServerRow(
    server: ServerEntity,
    isCurrent: Boolean,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isCurrent, onClick = onSwitch)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.AccountCircle,
            contentDescription = null,
            tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = server.url,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isCurrent) "当前服务器" else server.username,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!isCurrent) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun SortTypeRow(current: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("排序方式", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf("时间降序" to 0, "时间升序" to 1, "名称降序" to 2, "名称升序" to 3, "大小降序" to 4, "大小升序" to 5)
                .forEach { (label, value) ->
                    FilterChip(
                        selected = current == value,
                        onClick = { onSelect(value) },
                        label = { Text(label) },
                    )
                }
        }
    }
}

@Composable
private fun LayoutTypeRow(current: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("布局方式", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Row {
            RadioButton(selected = current == 1, onClick = { onSelect(1) })
            Text("列表", modifier = Modifier.align(Alignment.CenterVertically))
            Spacer(Modifier.width(8.dp))
            RadioButton(selected = current == 2, onClick = { onSelect(2) })
            Text("网格", modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
}
