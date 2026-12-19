package io.xlist.ui.document

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.ArrowBack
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
import androidx.compose.ui.graphics.asImageBitmap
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

// ============ PDF（下载 → PdfRenderer 逐页位图 → 翻页） ============

@Composable
private fun PdfContent(rawUrl: String) {
    var pages by remember(rawUrl) { mutableStateOf<List<android.graphics.Bitmap>>(emptyList()) }
    var error by remember(rawUrl) { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(rawUrl) {
        runCatching {
            // 阻塞下载 + PdfRenderer 必须下 IO 线程（主线程 execute() 真机抛 NetworkOnMainThreadException）
            val pagesResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // 下载到缓存（PdfRenderer 只吃本地文件 fd）
                val client = okhttp3.OkHttpClient()
                val request = okhttp3.Request.Builder().url(rawUrl).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("下载失败: HTTP ${resp.code}")
                    val tmp = java.io.File(context.cacheDir, "pdf_preview_${rawUrl.hashCode()}.pdf")
                    resp.body?.byteStream()?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    // PdfRenderer 逐页渲染
                    android.os.ParcelFileDescriptor.open(
                        tmp, android.os.ParcelFileDescriptor.MODE_READ_ONLY,
                    ).use { fd ->
                        android.graphics.pdf.PdfRenderer(fd).use { renderer ->
                            val bitmaps = mutableListOf<android.graphics.Bitmap>()
                            for (i in 0 until renderer.pageCount) {
                                renderer.openPage(i).use { page ->
                                    // 按屏幕宽缩放（PdfRenderer 默认 72dpi 太小）
                                    val scale = 2
                                    val bitmap = android.graphics.Bitmap.createBitmap(
                                        page.width * scale, page.height * scale,
                                        android.graphics.Bitmap.Config.ARGB_8888,
                                    )
                                    bitmap.eraseColor(android.graphics.Color.WHITE)
                                    page.render(bitmap, null, null,
                                        android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    bitmaps.add(bitmap)
                                }
                            }
                            bitmaps
                        }
                    }.also { tmp.delete() }
                }
            }
            pages = pagesResult
        }.onFailure { error = it.message }
    }

    when {
        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("PDF 加载失败: $error", color = MaterialTheme.colorScheme.error)
        }
        pages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        else -> {
            val pagerState = androidx.compose.foundation.pager.rememberPagerState(
                pageCount = { pages.size },
            )
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                androidx.compose.foundation.Image(
                    bitmap = pages[page].asImageBitmap(),
                    contentDescription = "第 ${page + 1} 页",
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (pages.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${pages.size}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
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
