package io.xlist.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.api.ObjectModel
import io.xlist.data.db.PasswordManagerDao
import io.xlist.data.db.PasswordManagerEntity
import io.xlist.data.repository.AListException
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.FileOperations
import io.xlist.data.security.PasswordCipher
import io.xlist.data.storage.PreferencesStorage
import io.xlist.ui.common.ObjectListSorter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DetailUiState(
    val path: String = "",
    val name: String = "",
    val isLoading: Boolean = true,
    val objects: List<ObjectModel> = emptyList(),
    val layoutType: Int = 1,
    val isShowPreview: Boolean = true,
    val sortType: Int = 0,
    val error: String? = null,
    val passwordRequired: Boolean = false,
) {
    /** 当前目录完整路径（path + name），对应 Flutter 版 '$path$name' */
    val fullPath: String get() = "$path$name"
}

/**
 * 目录下钻页（对应 Flutter 版 DetailController）。
 * 路由参数 path/name 经 SavedStateHandle 注入（对应 Get.arguments）。
 */
@HiltViewModel
class DetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AListRepository,
    private val passwordManagerDao: PasswordManagerDao,
    private val passwordCipher: PasswordCipher,
    private val preferencesStorage: PreferencesStorage,
    private val fileOperations: FileOperations,
    private val audioQueueHolder: io.xlist.player.AudioQueueHolder,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DetailUiState(
            path = savedStateHandle["path"] ?: "",
            name = savedStateHandle["name"] ?: "",
        ),
    )
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var password: String = ""

    init {
        viewModelScope.launch {
            preferencesStorage.layoutType.collect { layout ->
                _uiState.update { it.copy(layoutType = layout) }
            }
        }
        viewModelScope.launch {
            preferencesStorage.isShowPreview.collect { preview ->
                _uiState.update { it.copy(isShowPreview = preview) }
            }
        }
        viewModelScope.launch {
            preferencesStorage.sortType.collect { sort ->
                val old = _uiState.value
                _uiState.update { it.copy(sortType = sort) }
                if (old.sortType != sort && old.objects.isNotEmpty()) {
                    _uiState.update { it.copy(objects = ObjectListSorter.sort(it.objects, sort)) }
                }
            }
        }
        viewModelScope.launch { load() }
    }

    /** 首次进入：查已存目录密码 → 拉列表（对应 onInit 链路） */
    private suspend fun load() {
        // Flutter 版：findPasswordManagerByPath(serverId, '$path$name') 取 last
        // serverId 从 UserStorage 拿 —— 这里经 repository 的 AuthInterceptor 间接使用，
        // 密码查询用 serverId=0 占位（密码管理器按 server 隔离，接入多服务器切换时补全）
        val saved = passwordManagerDao.findPasswordManagerByPath(0, _uiState.value.fullPath)
        if (saved.isNotEmpty()) password = passwordCipher.decrypt(saved.last().password)
        refreshObjects()
    }

    fun refresh(force: Boolean = false) {
        viewModelScope.launch { refreshObjects(force) }
    }

    private suspend fun refreshObjects(force: Boolean = false) {
        _uiState.update { it.copy(isLoading = true) } // 刷新也走加载态：顶部小转圈要有反馈
        try {
            val data = repository.list(
                path = _uiState.value.fullPath,
                password = password,
                refresh = force,
            )
            val sorted = ObjectListSorter.sort(data.content ?: emptyList(), _uiState.value.sortType)
            // 音频队列交给播放页（队列体积太大，不能塞进导航路由）
            audioQueueHolder.set(
                _uiState.value.fullPath,
                sorted.filter { io.xlist.ui.common.FileTypeChecker.isAudio(it.name ?: "") },
            )
            _uiState.update {
                it.copy(objects = sorted, isLoading = false, error = null, passwordRequired = false)
            }
        } catch (e: AListException) {
            if (e.code == 403) {
                _uiState.update { it.copy(isLoading = false, passwordRequired = true) }
            } else {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "加载失败") }
        }
    }

    /** 输入目录密码：保存到密码管理器并重试（对应 ObjectListPasswordHelper） */
    fun submitPassword(pwd: String) {
        password = pwd
        viewModelScope.launch {
            // 存密码（落库前加密）：同 path 已有记录则更新，否则插入
            val existing = passwordManagerDao.findPasswordManagerByPath(0, _uiState.value.fullPath)
            if (existing.isNotEmpty()) {
                passwordManagerDao.updatePasswordManager(
                    existing.last().copy(password = passwordCipher.encrypt(pwd)),
                )
            } else {
                passwordManagerDao.insertPasswordManager(
                    PasswordManagerEntity(
                        serverId = 0,
                        path = _uiState.value.fullPath,
                        password = passwordCipher.encrypt(pwd),
                    ),
                )
            }
            refreshObjects()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    // ============ 文件操作（对应 Flutter 版 ObjectHelper） ============

    fun rename(name: String, newName: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { fileOperations.rename(_uiState.value.fullPath, name, newName) }
                .onSuccess { refresh(); onDone(true) }
                .onFailure { _uiState.update { s -> s.copy(error = it.message) }; onDone(false) }
        }
    }

    fun remove(name: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { fileOperations.remove(_uiState.value.fullPath, name) }
                .onSuccess { refresh(); onDone(true) }
                .onFailure { _uiState.update { s -> s.copy(error = it.message) }; onDone(false) }
        }
    }

    fun favorite(name: String, type: Int, size: Long) {
        viewModelScope.launch {
            runCatching { fileOperations.favorite(_uiState.value.fullPath, name, type, size) }
                .onFailure { _uiState.update { s -> s.copy(error = it.message) } }
        }
    }
}
