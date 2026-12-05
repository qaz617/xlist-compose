package io.xlist.ui.detail

import androidx.compose.foundation.clickable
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
    onOpenFile: (path: String, name: String) -> Unit,
    viewModel: DetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.error) { showError = uiState.error }
    var showPasswordDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.passwordRequired) { showPasswordDialog = uiState.passwordRequired }

    DetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRefresh = { viewModel.refresh() },
        onOpenFolder = onOpenFolder,
        onOpenFile = onOpenFile,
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
fun DetailScreen(
    uiState: DetailUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFolder: (path: String, name: String) -> Unit,
    onOpenFile: (path: String, name: String) -> Unit,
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
                else -> DetailListContent(uiState, onOpenFolder, onOpenFile)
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
                ObjectGridItem(obj) {
                    if (obj.type == 1) onOpenFolder(childPath, obj.name ?: "")
                    else onOpenFile(childPath, obj.name ?: "")
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(uiState.objects, key = { it.name ?: it.hashCode().toString() }) { obj ->
                ObjectListItem(obj) {
                    if (obj.type == 1) onOpenFolder(childPath, obj.name ?: "")
                    else onOpenFile(childPath, obj.name ?: "")
                }
            }
        }
    }
}

@Composable
private fun ObjectListItem(obj: ObjectModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
private fun ObjectGridItem(obj: ObjectModel, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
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
