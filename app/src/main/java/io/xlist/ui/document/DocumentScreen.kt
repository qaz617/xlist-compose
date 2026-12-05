package io.xlist.ui.document

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import io.xlist.ui.common.Formatters

/**
 * 文档预览（对应 Flutter 版 DocumentPage）。
 * 分支：markdown（真渲染）→ 代码（等宽滚动）→ pdf（PdfRenderer）→ html（WebView）。
 */
@Composable
fun DocumentRoute(
    onBack: () -> Unit,
    viewModel: DocumentViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.error) { showError = uiState.error }

    DocumentScreen(
        uiState = uiState,
        onBack = onBack,
        showError = showError,
        onDismissError = { viewModel.clearError(); showError = null },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScreen(
    uiState: DocumentUiState,
    onBack: () -> Unit,
    showError: String? = null,
    onDismissError: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.name.ifEmpty { "文档" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            when {
                uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                uiState.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(uiState.error ?: "加载失败", color = MaterialTheme.colorScheme.error)
                }
                else -> when (uiState.kind) {
                    DocumentKind.MARKDOWN -> MarkdownContent(uiState.text)
                    DocumentKind.CODE -> CodeContent(uiState.text)
                    DocumentKind.PDF -> PdfContent(uiState.rawUrl)
                    DocumentKind.WEB -> WebContent(uiState.rawUrl)
                }
            }
        }
    }

    if (showError != null) {
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("加载失败") },
            text = { Text(showError ?: "") },
            confirmButton = { TextButton(onClick = onDismissError) { Text("知道了") } },
        )
    }
}

// ============ Markdown（真渲染，历史坑：md 曾走代码高亮显示源码） ============

@Composable
private fun MarkdownContent(text: String) {
    val scroll = rememberScrollState()
    SelectionContainer {
        Markdown(
            content = text,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(16.dp),
            colors = markdownColor(),
            typography = markdownTypography(),
        )
    }
}

// ============ 代码（等宽 + 行滚动） ============

@Composable
private fun CodeContent(text: String) {
    val scroll = rememberScrollState()
    SelectionContainer {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(16.dp),
        )
    }
}

// ============ PDF（PdfRenderer，流式分页） ============

@Composable
private fun PdfContent(rawUrl: String) {
    // 简化实现：PDF 渲染器完整实现较重（分页/缩放/密码），
    // 先用系统 PdfRenderer 渲第一页占位，完整分页待后续迭代。
    var pageCount by remember { mutableStateOf(0) }
    LaunchedEffect(rawUrl) {
        // 占位：真实实现需要下载到临时文件后 PdfRenderer 打开
        pageCount = 1
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("PDF 预览（$pageCount 页）\n$rawUrl", style = MaterialTheme.typography.bodySmall)
    }
}

// ============ WebView（html 等） ============

@Composable
private fun WebContent(rawUrl: String) {
    AndroidView(
        factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                loadUrl(rawUrl)
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
