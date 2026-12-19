package io.xlist.ui.document

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.api.ObjectModel
import io.xlist.data.db.RecentDao
import io.xlist.data.db.RecentEntity
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
import io.xlist.data.storage.UserStorage
import io.xlist.ui.common.DocumentTypeChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

/** 文档渲染方式（对应 Flutter 版 document/view.dart 的分支顺序） */
enum class DocumentKind {
    MARKDOWN, // md：真渲染（历史坑：md 同时命中 isCode，曾走代码高亮显示源码）
    CODE,     // 代码：语法高亮
    PDF,      // pdf：PDF 渲染器
    WEB,      // html 等：WebView
}

data class DocumentUiState(
    val isLoading: Boolean = true,
    val name: String = "",
    val error: String? = null,
    val kind: DocumentKind = DocumentKind.WEB,
    /** 代码/markdown 的原始文本 */
    val text: String = "",
    /** PDF / WebView 的直链 */
    val rawUrl: String = "",
)

/**
 * 文档预览（对应 Flutter 版 DocumentController）。
 *
 * 分支顺序照搬：markdown → 代码（排除 md/html）→ pdf → WebView。
 * md 必须排在代码分支之前 —— md 同时命中 isCode，顺序错了会静默回归成源码显示。
 */
@HiltViewModel
class DocumentViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AListRepository,
    private val strmResolver: StrmResolver,
    private val recentDao: RecentDao,
    private val userStorage: UserStorage,
    private val okHttpClient: OkHttpClient,
    private val downloadLinkBuilder: io.xlist.data.repository.DownloadLinkBuilder,
) : ViewModel() {

    private val path: String = savedStateHandle["path"] ?: ""
    private val name: String = savedStateHandle["name"] ?: ""

    private val _uiState = MutableStateFlow(DocumentUiState(name = name))
    val uiState: StateFlow<DocumentUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        try {
            val objectModel = repository.get("$path$name")
            val objName = objectModel.name ?: name

            val kind = when {
                DocumentTypeChecker.isMarkdown(objName) -> DocumentKind.MARKDOWN
                DocumentTypeChecker.isCode(objName) -> DocumentKind.CODE
                DocumentTypeChecker.isPdf(objName) -> DocumentKind.PDF
                else -> DocumentKind.WEB
            }

            val rawUrl = objectModel.rawUrl?.takeIf { it.isNotEmpty() }
                ?: downloadLinkBuilder.build(path, objectModel) // raw_url 缺失 → /d 直链兜底

            // 代码/markdown：拉原始文本（对应 Flutter 版 Dio.get rawUrl）
            val text = if (kind == DocumentKind.MARKDOWN || kind == DocumentKind.CODE) {
                fetchText(objectModel, rawUrl)
            } else {
                ""
            }

            _uiState.update {
                it.copy(
                    name = objName,
                    kind = kind,
                    text = text,
                    rawUrl = rawUrl,
                    isLoading = false,
                )
            }

            addRecent(objectModel)
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "加载失败") }
        }
    }

    private suspend fun fetchText(objectModel: ObjectModel, rawUrl: String): String =
        // 阻塞网络必须下 IO 线程：主线程 execute() 真机抛 NetworkOnMainThreadException
        withContext(Dispatchers.IO) {
            if (rawUrl.isEmpty()) throw IllegalStateException("文件没有可读取地址")
            val request = Request.Builder()
                .url(rawUrl)
                .apply { strmResolver.headersFor(objectModel, rawUrl).forEach { (k, v) -> header(k, v) } }
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("读取失败: HTTP ${resp.code}")
                resp.body?.string() ?: ""
            }
        }

    private suspend fun addRecent(objectModel: ObjectModel) {
        val serverId = userStorage.currentServerId()
        val existing = recentDao.findRecentByServerIdAndPath(serverId, path, objectModel.name ?: name)
        if (existing != null) {
            recentDao.updateRecent(
                existing.copy(
                    type = objectModel.type ?: existing.type,
                    size = (objectModel.size ?: 0).toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        } else {
            recentDao.insertRecent(
                RecentEntity(
                    serverId = serverId,
                    path = path,
                    name = objectModel.name ?: name,
                    type = objectModel.type ?: 0,
                    size = (objectModel.size ?: 0).toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
