package io.xlist.ui.detail

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * DetailViewModel：SavedStateHandle 注入路径、目录密码记忆（存库+重试）、子目录列表加载。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DetailViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var preferencesStorage: PreferencesStorage
    private lateinit var repository: AListRepository
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, XlistDatabase::class.java)
            .allowMainThreadQueries().build()
        userStorage = UserStorage(context)
        preferencesStorage = PreferencesStorage(context)
        kotlinx.coroutines.runBlocking { userStorage.setServerUrl(server.url("/").toString().dropLast(1)) }

        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(userStorage)).build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(NetworkDefaults.json.asConverterFactory("application/json".toMediaType()))
            .build()
        repository = AListRepository(retrofit.create(AListApi::class.java), userStorage)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        server.shutdown()
        db.close()
    }

    private fun listResponse(vararg names: String): MockResponse {
        val content = names.joinToString(",") {
            """{"name":"$it","type":1,"size":0,"modified":"2026-01-0${it.last()}T00:00:00Z"}"""
        }
        return MockResponse().setBody(
            """{"code":200,"message":"success","data":{"content":[$content],"total":${names.size}}}""",
        )
    }

    /** 可逆假加密（Robolectric 无 AndroidKeyStore）：验证「落库为密文、读出还原」的接线 */
    private val cipher = io.xlist.data.security.FakePasswordCipher()

    private fun makeVm(path: String, name: String): DetailViewModel = DetailViewModel(
        androidx.lifecycle.SavedStateHandle(mapOf("path" to path, "name" to name)),
        repository,
        db.passwordManagerDao(),
        cipher,
        preferencesStorage,
        io.xlist.data.repository.FileOperations(repository, db.favoriteDao(), userStorage),
        io.xlist.player.AudioQueueHolder(),
    )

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
    fun loadsSubDirectoryList() = runBlocking {
        server.enqueue(listResponse("sub1", "sub2"))
        val vm = makeVm("/", "media/")
        awaitUntil(5_000) { vm.uiState.value.objects.size == 2 }

        val state = vm.uiState.first()
        assertEquals("/media/", state.fullPath)
        assertEquals(2, state.objects.size)
        // 请求路径 = path + name
        assertEquals("/api/fs/list", server.takeRequest().path)
        vm.viewModelScope.cancel()
    }

    @Test
    fun refreshKeepsListVisibleWhileLoading() = runBlocking {
        server.enqueue(listResponse("sub1", "sub2"))
        val vm = makeVm("/", "media/")
        awaitUntil(5_000) { vm.uiState.value.objects.size == 2 }

        // 刷新请求挂起（响应后补）：加载中列表不消失 —— 屏幕据此走「顶部小转圈」分支
        vm.refresh()
        awaitUntil(5_000) { vm.uiState.value.isLoading }
        assertEquals(2, vm.uiState.value.objects.size)

        server.enqueue(listResponse("sub1", "sub2")) // 挂起请求的响应
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        assertEquals(2, vm.uiState.value.objects.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun savedPasswordIsUsedOnNextVisit() = runBlocking {
        // 第一次：403
        server.enqueue(MockResponse().setBody("""{"code":403,"message":"password required","data":null}"""))
        val vm = makeVm("/", "private/")
        awaitUntil(5_000) { vm.uiState.value.passwordRequired }
        assertTrue(vm.uiState.value.passwordRequired)

        // 输入密码 → 存库 + 重试成功
        server.enqueue(listResponse("inside"))
        vm.submitPassword("secret")
        awaitUntil(5_000) { vm.uiState.value.objects.isNotEmpty() }
        assertEquals(1, vm.uiState.value.objects.size)
        vm.viewModelScope.cancel()

        // 第二次进同目录：密码从库里带出，直接成功（不再 403）
        server.enqueue(listResponse("inside"))
        val vm2 = makeVm("/", "private/")
        awaitUntil(5_000) { vm2.uiState.value.objects.isNotEmpty() }
        assertEquals(1, vm2.uiState.value.objects.size)
        assertEquals(false, vm2.uiState.value.passwordRequired)
        vm2.viewModelScope.cancel()

        // 密码已存库，且落库为密文（明文不进 Room）
        val saved = db.passwordManagerDao().findPasswordManagerByPath(0, "/private/")
        assertTrue(saved.isNotEmpty())
        assertEquals("enc:secret", saved.last().password)
    }

    @Test
    fun submitPasswordUpdatesExistingRecord() = runBlocking {
        // 预存一条旧密码
        db.passwordManagerDao().insertPasswordManager(
            io.xlist.data.db.PasswordManagerEntity(serverId = 0, path = "/x/", password = "old"),
        )
        server.enqueue(MockResponse().setBody("""{"code":403,"message":"password required","data":null}"""))
        val vm = makeVm("/", "x/")
        awaitUntil(5_000) { vm.uiState.value.passwordRequired }

        server.enqueue(listResponse("ok"))
        vm.submitPassword("new")
        awaitUntil(5_000) { vm.uiState.value.objects.isNotEmpty() }

        // 更新而非新增
        val saved = db.passwordManagerDao().findPasswordManagerByPath(0, "/x/")
        assertEquals(1, saved.size)
        assertEquals("enc:new", saved.last().password)
        vm.viewModelScope.cancel()
    }
}
