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
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.ArrowBack
import io.xlist.ui.icons.AccountCircle
import io.xlist.ui.icons.Add
import io.xlist.ui.icons.Delete
import io.xlist.ui.icons.Download
import io.xlist.ui.icons.Edit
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
import io.xlist.player.DoubleTapMode
import io.xlist.player.PlayerGestureSettings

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
    val addServerState by viewModel.addServerState.collectAsStateWithLifecycle()

    // 删除确认（对应 showOkCancelAlertDialog）
    var pendingDelete by remember { mutableStateOf<ServerEntity?>(null) }
    var showAddServer by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerEntity?>(null) }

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
        onAddServer = { showAddServer = true },
        onEditServer = { editing = it },
        onDoubleTapMode = viewModel::setDoubleTapMode,
        onSeekSeconds = viewModel::setSeekSeconds,
        onLongPressSpeed = viewModel::setLongPressSpeed,
        onVolumeSensitivity = viewModel::setVolumeSensitivity,
        onBrightnessSensitivity = viewModel::setBrightnessSensitivity,
        onToggleLockGestureExempt = viewModel::setLockGestureExempt,
        onToggleEnableShrinkVideo = viewModel::setEnableShrinkVideo,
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

    // 添加服务器（对话框状态机在 VM 的 AddServerHandler 上）
    if (showAddServer) {
        io.xlist.ui.home.AddServerDialog(
            isTesting = addServerState.isTesting,
            testResult = addServerState.testResult,
            onTest = { url, username, password, otp ->
                viewModel.testServer(url, username, password, otp)
            },
            onSave = { url, username, password ->
                viewModel.addServer(url, username, password)
                showAddServer = false
                viewModel.resetAddServerState()
            },
            onDismiss = {
                showAddServer = false
                viewModel.resetAddServerState()
            },
        )
    }

    // 编辑服务器（预填现有值，保存走 updateServer）
    editing?.let { server ->
        io.xlist.ui.home.AddServerDialog(
            title = "编辑服务器",
            initialUrl = server.url,
            initialUsername = server.username,
            initialPassword = viewModel.decryptedPassword(server),
            isTesting = addServerState.isTesting,
            testResult = addServerState.testResult,
            onTest = { url, username, password, otp ->
                viewModel.testServer(url, username, password, otp)
            },
            onSave = { url, username, password ->
                viewModel.updateServer(server, url, username, password)
                editing = null
                viewModel.resetAddServerState()
            },
            onDismiss = {
                editing = null
                viewModel.resetAddServerState()
            },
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
    onAddServer: () -> Unit,
    onEditServer: (ServerEntity) -> Unit,
    onDoubleTapMode: (DoubleTapMode) -> Unit = {},
    onSeekSeconds: (Int) -> Unit = {},
    onLongPressSpeed: (Float) -> Unit = {},
    onVolumeSensitivity: (Float) -> Unit = {},
    onBrightnessSensitivity: (Float) -> Unit = {},
    onToggleLockGestureExempt: (Boolean) -> Unit = {},
    onToggleEnableShrinkVideo: (Boolean) -> Unit = {},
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
                        onEdit = { onEditServer(server) },
                        onDelete = { onRequestDelete(server) },
                    )
                }
            }

            // 添加服务器入口（对应 Flutter 版 server 页的添加按钮）
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddServer)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "添加服务器",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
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

            // ============ 播放手势（对齐 xiaomiao-player 手势规格）============
            item { SectionTitle("播放手势") }
            item {
                GestureDoubleTapRow(uiState.gesture.doubleTapMode, onDoubleTapMode)
                GestureSeekSecondsRow(uiState.gesture.seekSeconds, onSeekSeconds)
                GestureLongPressSpeedRow(uiState.gesture.longPressSpeed, onLongPressSpeed)
                GestureSensitivityRow(
                    volume = uiState.gesture.volumeSensitivity,
                    brightness = uiState.gesture.brightnessSensitivity,
                    onVolume = onVolumeSensitivity,
                    onBrightness = onBrightnessSensitivity,
                )
                SwitchRow("锁定状态豁免双击", uiState.gesture.lockGestureExempt, onToggleLockGestureExempt)
                SwitchRow("允许双指缩小画面", uiState.gesture.enableShrinkVideo, onToggleEnableShrinkVideo)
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
    onEdit: () -> Unit,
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
        IconButton(onClick = onEdit) {
            Icon(Icons.Filled.Edit, contentDescription = "编辑", tint = MaterialTheme.colorScheme.outline)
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

// ============ 播放手势 ============

@Composable
private fun GestureDoubleTapRow(current: DoubleTapMode, onSelect: (DoubleTapMode) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("双击行为", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf(
                "暂停/播放" to DoubleTapMode.PAUSE,
                "左退右进" to DoubleTapMode.SEEK,
                "混合" to DoubleTapMode.MIXED,
            ).forEach { (label, mode) ->
                FilterChip(
                    selected = current == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(label) },
                )
            }
        }
        Text(
            text = when (current) {
                DoubleTapMode.PAUSE -> "任意位置双击都是播放/暂停"
                DoubleTapMode.SEEK -> "左半屏快退、右半屏快进"
                DoubleTapMode.MIXED -> "中央 40% 暂停，左右各 30% 快退/快进"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun GestureSeekSecondsRow(current: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("快进/快退秒数", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            PlayerGestureSettings.seekSecondsOptions.forEach { seconds ->
                FilterChip(
                    selected = current == seconds,
                    onClick = { onSelect(seconds) },
                    label = { Text("${seconds}s") },
                )
            }
        }
    }
}

@Composable
private fun GestureLongPressSpeedRow(current: Float, onSelect: (Float) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("长按倍速", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            PlayerGestureSettings.longPressSpeedOptions.forEach { speed ->
                FilterChip(
                    selected = kotlin.math.abs(current - speed) < 0.01f,
                    onClick = { onSelect(speed) },
                    label = { Text(formatSpeedLabel(speed)) },
                )
            }
        }
        Text(
            text = "长按 0.5 秒进入该倍速，长按期间左右滑动可临时调速",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun GestureSensitivityRow(
    volume: Float,
    brightness: Float,
    onVolume: (Float) -> Unit,
    onBrightness: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("手势灵敏度", style = MaterialTheme.typography.bodyLarge)
        Text(
            text = "音量（右半屏上下滑）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            PlayerGestureSettings.sensitivityOptions.forEach { value ->
                FilterChip(
                    selected = kotlin.math.abs(volume - value) < 0.01f,
                    onClick = { onVolume(value) },
                    label = { Text("${value}x") },
                )
            }
        }
        Text(
            text = "亮度（左半屏上下滑）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            PlayerGestureSettings.sensitivityOptions.forEach { value ->
                FilterChip(
                    selected = kotlin.math.abs(brightness - value) < 0.01f,
                    onClick = { onBrightness(value) },
                    label = { Text("${value}x") },
                )
            }
        }
    }
}

/** 倍速标签：整数不带小数（2x），半档保留一位（1.5x） */
private fun formatSpeedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"
