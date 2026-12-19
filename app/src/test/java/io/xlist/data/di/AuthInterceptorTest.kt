package io.xlist.data.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * AuthInterceptor 的 URL 重写范围：
 * 占位 baseUrl（host=localhost）的 API 请求 → 重写到当前 serverUrl；
 * rawUrl 直链（/d、CDN 外链）→ 原样直达，不能被改坏。
 */
@RunWith(RobolectricTestRunner::class)
class AuthInterceptorTest {

    private lateinit var server: MockWebServer
    private lateinit var userStorage: UserStorage

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        userStorage = UserStorage(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun client(): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(AuthInterceptor(userStorage)).build()

    @Test
    fun rawUrlIsNotRewritten() = runBlocking {
        // serverUrl 指向不可达地址：若外链被重写，请求会打去那边而失败
        userStorage.setServerUrl("http://10.99.99.99:1")
        userStorage.setToken("tok")
        server.enqueue(MockResponse().setBody("file-content"))

        val resp = client().newCall(
            Request.Builder().url(server.url("/d/cf.txt?sign=1").toString()).build(),
        ).execute()

        assertEquals(200, resp.code)
        assertEquals("file-content", resp.body?.string())
        assertEquals("/d/cf.txt?sign=1", server.takeRequest().path) // 原样直达
    }

    @Test
    fun placeholderRequestIsRewrittenToServerUrl() = runBlocking {
        userStorage.setServerUrl(server.url("/").toString().dropLast(1))
        userStorage.setToken("tok")
        server.enqueue(MockResponse().setBody("ok"))

        // Retrofit 占位 baseUrl 的相对路径请求（host=localhost）→ 重写到 serverUrl
        val resp = client().newCall(
            Request.Builder().url("http://localhost/api/fs/list?path=/").build(),
        ).execute()

        assertEquals(200, resp.code)
        assertEquals("/api/fs/list?path=/", server.takeRequest().path)
    }
}
