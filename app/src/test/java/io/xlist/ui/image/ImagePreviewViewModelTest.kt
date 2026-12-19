package io.xlist.ui.image

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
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

/** ImagePreviewViewModel：/d 直链构造（sign/编码）、115 走 raw_url、最近浏览。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ImagePreviewViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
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

    private fun makeVm(path: String, name: String): ImagePreviewViewModel = ImagePreviewViewModel(
        androidx.lifecycle.SavedStateHandle(mapOf("path" to path, "name" to name)),
        repository,
        db.recentDao(),
        userStorage,
        io.xlist.data.repository.DownloadLinkBuilder(repository, userStorage),
    )

    @Test
    fun buildsDownloadLinkWithSign() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"pic 1.jpg","type":5,
                   "size":2048,"raw_url":"${server.url("/raw/pic.jpg")}","sign":"abc123","provider":"Local"}}""",
            ),
        ) // fs/get（load() 先调）
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"id":1,"username":"admin","base_path":"/"}}""",
            ),
        ) // me（downloadLink 里调）
        val vm = makeVm("/photos/", "pic 1.jpg")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(1, state.imageUrls.size)
        // 直链 = serverUrl + /d + 逐段编码路径 + sign（空格编码成 %20）
        val expected = server.url("/").toString().dropLast(1) + "/d/photos/pic%201.jpg?sign=abc123"
        assertEquals(expected, state.imageUrls[0])
        vm.viewModelScope.cancel()
    }

    @Test
    fun cloud115UsesRawUrl() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"pic.jpg","type":5,
                   "size":2048,"raw_url":"https://115.example.com/direct/pic.jpg","sign":"","provider":"115 Cloud"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"id":1,"username":"admin","base_path":"/"}}""",
            ),
        )
        val vm = makeVm("/photos/", "pic.jpg")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        // 115：不走 /d 直链，直接用 raw_url
        assertEquals("https://115.example.com/direct/pic.jpg", state.imageUrls[0])
        vm.viewModelScope.cancel()
    }

    @Test
    fun addsToRecent() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"pic.jpg","type":5,
                   "size":2048,"raw_url":"${server.url("/raw/pic.jpg")}","sign":"","provider":"Local"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"id":1,"username":"admin","base_path":"/"}}""",
            ),
        )
        val vm = makeVm("/photos/", "pic.jpg")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        awaitUntil(5_000) {
            kotlinx.coroutines.runBlocking {
                db.recentDao().findRecentByServerIdAndPath(1, "/photos/", "pic.jpg") != null
            }
        }

        val recent = kotlinx.coroutines.runBlocking {
            db.recentDao().findRecentByServerIdAndPath(1, "/photos/", "pic.jpg")
        }
        assertNotNull(recent)
        assertEquals(5, recent?.type)
        vm.viewModelScope.cancel()
    }

    @Test
    fun getFailureShowsError() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":500,"message":"server error","data":null}"""))
        val vm = makeVm("/photos/", "broken.jpg")
        awaitUntil(5_000) { vm.uiState.value.error != null }

        assertEquals("server error", vm.uiState.value.error)
        vm.viewModelScope.cancel()
    }
}
