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
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** AddServer 流：匿名测试 / 登录测试 / 402 → needOtp。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AddServerTest {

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
        kotlinx.coroutines.runBlocking { userStorage.setServerId(0) }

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

    private val cipher = io.xlist.data.security.FakePasswordCipher()

    private fun makeVm(): HomeViewModel =
        HomeViewModel(repository, db.serverDao(), userStorage, preferencesStorage, cipher)

    @Test
    fun guestTestPassesWhenMeSucceeds() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"id":0,"username":"guest"}}"""))
        val vm = makeVm()
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.testServer(server.url("/").toString().dropLast(1), "", "", null)
        awaitUntil(5_000) { vm.addServerState.value.testResult != null }

        val state = vm.addServerState.first()
        assertTrue(state.testPassed)
        assertEquals("匿名访问可用", state.testResult)
        vm.viewModelScope.cancel()
    }

    @Test
    fun loginTestPassesAndSavesToken() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"token":"tok1"}}"""))
        val vm = makeVm()
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.testServer(server.url("/").toString().dropLast(1), "admin", "pw", null)
        awaitUntil(5_000) { vm.addServerState.value.testResult != null }

        val state = vm.addServerState.first()
        assertTrue(state.testPassed)
        assertEquals("登录成功", state.testResult)
        assertEquals("tok1", userStorage.currentToken())
        vm.viewModelScope.cancel()
    }

    @Test
    fun twoFactorSetsNeedOtp() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":402,"message":"need 2fa","data":null}"""))
        val vm = makeVm()
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.testServer(server.url("/").toString().dropLast(1), "admin", "pw", null)
        awaitUntil(5_000) { vm.addServerState.value.testResult != null }

        val state = vm.addServerState.first()
        assertTrue(state.needOtp)
        assertFalse(state.testPassed)
        assertEquals("需要两步验证码", state.testResult)
        vm.viewModelScope.cancel()
    }

    @Test
    fun otpRetrySucceeds() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":402,"message":"need 2fa","data":null}"""))
        val vm = makeVm()
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        vm.testServer(server.url("/").toString().dropLast(1), "admin", "pw", null)
        awaitUntil(5_000) { vm.addServerState.value.needOtp }

        // 带 otp 重试 → 成功
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{"token":"tok2"}}"""))
        vm.testServer(server.url("/").toString().dropLast(1), "admin", "pw", "123456")
        awaitUntil(5_000) { vm.addServerState.value.testPassed }

        assertTrue(vm.addServerState.value.testPassed)
        assertEquals("tok2", userStorage.currentToken())
        // 第二次请求体带 otp_code
        server.takeRequest() // 第一次 402
        val retryBody = server.takeRequest().body.readUtf8()
        assertTrue(retryBody.contains("\"otp_code\":\"123456\""))
        vm.viewModelScope.cancel()
    }

    @Test
    fun badCredentialsShowError() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":401,"message":"wrong password","data":null}"""))
        val vm = makeVm()
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.testServer(server.url("/").toString().dropLast(1), "admin", "bad", null)
        awaitUntil(5_000) { vm.addServerState.value.testResult != null }

        val state = vm.addServerState.first()
        assertFalse(state.testPassed)
        assertEquals("wrong password", state.testResult)
        vm.viewModelScope.cancel()
    }
}
