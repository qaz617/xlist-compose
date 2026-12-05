package io.xlist.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.storage.UserStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

/** FileOperations：重命名/删除走 API、收藏落库（存在更新/不存在插入）。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class FileOperationsTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var fileOperations: FileOperations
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
        fileOperations = FileOperations(
            AListRepository(retrofit.create(AListApi::class.java), userStorage),
            db.favoriteDao(),
            userStorage,
        )
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        server.shutdown()
        db.close()
    }

    @Test
    fun renameCallsApiWithFullPath() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{}}"""))
        fileOperations.rename("/docs/", "old.txt", "new.txt")

        val request = server.takeRequest()
        assertEquals("/api/fs/rename", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"path\":\"/docs/old.txt\""))
        assertTrue(body.contains("\"name\":\"new.txt\""))
    }

    @Test
    fun removeCallsApiWithDirAndNames() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":{}}"""))
        fileOperations.remove("/docs/", "file.txt")

        val request = server.takeRequest()
        assertEquals("/api/fs/remove", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"dir\":\"/docs/\""))
        assertTrue(body.contains("\"names\":[\"file.txt\"]"))
    }

    @Test
    fun favoriteInsertsThenUpdates() = runBlocking {
        // 首次：插入
        fileOperations.favorite("/docs/", "a.txt", type = 4, size = 100)
        val first = db.favoriteDao().findFavoriteByServerIdAndPath(1, "/docs/", "a.txt")
        assertNotNull(first)
        assertEquals(4, first?.type)
        assertEquals(100, first?.size)

        // 二次：更新（不重复插入）
        fileOperations.favorite("/docs/", "a.txt", type = 4, size = 200)
        val all = db.favoriteDao().findFavoriteByServerId(1, 10, 0).first()
        assertEquals(1, all.size)
        assertEquals(200, all[0].size)
    }
}
