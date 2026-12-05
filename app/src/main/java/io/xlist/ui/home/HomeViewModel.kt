package io.xlist.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.api.ObjectModel
import io.xlist.data.api.UserModel
import io.xlist.data.db.ServerDao
import io.xlist.data.db.ServerEntity
import io.xlist.data.repository.AListException
import io.xlist.data.repository.AListRepository
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import io.xlist.ui.common.ObjectListSorter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Home 页 UI 状态（不可变，UDF 单向流出）。
 * [passwordRequired] 对应 Flutter 版 403 密码弹窗链路。
 */
data class HomeUiState(
    val isLoading: Boolean = true,
    val serverId: Int = 0,
    val serverUrl: String = "",
    val user: UserModel? = null,
    val objects: List<ObjectModel> = emptyList(),
    val layoutType: Int = 1, // LayoutType.list
    val isShowPreview: Boolean = true,
    val sortType: Int = 0, // SortType.timeDesc
    val error: String? = null,
    val passwordRequired: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: AListRepository,
    private val serverDao: ServerDao,
    private val userStorage: UserStorage,
    private val preferencesStorage: PreferencesStorage,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /** 当前服务器（切换服务器后重载） */
    private var currentServer: ServerEntity? = null
    private var password: String = ""

    init {
        // 偏好（布局/预览/排序）随 DataStore 流式更新
        viewModelScope.launch {
            combine(
                preferencesStorage.layoutType,
                preferencesStorage.isShowPreview,
                preferencesStorage.sortType,
            ) { layout, preview, sort ->
                Triple(layout, preview, sort)
            }.collect { (layout, preview, sort) ->
                val old = _uiState.value
                _uiState.update {
                    it.copy(layoutType = layout, isShowPreview = preview, sortType = sort)
                }
                // 排序变化时重排现有数据（不重新请求）
                if (old.sortType != sort && old.objects.isNotEmpty()) {
                    _uiState.update {
                        it.copy(objects = ObjectListSorter.sort(it.objects, sort))
                    }
                }
            }
        }
        viewModelScope.launch {
            var first = true
            userStorage.serverId.collect { id ->
                if (first || id != _uiState.value.serverId) {
                    first = false
                    _uiState.update { it.copy(serverId = id) }
                    loadServer(id)
                }
            }
        }
    }

    /** 首次进入：找服务器 → 验 token → 拉列表（对应 Flutter 版 onInit 链路） */
    private suspend fun bootstrap(serverId: Int) {
        val server = serverDao.findServerById(serverId) ?: run {
            _uiState.update { it.copy(isLoading = false) }
            return
        }
        currentServer = server
        userStorage.setServerUrl(server.url)
        _uiState.update { it.copy(serverUrl = server.url) }

        // token 失效则重登录（对应 resetUserToken；2FA 留待设置页流程）
        try {
            val user = repository.me()
            _uiState.update { it.copy(user = user) }
        } catch (e: Exception) {
            runCatching { repository.login(server.username, server.password) }
        }
        refreshObjects()
    }

    private suspend fun loadServer(serverId: Int) {
        _uiState.update { it.copy(isLoading = true, objects = emptyList(), error = null) }
        bootstrap(serverId)
    }

    fun refresh(force: Boolean = false) {
        viewModelScope.launch {
            refreshObjects(force)
        }
    }

    private suspend fun refreshObjects(force: Boolean = false) {
        try {
            val data = repository.list(path = "/", password = password, refresh = force)
            val sorted = ObjectListSorter.sort(data.content ?: emptyList(), _uiState.value.sortType)
            _uiState.update {
                it.copy(objects = sorted, isLoading = false, error = null, passwordRequired = false)
            }
        } catch (e: AListException) {
            if (e.code == 403) {
                // 根目录密码：Flutter 版弹窗输入后重试；这里置标志由 UI 弹对话框
                _uiState.update { it.copy(isLoading = false, passwordRequired = true) }
            } else {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "加载失败") }
        }
    }

    /** 用户输入目录密码后重试（对应 ObjectListPasswordHelper 链路） */
    fun submitPassword(pwd: String) {
        password = pwd
        refresh()
    }

    /** 添加服务器（对应 AddServerBottomSheet 的落库 + 切换） */
    fun addServer(url: String, username: String, password: String) {
        viewModelScope.launch {
            val entity = ServerEntity(
                url = url.trim().trimEnd('/'),
                type = 0,
                username = username,
                password = password,
            )
            val id = serverDao.insertServer(entity).toInt()
            userStorage.setServerId(id)
            // serverId 流会触发 loadServer
        }
    }

    // ============ 添加服务器对话框状态 ============

    data class AddServerUiState(
        val isTesting: Boolean = false,
        /** null=未测试；非空=测试结果文案（成功/失败原因） */
        val testResult: String? = null,
        /** 测试通过（保存按钮的依据） */
        val testPassed: Boolean = false,
        /** 402 → 需要 2FA 码 */
        val needOtp: Boolean = false,
    )

    private val _addServerState = MutableStateFlow(AddServerUiState())
    val addServerState: StateFlow<AddServerUiState> = _addServerState.asStateFlow()

    /**
     * 测试服务器（对应 _testGuestUser / _testUrlAndUser）：
     * 只填 URL → 匿名（GET me）；填了账号 → 登录（402 时置 needOtp 等二次提交）。
     */
    fun testServer(url: String, username: String, password: String, otp: String?) {
        viewModelScope.launch {
            _addServerState.value = AddServerUiState(isTesting = true)
            try {
                if (username.isEmpty() && password.isEmpty()) {
                    // 匿名：临时切 serverUrl 后调 me
                    userStorage.setServerUrl(url)
                    repository.me()
                    _addServerState.value = AddServerUiState(testResult = "匿名访问可用", testPassed = true)
                } else {
                    userStorage.setServerUrl(url)
                    repository.login(username, password, otp)
                    _addServerState.value = AddServerUiState(testResult = "登录成功", testPassed = true)
                }
            } catch (e: AListException) {
                if (e.code == 402) {
                    _addServerState.value = AddServerUiState(
                        testResult = "需要两步验证码", needOtp = true,
                    )
                } else {
                    _addServerState.value = AddServerUiState(testResult = e.message ?: "测试失败")
                }
            } catch (e: Exception) {
                _addServerState.value = AddServerUiState(testResult = e.message ?: "连接失败")
            }
        }
    }

    fun resetAddServerState() {
        _addServerState.value = AddServerUiState()
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
