package io.xlist.data.repository

import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * API 层验证：AList 响应壳解包、错误码抛 AListException、
 * 请求体字段名（snake_case）与 Flutter 版逐字一致。
 *
 * 不带 AuthInterceptor / UserStorage（login 的 token 落库逻辑在 DataModule 集成层验证），
 * 这里只测 Retrofit 接口 + 解包。
 */
class AListApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: AListApi

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(
                NetworkDefaults.json.asConverterFactory("application/json".toMediaType()),
            )
            .build()
        api = retrofit.create(AListApi::class.java)
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun <T> unwrap(response: retrofit2.Response<io.xlist.data.api.AListResponse<T>>): T {
        val body = response.body() ?: throw AListException(-1, "empty body")
        val data = body.data
        if (body.code != 200 || data == null) {
            throw AListException(body.code, body.message ?: "请求失败")
        }
        return data
    }

    @Test
    fun listUnwrapsDataAndKeepsSnakeCaseFields() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"code":200,"message":"success","data":{
                  "content":[{"name":"a.mp4","type":2,"is_dir":false,"size":1024,
                              "modified":"2026-01-01T00:00:00Z","sign":"s","raw_url":"https://r/1",
                              "thumb":"","readme":"","provider":"Local","related":null}],
                  "total":1,"readme":null,"write":true,"provider":"Local"}}
                """.trimIndent(),
            ),
        )
        val result = unwrap(api.fsList(io.xlist.data.api.FsListRequest(path = "/media")))
        assertEquals(1, result.content?.size)
        assertEquals("a.mp4", result.content!![0].name)
        assertEquals(false, result.content!![0].isDir)
        assertEquals(1024L, result.content!![0].size)
        assertEquals("https://r/1", result.content!![0].rawUrl)

        val recorded = server.takeRequest()
        assertEquals("/api/fs/list", recorded.path)
        val body = recorded.body.readUtf8()
        println("REQ BODY: $body")
        assertTrue(body.contains("\"per_page\""))
        assertTrue(body.contains("\"path\":\"/media\""))
    }

    @Test
    fun non200CodeThrowsAListException() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"code":403,"message":"wrong password","data":null}"""),
        )
        val e = runCatching { unwrap(api.fsGet(io.xlist.data.api.FsGetRequest(path = "/private"))) }
            .exceptionOrNull()
        assertTrue("expect AListException but got $e", e is AListException)
        assertEquals(403, (e as AListException).code)
        assertEquals("wrong password", e.message)
    }

    @Test
    fun searchParsesContent() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"code":200,"message":"success","data":{
                  "content":[{"name":"hit","parent":"/p","is_dir":true,"type":1,"size":0}],
                  "total":1}}
                """.trimIndent(),
            ),
        )
        val result = unwrap(
            api.fsSearch(io.xlist.data.api.FsSearchRequest("hit", 1, 20, "/", "")),
        )
        assertEquals(1, result.content?.size)
        assertEquals(true, result.content!![0].isDir)
        assertEquals("/p", result.content!![0].parent)
    }

    @Test
    fun loginRequestShape() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"code":200,"message":"success","data":{"token":"tok123"}}"""),
        )
        val data = unwrap(api.login(io.xlist.data.api.LoginRequest("user", "pass")))
        assertEquals("tok123", data.token)
        val recorded = server.takeRequest()
        assertEquals("/api/auth/login", recorded.path)
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("\"username\":\"user\""))
        assertTrue(body.contains("\"password\":\"pass\""))
    }

    @Test
    fun removeSendsDirAndNames() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"code":200,"message":"success","data":{}}"""),
        )
        unwrap(
            api.fsRemove(io.xlist.data.api.FsRemoveRequest("/dir", listOf("a.txt"))),
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"dir\":\"/dir\""))
        assertTrue(body.contains("\"names\":[\"a.txt\"]"))
    }

    @Test
    fun meParsesUserModel() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"code":200,"message":"success","data":{"id":2,"username":"admin",
                 "password":"","base_path":"/","role":2,"permission":255,
                 "sso_id":"","disabled":false}}
                """.trimIndent(),
            ),
        )
        val user = unwrap(api.me())
        assertEquals(2, user.id)
        assertEquals("admin", user.username)
        assertEquals("/", user.basePath)
        assertEquals(255, user.permission)
        assertEquals(false, user.disabled)
    }
}
