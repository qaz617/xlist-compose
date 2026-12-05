package io.xlist.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
fun HomeRoute(
    onOpenSettings: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // 错误一次性消费
    var showError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.error) { showError = uiState.error }

    // 403 密码弹窗（对应 Flutter 版 ObjectListPasswordHelper）
    var showPasswordDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.passwordRequired) { showPasswordDialog = uiState.passwordRequired }

    HomeScreen(
        uiState = uiState,
        onRefresh = { viewModel.refresh() },
        onOpenSettings = onOpenSettings,
        showError = showError,
        onDismissError = { viewModel.clearError(); showError = null },
        showPasswordDialog = showPasswordDialog,
        onSubmitPassword = {
            viewModel.submitPassword(it)
            showPasswordDialog = false
        },
        onDismissPassword = { showPasswordDialog = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    showError: String?,
    onDismissError: () -> Unit,
    showPasswordDialog: Boolean,
    onSubmitPassword: (String) -> Unit,
    onDismissPassword: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Xlist") },
                navigationIcon = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "设置")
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
                uiState.serverId == 0 -> EmptyServerContent()
                uiState.objects.isEmpty() -> EmptyContent("目录为空")
                else -> ObjectListContent(uiState)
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
        PasswordDialog(onSubmit = onSubmitPassword, onDismiss = onDismissPassword)
    }
}

// ============ 列表 / 网格 ============

@Composable
private fun ObjectListContent(uiState: HomeUiState) {
    if (uiState.layoutType == 2) { // LayoutType.grid
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 120.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp),
        ) {
            items(uiState.objects, key = { it.name ?: it.hashCode().toString() }) { obj ->
                ObjectGridItem(obj)
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(uiState.objects, key = { it.name ?: it.hashCode().toString() }) { obj ->
                ObjectListItem(obj)
            }
        }
    }
}

@Composable
private fun ObjectListItem(obj: ObjectModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { /* TODO: 目录→下钻，文件→预览（下一屏） */ }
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

@Composable
private fun ObjectGridItem(obj: ObjectModel) {
    Column(
        modifier = Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { /* TODO */ }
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

// ============ 空态 ============

@Composable
private fun EmptyServerContent() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有添加服务器", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Xlist 是 AList 客户端，先添加一个 AList 服务器开始浏览",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { /* TODO: AddServerDialog（下一屏） */ }) {
            Text("添加服务器")
        }
    }
}

@Composable
private fun EmptyContent(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ============ 密码弹窗 ============

@Composable
private fun PasswordDialog(onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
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
            TextButton(onClick = { onSubmit(text) }, enabled = text.isNotEmpty()) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
