package io.xlist.ui.common

import io.xlist.data.db.ServerDao
import io.xlist.data.db.ServerEntity
import io.xlist.data.repository.AListException
import io.xlist.data.repository.AListRepository
import io.xlist.data.security.PasswordCipher
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 添加服务器对话框的状态机（Home 空态与设置页共用；对应 AddServerBottomSheet 链路）。
 *
 * 逻辑：填了用户名/密码 → 登录测试（含 2FA 402 二次输入）；
 * 只填 URL → 匿名测试（GET /api/me）。测试通过才允许保存。
 */
class AddServerHandler(
    private val repository: AListRepository,
    private val serverDao: ServerDao,
    private val userStorage: UserStorage,
    private val passwordCipher: PasswordCipher,
) {

    data class AddServerUiState(
        val isTesting: Boolean = false,
        /** null=未测试；非空=测试结果文案（成功/失败原因） */
        val testResult: String? = null,
        /** 测试通过（保存按钮的依据） */
        val testPassed: Boolean = false,
        /** 402 → 需要 2FA 码 */
        val needOtp: Boolean = false,
    )

    private val _state = MutableStateFlow(AddServerUiState())
    val state: StateFlow<AddServerUiState> = _state.asStateFlow()

    /**
     * 测试服务器（对应 _testGuestUser / _testUrlAndUser）：
     * 只填 URL → 匿名（GET me）；填了账号 → 登录（402 时置 needOtp 等二次提交）。
     */
    suspend fun test(url: String, username: String, password: String, otp: String?) {
        _state.value = AddServerUiState(isTesting = true)
        try {
            if (username.isEmpty() && password.isEmpty()) {
                // 匿名：临时切 serverUrl 后调 me
                userStorage.setServerUrl(url)
                repository.me()
                _state.value = AddServerUiState(testResult = "匿名访问可用", testPassed = true)
            } else {
                userStorage.setServerUrl(url)
                repository.login(username, password, otp)
                _state.value = AddServerUiState(testResult = "登录成功", testPassed = true)
            }
        } catch (e: AListException) {
            if (e.code == 402) {
                _state.value = AddServerUiState(
                    testResult = "需要两步验证码", needOtp = true,
                )
            } else {
                _state.value = AddServerUiState(testResult = e.message ?: "测试失败")
            }
        } catch (e: Exception) {
            _state.value = AddServerUiState(testResult = e.message ?: "连接失败")
        }
    }

    /** 落库 + 切换（对应 AddServerBottomSheet 的保存链路），返回新 serverId */
    suspend fun saveAndSwitch(url: String, username: String, password: String): Int {
        val entity = ServerEntity(
            url = url.trim().trimEnd('/'),
            type = 0,
            username = username,
            password = passwordCipher.encrypt(password), // 落库前加密（旧明文行由 decrypt 兼容读出）
        )
        val id = serverDao.insertServer(entity).toInt()
        userStorage.setServerId(id)
        return id
    }

    fun reset() {
        _state.value = AddServerUiState()
    }
}
