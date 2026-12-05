package io.xlist.ui.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.db.ServerEntity
import io.xlist.data.db.XlistDatabase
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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
        vm = SettingsViewModel(db.serverDao(), userStorage, preferencesStorage)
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
