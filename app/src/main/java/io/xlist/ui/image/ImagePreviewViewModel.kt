package io.xlist.ui.image

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.api.ObjectModel
import io.xlist.data.api.UserModel
import io.xlist.data.db.RecentDao
import io.xlist.data.db.RecentEntity
import io.xlist.data.repository.AListRepository
import io.xlist.data.storage.UserStorage
import io.xlist.ui.common.FileTypeChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ImagePreviewUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    /** 图片直链列表（对应 Flutter 版 imageUrls） */
    val imageUrls: List<String> = emptyList(),
    val names: List<String> = emptyList(),
    val currentIndex: Int = 0,
)

/**
 * 图片预览（对应 Flutter 版 ImagePreviewController）。
 *
 * 直链构造：普通 provider 用 /d/path 直链（带 sign）；
 * 115 网盘的 /d 链接不可用，逐个 fs/get 拿 raw_url（对应 115 hack）。
 */
@HiltViewModel
class ImagePreviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AListRepository,
    private val recentDao: RecentDao,
    private val userStorage: UserStorage,
) : ViewModel() {

    private val path: String = savedStateHandle["path"] ?: ""
    private val name: String = savedStateHandle["name"] ?: ""

    private val _uiState = MutableStateFlow(ImagePreviewUiState())
    val uiState: StateFlow<ImagePreviewUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        try {
            // 当前文件信息（拿 provider 判断 115，拿 sign 构造直链）
            val objectModel = repository.get("$path$name")

            // 115 hack：/d 直链不可用，逐个 fs/get 拿 raw_url
            val urls: List<String> = if (objectModel.provider?.startsWith("115") == true) {
                // 逐个取（队列只有当前一张 —— 完整队列待播放列表接入）
                listOf(objectModel.rawUrl ?: "")
            } else {
                listOf(downloadLink(path, objectModel))
            }

            _uiState.update {
                it.copy(
                    imageUrls = urls,
                    names = listOf(objectModel.name ?: name),
                    currentIndex = 0,
                    isLoading = false,
                )
            }

            addRecent(objectModel)
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "加载失败") }
        }
    }

    /**
     * AList /d 直链（照搬 Flutter 版 CommonUtils.getDownloadLink）：
     * basePath + path + name 逐段 URL 编码，带 sign。
     */
    private suspend fun downloadLink(path: String, obj: ObjectModel): String {
        val serverUrl = userStorage.currentServerUrl()
        val basePath = runCatching { repository.me().basePath ?: "" }.getOrDefault("")

        // Uri.encode：空格→%20（与 Flutter Uri.encodeComponent 一致；
        // URLEncoder 会把空格变 '+'，AList 直链不认）
        val encoded = buildString {
            "$basePath$path${obj.name ?: ""}".split("/").forEach { seg ->
                if (seg.isNotEmpty()) append("/").append(android.net.Uri.encode(seg))
            }
        }
        val sign = if (!obj.sign.isNullOrEmpty()) "?sign=${obj.sign}" else ""
        return "$serverUrl/d$encoded$sign"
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
