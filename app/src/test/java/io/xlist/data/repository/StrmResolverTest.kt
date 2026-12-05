package io.xlist.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.ObjectModel
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.runBlocking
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

/** StrmResolver：strm 解析、相对路径补全、同服务器 token 注入。 */
@RunWith(RobolectricTestRunner::class)
class StrmResolverTest {

    private lateinit var server: MockWebServer
    private lateinit var userStorage: UserStorage
    private lateinit var resolver: StrmResolver

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        userStorage = UserStorage(context)
        resolver = StrmResolver(userStorage, OkHttpClient())
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    @Test
    fun nonStrmReturnsRawUrlDirectly() = runBlocking {
        val obj = ObjectModel(name = "movie.mp4", rawUrl = "https://cdn.example.com/v.mp4")
        assertEquals("https://cdn.example.com/v.mp4", resolver.resolvePlayUrl(obj, "movie.mp4"))
    }

    @Test
    fun strmResolvesFirstNonCommentLine() = runBlocking {
        server.enqueue(
            MockResponse().setBody("\uFEFF# comment\r\nhttps://real.example.com/play.m3u8\r\nsecond line"),
        )
        val strmUrl = server.url("/video.strm").toString()
        val obj = ObjectModel(name = "video.strm", rawUrl = strmUrl)
        assertEquals("https://real.example.com/play.m3u8", resolver.resolvePlayUrl(obj, "video.strm"))
    }

    @Test
    fun strmEmptyContentThrows() = runBlocking {
        server.enqueue(MockResponse().setBody("# only comments\n\n"))
        val strmUrl = server.url("/empty.strm").toString()
        val obj = ObjectModel(name = "empty.strm", rawUrl = strmUrl)
        val e = runCatching { resolver.resolvePlayUrl(obj, "empty.strm") }.exceptionOrNull()
        assertTrue(e is IllegalStateException)
    }

    @Test
    fun strmEmptyRawUrlThrows() = runBlocking {
        val obj = ObjectModel(name = "x.strm", rawUrl = "")
        val e = runCatching { resolver.resolvePlayUrl(obj, "x.strm") }.exceptionOrNull()
        assertTrue(e is IllegalStateException)
    }

    @Test
    fun sameServerUrlGetsTokenHeader() = runBlocking {
        val serverUrl = server.url("/").toString().dropLast(1)
        userStorage.setServerUrl(serverUrl)
        userStorage.setToken("tok99")

        val headers = resolver.headersFor(ObjectModel(provider = "Local"), serverUrl + "/d/file.mp4")
        assertEquals("tok99", headers["Authorization"])
    }

    @Test
    fun differentServerNoTokenHeader() = runBlocking {
        val serverUrl = server.url("/").toString().dropLast(1)
        userStorage.setServerUrl(serverUrl)
        userStorage.setToken("tok99")

        val headers = resolver.headersFor(ObjectModel(provider = "Local"), "https://other.example.com/f.mp4")
        assertFalse(headers.containsKey("Authorization"))
    }

    @Test
    fun aliyunProviderGetsReferer() = runBlocking {
        val headers = resolver.headersFor(
            ObjectModel(provider = "Aliyundrive"),
            "https://r.aliyundrive.net/f.mp4",
        )
        assertEquals("https://www.aliyundrive.com/", headers["Referer"])
    }

    @Test
    fun baiduHostGetsSpecialUserAgent() = runBlocking {
        val headers = resolver.headersFor(
            ObjectModel(provider = "Local"),
            "https://d.baidupcs.com/file/f.mp4",
        )
        assertEquals("pan.baidu.com", headers["User-Agent"])
    }
}
