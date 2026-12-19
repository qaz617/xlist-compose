package io.xlist.ui.document

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** DocumentViewModel：分支判定（md/代码/pdf/web）、文本拉取、最近浏览。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DocumentViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var repository: AListRepository
    private lateinit var strmResolver: StrmResolver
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
        runBlocking {
            userStorage.setServerId(1)
            userStorage.setServerUrl(server.url("/").toString().dropLast(1))
        }

        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(userStorage)).build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(NetworkDefaults.json.asConverterFactory("application/json".toMediaType()))
            .build()
        repository = AListRepository(retrofit.create(AListApi::class.java), userStorage)
        strmResolver = StrmResolver(userStorage, client)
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

    private fun makeVm(path: String, name: String): DocumentViewModel = DocumentViewModel(
        androidx.lifecycle.SavedStateHandle(mapOf("path" to path, "name" to name)),
        repository,
        strmResolver,
        db.recentDao(),
        userStorage,
        OkHttpClient(),
        io.xlist.data.repository.DownloadLinkBuilder(repository, userStorage),
    )

    private fun objectResponse(name: String, rawUrl: String): MockResponse =
        MockResponse().setBody(
            """{"code":200,"message":"success","data":{"name":"$name","type":4,
               "size":512,"raw_url":"$rawUrl","provider":"Local"}}""",
        )

    @Test
    fun markdownRendersNotCodeHighlight() = runBlocking {
        // md 必须走 MARKDOWN 分支（历史坑：md 同时命中 isCode，曾走代码高亮显示源码）
        val rawUrl = server.url("/raw/readme.md").toString()
        server.enqueue(objectResponse("readme.md", rawUrl))
        server.enqueue(MockResponse().setBody("# Title\n\n**bold** content"))

        val vm = makeVm("/docs/", "readme.md")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(DocumentKind.MARKDOWN, state.kind)
        assertTrue(state.text.contains("# Title"))
        vm.viewModelScope.cancel()
    }

    @Test
    fun codeFileFetchesText() = runBlocking {
        val rawUrl = server.url("/raw/main.kt").toString()
        server.enqueue(objectResponse("main.kt", rawUrl))
        server.enqueue(MockResponse().setBody("fun main() {}"))

        val vm = makeVm("/src/", "main.kt")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(DocumentKind.CODE, state.kind)
        assertEquals("fun main() {}", state.text)
        vm.viewModelScope.cancel()
    }

    @Test
    fun pdfGoesToPdfKind() = runBlocking {
        val rawUrl = server.url("/raw/doc.pdf").toString()
        server.enqueue(objectResponse("doc.pdf", rawUrl))

        val vm = makeVm("/docs/", "doc.pdf")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(DocumentKind.PDF, state.kind)
        assertEquals(rawUrl, state.rawUrl)
        // pdf 不拉文本
        assertEquals("", state.text)
        vm.viewModelScope.cancel()
    }

    @Test
    fun htmlGoesToWebKind() = runBlocking {
        val rawUrl = server.url("/raw/page.html").toString()
        server.enqueue(objectResponse("page.html", rawUrl))

        val vm = makeVm("/docs/", "page.html")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(DocumentKind.WEB, state.kind)
        assertEquals(rawUrl, state.rawUrl)
        vm.viewModelScope.cancel()
    }

    @Test
    fun addsToRecent() = runBlocking {
        val rawUrl = server.url("/raw/readme.md").toString()
        server.enqueue(objectResponse("readme.md", rawUrl))
        server.enqueue(MockResponse().setBody("content"))

        val vm = makeVm("/docs/", "readme.md")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        awaitUntil(5_000) {
            kotlinx.coroutines.runBlocking {
                db.recentDao().findRecentByServerIdAndPath(1, "/docs/", "readme.md") != null
            }
        }

        val recent = kotlinx.coroutines.runBlocking {
            db.recentDao().findRecentByServerIdAndPath(1, "/docs/", "readme.md")
        }
        assertNotNull(recent)
        vm.viewModelScope.cancel()
    }

    @Test
    fun getFailureShowsError() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":500,"message":"server error","data":null}"""))
        val vm = makeVm("/docs/", "broken.md")
        awaitUntil(5_000) { vm.uiState.value.error != null }

        assertEquals("server error", vm.uiState.value.error)
        vm.viewModelScope.cancel()
    }
}
