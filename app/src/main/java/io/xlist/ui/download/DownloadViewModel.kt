package io.xlist.ui.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.download.DownloadItem
import io.xlist.download.DownloadRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadUiState(
    val isLoading: Boolean = true,
    val items: List<DownloadItem> = emptyList(),
    val error: String? = null,
)

/** 下载管理页（对应 Flutter 版 setting/download 页） */
@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DownloadUiState())
    val uiState: StateFlow<DownloadUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            downloadRepository.observeDownloads().collect { items ->
                _uiState.update { it.copy(items = items, isLoading = false) }
            }
        }
    }

    fun cancel(item: DownloadItem) {
        viewModelScope.launch {
            runCatching { downloadRepository.deleteByTaskId(item.taskId) }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
