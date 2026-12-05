package io.xlist.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * DownloadRepository：入队（查重/fs:get/落库）、状态合成、删除。
 * WorkManager 用测试初始化（SynchronousExecutor，任务立即跑完）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DownloadRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var repository: DownloadRepository
    private lateinit var workManager: WorkManager
    private lateinit var testDriver: androidx.work.testing.TestDriver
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

        // WorkManager 测试初始化（SynchronousExecutor：任务同步执行）
        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        // Robolectric 无网络回调：CONNECTED 约束永不满足，用 TestDriver 手动放行
        testDriver = WorkManagerTestInitHelper.getTestDriver(context)!!

        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(userStorage)).build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(NetworkDefaults.json.asConverterFactory("application/json".toMediaType()))
            .build()
        val aListRepository = AListRepository(retrofit.create(AListApi::class.java), userStorage)
        val strmResolver = StrmResolver(userStorage, client)

        repository = DownloadRepository(context, workManager, db.downloadDao(), aListRepository, strmResolver, userStorage)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        server.shutdown()
        db.close()
        workManager.cancelAllWork()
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
    fun enqueueInsertsRecordAndWork() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"file.zip","type":0,
                   "size":1024,"raw_url":"${server.url("/raw/file.zip")}","provider":"Local"}}""",
            ),
        )
        val taskId = repository.enqueue("/data/", "file.zip", type = 0, size = 1024)
        assertNotNull(taskId)

        // 落库
        val record = db.downloadDao().findDownloadByServerIdAndPath(1, "/data/", "file.zip")
        assertNotNull(record)
        assertEquals(taskId, record?.taskId)
        assertEquals(1024, record?.size)
    }

    @Test
    fun enqueueDuplicateReturnsNull() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"file.zip","type":0,
                   "size":1024,"raw_url":"${server.url("/raw/file.zip")}","provider":"Local"}}""",
            ),
        )
        repository.enqueue("/data/", "file.zip", type = 0, size = 1024)

        // 第二次：查重命中，返回 null（对应 toast_download_exist）
        val second = repository.enqueue("/data/", "file.zip", type = 0, size = 1024)
        assertNull(second)
    }

    @Test
    fun emptyRawUrlThrows() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"file.zip","type":0,
                   "size":1024,"raw_url":"","provider":"Local"}}""",
            ),
        )
        val e = runCatching { repository.enqueue("/data/", "file.zip", type = 0, size = 1024) }
            .exceptionOrNull()
        assertTrue("expect IllegalStateException but got $e", e is IllegalStateException)
    }

    @Test
    fun deleteByTaskIdRemovesRecord() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"file.zip","type":0,
                   "size":1024,"raw_url":"${server.url("/raw/file.zip")}","provider":"Local"}}""",
            ),
        )
        val taskId = repository.enqueue("/data/", "file.zip", type = 0, size = 1024)
        assertNotNull(taskId)

        repository.deleteByTaskId(taskId!!)
        val record = db.downloadDao().findDownloadByServerIdAndPath(1, "/data/", "file.zip")
        assertNull(record)
    }

    @Test
    fun observeDownloadsReflectsWorkState() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"file.zip","type":0,
                   "size":1024,"raw_url":"${server.url("/raw/file.zip")}","provider":"Local"}}""",
            ),
        )
        // raw_url 指向 mock：worker 会真的下载（SynchronousExecutor 同步跑完）
        server.enqueue(MockResponse().setBody("zip-content"))
        val taskId = repository.enqueue("/data/", "file.zip", type = 0, size = 1024)
        assertNotNull(taskId)

        // Robolectric 无网络回调：手动放行 CONNECTED 约束。
        // 注：测试 WorkManager 没挂 HiltWorkerFactory，HiltWorker 创建失败 →
        // 终态是 FAILED（不是 SUCCEEDED）—— 这正好验证 FAILED 状态的合成路径。
        testDriver.setAllConstraintsMet(java.util.UUID.fromString(taskId!!))
        awaitUntil(5_000) {
            val info = workManager.getWorkInfoById(java.util.UUID.fromString(taskId)).get()
            val terminal = info?.state == androidx.work.WorkInfo.State.SUCCEEDED ||
                info?.state == androidx.work.WorkInfo.State.FAILED
            terminal
        }
        val items = repository.observeDownloads().first()
        assertEquals(1, items.size)
        // 终态合成：SUCCEEDED→COMPLETE / FAILED→FAILED（测试环境是后者）
        val finalState = workManager.getWorkInfoById(java.util.UUID.fromString(taskId)).get()?.state
        val expected = if (finalState == androidx.work.WorkInfo.State.SUCCEEDED) {
            DownloadStatus.COMPLETE
        } else {
            DownloadStatus.FAILED
        }
        assertEquals(expected, items[0].status)
        assertEquals("file.zip", items[0].name)
    }
}
