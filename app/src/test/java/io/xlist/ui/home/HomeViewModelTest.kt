package io.xlist.ui.home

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
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * HomeViewModel 全链路（Robolectric + 内存 Room + MockWebServer + 真 DataStore）：
 * bootstrap（找服务器→验 token→拉列表）、403 密码流、排序重排。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {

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

        // DataStore 进程级共享：清掉前面测试类的偏好残留（sortType 影响列表顺序断言）
        runBlocking {
            preferencesStorage.setSortType(0) // 时间降序
            preferencesStorage.setLayoutType(1) // 列表
        }

        // 真 AuthInterceptor（动态 baseUrl + token），指向 MockWebServer
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(userStorage)).build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(NetworkDefaults.json.asConverterFactory("application/json".toMediaType()))
            .build()
        repository = AListRepository(retrofit.create(AListApi::class.java), userStorage)
    }


    /** 泵 scheduler 直到条件满足（网络回调异步 resume，单次 advanceUntilIdle 不够）。 */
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

    @After
    fun teardown() {
        Dispatchers.resetMain()
        server.shutdown()
        db.close()
    }

    private val cipher = io.xlist.data.security.FakePasswordCipher()

    private fun listResponse(vararg names: String): MockResponse {
        val content = names.joinToString(",") {
            """{"name":"$it","type":1,"size":0,"modified":"2026-01-0${it.last()}T00:00:00Z"}"""
        }
        return MockResponse().setBody(
            """{"code":200,"message":"success","data":{"content":[$content],"total":${names.size}}}""",
        )
    }

    private suspend fun insertServer(): Int {
        val id = db.serverDao().insertServer(
            io.xlist.data.db.ServerEntity(
                url = server.url("/").toString().dropLast(1),
                type = 0, username = "u", password = "p",
            ),
        ).toInt()
        userStorage.setServerId(id)
        return id
    }

    @Test
    fun bootstrapLoadsListAndSavesServerUrl() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":1,"username":"u"}}""")) // me
        server.enqueue(listResponse("a", "b", "c")) // fs/list
        insertServer()

        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { vm.uiState.value.objects.size == 3 }

        val state = vm.uiState.first()
        assertEquals(3, state.objects.size)
        // timeDesc：modified 2026-01-0c > 0b > 0a（字母序即时间序），c 排最前
        assertEquals("c", state.objects[0].name)
        assertNull(state.error)
        assertEquals(server.url("/").toString().dropLast(1), userStorage.currentServerUrl())
        vm.viewModelScope.cancel() // 常驻 collect 永不完成，显式收掉避免 UncompletedCoroutinesError
    }

    @Test
    fun tokenExpiredReLoginThenList() = runBlocking {
        // me 401 → login → list
        server.enqueue(MockResponse().setBody("""{"code":401,"message":"unauthorized","data":null}"""))
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"token":"tok"}}"""))
        server.enqueue(listResponse("x"))
        insertServer()

        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { vm.uiState.value.objects.size == 1 }

        val state = vm.uiState.first()
        assertEquals(1, state.objects.size)
        assertEquals("tok", userStorage.currentToken())
        vm.viewModelScope.cancel()
    }

    @Test
    fun forbiddenRootSetsPasswordRequired() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":1}}"""))
        server.enqueue(MockResponse().setBody("""{"code":403,"message":"password required","data":null}"""))
        insertServer()

        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { vm.uiState.value.passwordRequired }

        val state = vm.uiState.first()
        assertTrue(state.passwordRequired)
        assertTrue(state.objects.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun submitPasswordRetriesWithPassword() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":1}}"""))
        server.enqueue(MockResponse().setBody("""{"code":403,"message":"password required","data":null}"""))
        insertServer()
        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { vm.uiState.value.passwordRequired }
        assertTrue(vm.uiState.value.passwordRequired)

        // 输入密码后重试成功
        server.enqueue(listResponse("secret"))
        vm.submitPassword("1234")
        awaitUntil(5_000) { vm.uiState.value.objects.isNotEmpty() }

        val state = vm.uiState.first()
        assertEquals(1, state.objects.size)
        assertEquals(false, state.passwordRequired)
        // 重试请求体里带上了密码
        val bodies = mutableListOf<String>()
        repeat(3) { bodies.add(server.takeRequest().body.readUtf8()) }
        assertTrue(bodies.any { it.contains("\"password\":\"1234\"") })
        vm.viewModelScope.cancel()
    }

    @Test
    fun refreshKeepsListVisibleWhileLoading() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":1,"username":"u"}}""")) // me
        server.enqueue(listResponse("a", "b")) // fs/list
        insertServer()
        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { vm.uiState.value.objects.size == 2 }

        // 刷新请求挂起（响应后补）：加载中列表不消失 —— 屏幕据此走「顶部小转圈」分支
        vm.refresh()
        awaitUntil(5_000) { vm.uiState.value.isLoading }
        assertEquals(2, vm.uiState.value.objects.size)

        server.enqueue(listResponse("a", "b")) // 挂起请求的响应
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        assertEquals(2, vm.uiState.value.objects.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun noServerShowsEmptyState() = runBlocking {
        userStorage.setServerId(0) // DataStore 进程级单例，清掉前面测试的残留
        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        val state = vm.uiState.first()
        assertEquals(0, state.serverId)
        assertEquals(false, state.isLoading)
        assertTrue(state.objects.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun addServerInsertsAndSwitches() = runBlocking {
        // DataStore 进程级残留：清掉前面测试类写的 serverId，保证 collect 首值=0
        userStorage.setServerId(0)
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":1}}"""))
        server.enqueue(listResponse("n1"))
        val vm = HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)
        awaitUntil(5_000) { !vm.uiState.value.isLoading } // bootstrap(0)：无服务器，直接空态

        vm.addServer(server.url("/").toString().dropLast(1), "u", "p")
        // addServer 链：launch → insertServer(IO) → setServerId(IO) → collect → loadServer → me/list
        // 每环 resume 都要泵；用真实 sleep + 泵组合（awaitUntil 的虚拟泵对 IO resume 不够）
        var tries = 0
        while (vm.uiState.value.objects.isEmpty() && tries < 50) {
            dispatcher.scheduler.advanceUntilIdle()
            Thread.sleep(100)
            tries++
        }

        val state = vm.uiState.first()
        assertTrue(state.serverId > 0)
        assertEquals(1, state.objects.size)
        assertNotNull(db.serverDao().findServerById(state.serverId))
        // 服务器密码落库为密文（明文不进 Room）
        assertEquals("enc:p", db.serverDao().findServerById(state.serverId)?.password)
        vm.viewModelScope.cancel()
    }
}
