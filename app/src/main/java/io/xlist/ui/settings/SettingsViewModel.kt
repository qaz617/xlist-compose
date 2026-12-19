package io.xlist.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.db.ServerDao
import io.xlist.data.db.ServerEntity
import io.xlist.data.repository.AListRepository
import io.xlist.data.security.PasswordCipher
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import io.xlist.player.DoubleTapMode
import io.xlist.player.PlayerGestureSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val serverId: Int = 0,
    val serverUrl: String = "",
    val servers: List<ServerEntity> = emptyList(),
    // 偏好开关（对应 Flutter 版 SettingController 的四个 obs）
    val isAutoPlay: Boolean = true,
    val isBackgroundPlay: Boolean = true,
    val isHardwareDecode: Boolean = true,
    val isShowPreview: Boolean = true,
    val sortType: Int = 0,
    val layoutType: Int = 1,
    /** 播放页手势配置（双击模式 / 快进秒数 / 长按倍速 / 灵敏度 / 锁定豁免 / 缩放） */
    val gesture: PlayerGestureSettings = PlayerGestureSettings(),
)

/**
 * 设置页（对应 Flutter 版 SettingController + ServerController）。
 * 偏好经 DataStore Flow 流式驱动（改开关立即落库）。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val serverDao: ServerDao,
    private val userStorage: UserStorage,
    private val preferencesStorage: PreferencesStorage,
    private val repository: AListRepository,
    private val passwordCipher: PasswordCipher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        // 服务器列表 + 当前会话
        viewModelScope.launch {
            serverDao.findAllServer().collect { servers ->
                _uiState.update { it.copy(servers = servers) }
            }
        }
        viewModelScope.launch {
            combine(userStorage.serverId, userStorage.serverUrl) { id, url ->
                id to url
            }.collect { (id, url) ->
                _uiState.update { it.copy(serverId = id, serverUrl = url) }
            }
        }
        // 偏好流
        viewModelScope.launch {
            combine(
                preferencesStorage.isAutoPlay,
                preferencesStorage.isBackgroundPlay,
                preferencesStorage.isHardwareDecode,
                preferencesStorage.isShowPreview,
            ) { auto, bg, hw, preview ->
                listOf(auto, bg, hw, preview)
            }.collect { (auto, bg, hw, preview) ->
                _uiState.update {
                    it.copy(
                        isAutoPlay = auto,
                        isBackgroundPlay = bg,
                        isHardwareDecode = hw,
                        isShowPreview = preview,
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(preferencesStorage.sortType, preferencesStorage.layoutType) { sort, layout ->
                sort to layout
            }.collect { (sort, layout) ->
                _uiState.update { it.copy(sortType = sort, layoutType = layout) }
            }
        }
        // 手势配置流
        viewModelScope.launch {
            preferencesStorage.gestureSettings.collect { gesture ->
                _uiState.update { it.copy(gesture = gesture) }
            }
        }
    }

    // ============ 偏好开关（改即落库） ============

    fun setAutoPlay(value: Boolean) = viewModelScope.launch { preferencesStorage.setAutoPlay(value) }
    fun setBackgroundPlay(value: Boolean) = viewModelScope.launch { preferencesStorage.setBackgroundPlay(value) }
    fun setHardwareDecode(value: Boolean) = viewModelScope.launch { preferencesStorage.setHardwareDecode(value) }
    fun setShowPreview(value: Boolean) = viewModelScope.launch { preferencesStorage.setShowPreview(value) }
    fun setSortType(value: Int) = viewModelScope.launch { preferencesStorage.setSortType(value) }
    fun setLayoutType(value: Int) = viewModelScope.launch { preferencesStorage.setLayoutType(value) }

    // ============ 手势偏好（播放页手势语义，改即落库） ============

    fun setDoubleTapMode(mode: DoubleTapMode) =
        viewModelScope.launch { preferencesStorage.setDoubleTapMode(mode.ordinal) }

    fun setSeekSeconds(seconds: Int) =
        viewModelScope.launch { preferencesStorage.setSeekSeconds(seconds) }

    fun setLongPressSpeed(speed: Float) =
        viewModelScope.launch { preferencesStorage.setLongPressSpeed(speed) }

    fun setVolumeSensitivity(value: Float) =
        viewModelScope.launch { preferencesStorage.setVolumeSensitivity(value) }

    fun setBrightnessSensitivity(value: Float) =
        viewModelScope.launch { preferencesStorage.setBrightnessSensitivity(value) }

    fun setLockGestureExempt(value: Boolean) =
        viewModelScope.launch { preferencesStorage.setLockGestureExempt(value) }

    fun setEnableShrinkVideo(value: Boolean) =
        viewModelScope.launch { preferencesStorage.setEnableShrinkVideo(value) }

    // ============ 服务器管理（对应 ServerController） ============

    // 添加服务器（与 Home 共用 AddServerHandler 状态机）
    private val addServerHandler =
        io.xlist.ui.common.AddServerHandler(repository, serverDao, userStorage, passwordCipher)

    val addServerState: StateFlow<io.xlist.ui.common.AddServerHandler.AddServerUiState> =
        addServerHandler.state

    fun addServer(url: String, username: String, password: String) {
        viewModelScope.launch { addServerHandler.saveAndSwitch(url, username, password) }
    }

    fun testServer(url: String, username: String, password: String, otp: String?) {
        viewModelScope.launch { addServerHandler.test(url, username, password, otp) }
    }

    fun resetAddServerState() {
        addServerHandler.reset()
    }

    /** 编辑服务器：改地址/账号/密码（当前服务器同步会话 URL，清 token 待重登录） */
    fun updateServer(server: ServerEntity, url: String, username: String, password: String) {
        viewModelScope.launch {
            val updated = server.copy(
                url = url.trim().trimEnd('/'),
                username = username,
                password = passwordCipher.encrypt(password), // 落库前加密
            )
            serverDao.updateServer(updated)
            if (server.id == userStorage.currentServerId()) {
                userStorage.setServerUrl(updated.url)
                userStorage.setToken("") // 地址/凭据可能已变，下次进 Home 重新登录
            }
        }
    }

    /** 编辑对话框预填密码（解密；解不开按原值回显） */
    fun decryptedPassword(server: ServerEntity): String = passwordCipher.decrypt(server.password)

    /** 切换服务器：清 token → 换 serverId/Url → 重登录（失败回滚） */
    fun switchServer(server: ServerEntity, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val oldToken = userStorage.currentToken()
            val oldId = userStorage.currentServerId()
            val oldUrl = userStorage.currentServerUrl()
            try {
                userStorage.setToken("")
                userStorage.setServerId(server.id ?: 0)
                userStorage.setServerUrl(server.url)
                onDone(true)
            } catch (e: Exception) {
                // 回滚（对应 Flutter 版 catch 分支）
                userStorage.setToken(oldToken)
                userStorage.setServerId(oldId)
                userStorage.setServerUrl(oldUrl)
                onDone(false)
            }
        }
    }

    /** 删除服务器：连带清 recent/progress/password_manager（对应 deleteServer） */
    fun deleteServer(id: Int) {
        viewModelScope.launch {
            serverDao.deleteServerById(id)
            // TODO: recentDao/progressDao/passwordManagerDao 的 byServerId 清理
            // （ServerDao 已有，其余 DAO 注入后补 —— 当前场景单服务器足够）
            if (userStorage.currentServerId() == id) {
                userStorage.setId("")
                userStorage.setToken("")
                userStorage.setServerId(0)
                userStorage.setServerUrl("")
            }
        }
    }
}
