package io.xlist.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xlist.data.api.ObjectModel
import io.xlist.ui.common.Formatters

@Composable
fun DetailRoute(
    onBack: () -> Unit,
    onOpenFolder: (path: String, name: String) -> Unit,
    onOpenFile: (path: String, name: String, objectsJson: String) -> Unit,
    viewModel: DetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.error) { showError = uiState.error }
    var showPasswordDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.passwordRequired) { showPasswordDialog = uiState.passwordRequired }

    // 长按文件操作菜单（对应 Flutter 版 MoreBottomSheet）
    var actionTarget by remember { mutableStateOf<io.xlist.data.api.ObjectModel?>(null) }
    var showRenameDialog by remember { mutableStateOf<String?>(null) } // 旧文件名

    // 音频点击时带同目录队列（对应 Flutter 版 objects 参数）
    val audioQueueJson = remember(uiState.objects) {
        val audioFiles = uiState.objects.filter {
            io.xlist.ui.common.FileTypeChecker.isAudio(it.name ?: "")
        }
        if (audioFiles.isEmpty()) "" else
            io.xlist.data.api.NetworkDefaults.json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(io.xlist.data.api.ObjectModel.serializer()),
                audioFiles,
            )
    }

    DetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRefresh = { viewModel.refresh() },
        onOpenFolder = onOpenFolder,
        onOpenFile = { p, n -> onOpenFile(p, n, audioQueueJson) },
        onLongPressFile = { actionTarget = it },
        showError = showError,
        onDismissError = { viewModel.clearError(); showError = null },
        showPasswordDialog = showPasswordDialog,
        onSubmitPassword = {
            viewModel.submitPassword(it)
            showPasswordDialog = false
        },
        onDismissPassword = { showPasswordDialog = false },
    )

    // 文件操作菜单（长按触发）
    actionTarget?.let { target ->
        io.xlist.ui.common.FileActionsSheet(
            name = target.name ?: "",
            onAction = { action ->
                when (action) {
                    "rename" -> showRenameDialog = target.name
                    "remove" -> viewModel.remove(target.name ?: "")
                    "favorite" -> viewModel.favorite(
                        target.name ?: "", target.type ?: 0, target.size ?: 0,
                    )
                    // move/copy 需要目录选择器（下一迭代）
                }
            },
            onDismiss = { actionTarget = null },
        )
    }

    // 重命名对话框
    if (showRenameDialog != null) {
        var newName by remember(showRenameDialog) { mutableStateOf(showRenameDialog ?: "") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRenameDialog = null },
            title = { Text("重命名") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        viewModel.rename(showRenameDialog ?: "", newName) { showRenameDialog = null }
                    },
                    enabled = newName.isNotEmpty(),
                ) { Text("确定") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showRenameDialog = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    uiState: DetailUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFolder: (path: String, name: String) -> Unit,
    onOpenFile: (path: String, name: String) -> Unit,
    onLongPressFile: (io.xlist.data.api.ObjectModel) -> Unit = {},
    showError: String?,
    onDismissError: () -> Unit,
    showPasswordDialog: Boolean,
    onSubmitPassword: (String) -> Unit,
    onDismissPassword: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.name.ifEmpty { "目录" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { padding ->
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            state = pullState,
            isRefreshing = uiState.isLoading,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            when {
                uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                uiState.objects.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("目录为空", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> DetailListContent(uiState, onOpenFolder, onOpenFile, onLongPressFile)
            }
        }
    }

    if (showError != null) {
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("加载失败") },
            text = { Text(showError) },
            confirmButton = { TextButton(onClick = onDismissError) { Text("知道了") } },
        )
    }

    if (showPasswordDialog) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissPassword,
            title = { Text("需要密码") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("目录密码") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = { onSubmitPassword(text) }, enabled = text.isNotEmpty()) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = onDismissPassword) { Text("取消") } },
        )
    }
}

@Composable
private fun DetailListContent(
    uiState: DetailUiState,
    onOpenFolder: (path: String, name: String) -> Unit,
    onOpenFile: (path: String, name: String) -> Unit,
    onLongPressFile: (ObjectModel) -> Unit = {},
) {
    // 子目录路径 = 当前目录 + '/'（Flutter 版 path 传 '$path$name/'，name 带 '/' 后缀）
    val childPath = uiState.fullPath.trimEnd('/') + "/"

    if (uiState.layoutType == 2) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 120.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp),
        ) {
            items(uiState.objects, key = { it.name ?: it.hashCode().toString() }) { obj ->
                ObjectGridItem(
                    obj,
                    onClick = {
                        if (obj.type == 1) onOpenFolder(childPath, obj.name ?: "")
                        else onOpenFile(childPath, obj.name ?: "")
                    },
                    onLongClick = { onLongPressFile(obj) },
                )
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(uiState.objects, key = { it.name ?: it.hashCode().toString() }) { obj ->
                ObjectListItem(
                    obj,
                    onClick = {
                        if (obj.type == 1) onOpenFolder(childPath, obj.name ?: "")
                        else onOpenFile(childPath, obj.name ?: "")
                    },
                    onLongClick = { onLongPressFile(obj) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ObjectListItem(obj: ObjectModel, onClick: () -> Unit, onLongClick: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (obj.type == 1) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
            contentDescription = null,
            tint = if (obj.type == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = obj.name ?: "",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    if ((obj.size ?: 0) > 0) append(Formatters.fileSize(obj.size))
                    obj.modified?.let { if (isNotEmpty()) append(" · "); append(it.take(10)) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ObjectGridItem(obj: ObjectModel, onClick: () -> Unit, onLongClick: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = if (obj.type == 1) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
            contentDescription = null,
            tint = if (obj.type == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = Formatters.fileName(obj.name ?: ""),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
