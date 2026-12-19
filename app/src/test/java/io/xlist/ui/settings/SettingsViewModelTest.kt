package io.xlist.ui.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.ServerEntity
import io.xlist.data.db.XlistDatabase
import io.xlist.data.repository.AListRepository
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.viewModelScope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** SettingsViewModel：偏好开关落库、服务器切换/删除。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var preferencesStorage: PreferencesStorage
    private lateinit var vm: SettingsViewModel
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, XlistDatabase::class.java)
            .allowMainThreadQueries().build()
        userStorage = UserStorage(context)
        preferencesStorage = PreferencesStorage(context)
        runBlocking {
            userStorage.setServerId(0)
            userStorage.setToken("")
        }
        // repository 只为构造 AddServerHandler（本组用例不走网络）
        val retrofit = Retrofit.Builder()
            .baseUrl("http://localhost/")
            .client(OkHttpClient())
            .addConverterFactory(NetworkDefaults.json.asConverterFactory("application/json".toMediaType()))
            .build()
        vm = SettingsViewModel(
            db.serverDao(),
            userStorage,
            preferencesStorage,
            AListRepository(retrofit.create(AListApi::class.java), userStorage),
            io.xlist.data.security.FakePasswordCipher(),
        )
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        db.close()
    }

    private fun awaitUntil(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("awaitUntil timeout, condition not met")
            }
            dispatcher.scheduler.advanceUntilIdle()
            Thread.sleep(20)
        }
    }

    @Test
    fun togglePreferencePersistsToDataStore() = runBlocking {
        // 初始默认 true
        awaitUntil(5_000) { vm.uiState.value.isAutoPlay }
        assertTrue(vm.uiState.value.isAutoPlay)

        vm.setAutoPlay(false)
        awaitUntil(5_000) { !vm.uiState.value.isAutoPlay }
        // DataStore 落库
        assertFalse(preferencesStorage.isAutoPlay.first())
        vm.viewModelScope.cancel()
    }

    @Test
    fun sortAndLayoutPersist() = runBlocking {
        vm.setSortType(3) // 名称升序
        vm.setLayoutType(2) // 网格
        awaitUntil(5_000) { vm.uiState.value.sortType == 3 && vm.uiState.value.layoutType == 2 }

        assertEquals(3, preferencesStorage.sortType.first())
        assertEquals(2, preferencesStorage.layoutType.first())
        vm.viewModelScope.cancel()
    }

    @Test
    fun gestureSettingsPersistAndFlowBack() = runBlocking {
        // 默认值（对齐 xiaomiao-player）：混合双击 / 10 秒 / 2.0x / 灵敏度 1.0
        awaitUntil(5_000) { vm.uiState.value.gesture == io.xlist.player.PlayerGestureSettings() }

        vm.setDoubleTapMode(io.xlist.player.DoubleTapMode.SEEK)
        vm.setSeekSeconds(15)
        vm.setLongPressSpeed(3f)
        vm.setVolumeSensitivity(1.5f)
        vm.setBrightnessSensitivity(0.5f)
        vm.setLockGestureExempt(true)
        vm.setEnableShrinkVideo(false)

        awaitUntil(5_000) {
            val g = vm.uiState.value.gesture
            g.doubleTapMode == io.xlist.player.DoubleTapMode.SEEK &&
                g.seekSeconds == 15 &&
                g.longPressSpeed == 3f &&
                g.volumeSensitivity == 1.5f &&
                g.brightnessSensitivity == 0.5f &&
                g.lockGestureExempt &&
                !g.enableShrinkVideo
        }

        // 落库校验（重进播放页/设置页读到的就是这份）
        val persisted = preferencesStorage.gestureSettings.first()
        assertEquals(io.xlist.player.DoubleTapMode.SEEK, persisted.doubleTapMode)
        assertEquals(15, persisted.seekSeconds)
        assertEquals(3f, persisted.longPressSpeed)
        assertEquals(1.5f, persisted.volumeSensitivity)
        assertEquals(0.5f, persisted.brightnessSensitivity)
        assertTrue(persisted.lockGestureExempt)
        assertFalse(persisted.enableShrinkVideo)
        vm.viewModelScope.cancel()
    }

    @Test
    fun addServerInsertsEncryptsAndSwitches() = runBlocking {
        vm.addServer("https://new.example.com/", "u", "p")
        awaitUntil(5_000) { runBlocking { userStorage.currentServerId() > 0 } }

        val id = userStorage.currentServerId()
        val saved = db.serverDao().findServerById(id)
        assertEquals("https://new.example.com", saved?.url) // 尾斜杠已归一
        // 服务器密码落库为密文（明文不进 Room）
        assertEquals("enc:p", saved?.password)
        vm.viewModelScope.cancel()
    }

    @Test
    fun updateServerRewritesRowAndSyncsSession() = runBlocking {
        val id = db.serverDao().insertServer(
            ServerEntity(url = "https://old.example.com", type = 0, username = "u", password = "oldpw"),
        ).toInt()
        runBlocking {
            userStorage.setServerId(id)
            userStorage.setServerUrl("https://old.example.com")
            userStorage.setToken("tok")
        }

        val server = db.serverDao().findServerById(id)!!
        // 编辑对话框预填密码走解密（FakePasswordCipher：无前缀旧明文原样回显）
        assertEquals("oldpw", vm.decryptedPassword(server))

        vm.updateServer(server, "https://new.example.com/", "u2", "newpw")
        // 等到「库行 + 会话同步」都完成（updateServer 是先落库后同步会话）
        awaitUntil(5_000) {
            runBlocking {
                db.serverDao().findServerById(id)?.url == "https://new.example.com" &&
                    userStorage.currentServerUrl() == "https://new.example.com" &&
                    userStorage.currentToken() == ""
            }
        }

        val saved = db.serverDao().findServerById(id)!!
        assertEquals("https://new.example.com", saved.url) // 尾斜杠已归一
        assertEquals("u2", saved.username)
        assertEquals("enc:newpw", saved.password) // 落库为密文
        // 当前服务器：会话 URL 同步 + token 清空（下次进 Home 重登录）
        assertEquals("https://new.example.com", userStorage.currentServerUrl())
        assertEquals("", userStorage.currentToken())
        vm.viewModelScope.cancel()
    }

    @Test
    fun switchServerUpdatesSession() = runBlocking {
        val id = db.serverDao().insertServer(
            ServerEntity(url = "https://new.example.com", type = 0, username = "u2", password = "p2"),
        ).toInt()
        runBlocking { userStorage.setServerId(0) }

        var result = false
        vm.switchServer(ServerEntity(id = id, url = "https://new.example.com", type = 0, username = "u2", password = "p2")) {
            result = it
        }
        awaitUntil(5_000) { result }

        assertEquals(id, userStorage.currentServerId())
        assertEquals("https://new.example.com", userStorage.currentServerUrl())
        vm.viewModelScope.cancel()
    }

    @Test
    fun deleteCurrentServerClearsSession() = runBlocking {
        val id = db.serverDao().insertServer(
            ServerEntity(url = "https://a.com", type = 0, username = "u", password = "p"),
        ).toInt()
        runBlocking {
            userStorage.setServerId(id)
            userStorage.setServerUrl("https://a.com")
            userStorage.setToken("tok")
        }

        vm.deleteServer(id)
        awaitUntil(5_000) { kotlinx.coroutines.runBlocking { userStorage.currentServerId() == 0 } }

        // 会话清空 + 服务器删除
        assertEquals(0, userStorage.currentServerId())
        assertEquals("", userStorage.currentToken())
        assertNull(db.serverDao().findServerById(id))
        vm.viewModelScope.cancel()
    }

    @Test
    fun deleteOtherServerKeepsSession() = runBlocking {
        val currentId = db.serverDao().insertServer(
            ServerEntity(url = "https://cur.com", type = 0, username = "u", password = "p"),
        ).toInt()
        val otherId = db.serverDao().insertServer(
            ServerEntity(url = "https://other.com", type = 0, username = "u2", password = "p2"),
        ).toInt()
        runBlocking {
            userStorage.setServerId(currentId)
            userStorage.setToken("tok")
        }

        vm.deleteServer(otherId)
        awaitUntil(5_000) { kotlinx.coroutines.runBlocking { db.serverDao().findServerById(otherId) == null } }

        // 当前会话不受影响
        assertEquals(currentId, userStorage.currentServerId())
        assertEquals("tok", userStorage.currentToken())
        assertNull(db.serverDao().findServerById(otherId))
        vm.viewModelScope.cancel()
    }
}
