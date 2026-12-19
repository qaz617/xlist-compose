package io.xlist.ui.audio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.api.ObjectModel
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import io.xlist.player.PlaybackPlayerManager
import io.xlist.player.PlaybackSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.viewModelScope
import kotlinx.serialization.builtins.ListSerializer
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

/** 多文件播放队列：队列装载、切歌、上一首/下一首。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AudioQueueTest {

    private lateinit var server: MockWebServer
    private lateinit var db: XlistDatabase
    private lateinit var userStorage: UserStorage
    private lateinit var preferencesStorage: PreferencesStorage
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
        preferencesStorage = PreferencesStorage(context)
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

    private fun fakePlayer(): androidx.media3.common.Player =
        java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.common.Player::class.java.classLoader,
            arrayOf(androidx.media3.common.Player::class.java),
        ) { proxy, method, _ ->
            when (method.name) {
                "isPlaying" -> false
                "getDuration" -> 0L
                "getCurrentPosition" -> 0L
                "getBufferedPosition" -> 0L
                "getPlayWhenReady" -> true
                "getPlaybackState" -> 4
                "equals" -> proxy === null
                "hashCode" -> 0
                "toString" -> "Fake"
                else -> null
            }
        } as androidx.media3.common.Player

    private fun queueJson(vararg names: String): String {
        val objects = names.map { ObjectModel(name = it, type = 3, size = 100) }
        return NetworkDefaults.json.encodeToString(
            ListSerializer(ObjectModel.serializer()), objects,
        )
    }

    private fun makeVm(
        path: String,
        name: String,
        objectsJson: String,
        holder: io.xlist.player.AudioQueueHolder = io.xlist.player.AudioQueueHolder(),
    ): AudioPlayerViewModel {
        val manager = PlaybackPlayerManager(ApplicationProvider.getApplicationContext<Context>())
        val field = PlaybackPlayerManager::class.java.getDeclaredField("player")
        field.isAccessible = true
        field.set(manager, fakePlayer())
        return AudioPlayerViewModel(
            androidx.lifecycle.SavedStateHandle(
                mapOf("path" to path, "name" to name, "objects" to objectsJson),
            ),
            repository,
            strmResolver,
            db.progressDao(),
            db.recentDao(),
            userStorage,
            preferencesStorage,
            manager,
            PlaybackSession(manager),
            holder,
        )
    }

    private fun objectResponse(name: String): MockResponse =
        MockResponse().setBody(
            """{"code":200,"message":"success","data":{"name":"$name","type":3,
               "size":100,"raw_url":"${server.url("/raw/$name")}","provider":"Local"}}""",
        )

    @Test
    fun queueFromHolderWhenRouteHasNoObjects() = runBlocking {
        // 队列不走路由（大对象会让 Navigation 匹配失败），目录页写入 holder 后播放页读取
        server.enqueue(objectResponse("b.mp3"))
        val holder = io.xlist.player.AudioQueueHolder()
        holder.set(
            "/music",
            listOf(
                ObjectModel(name = "a.mp3", type = 3, size = 100),
                ObjectModel(name = "b.mp3", type = 3, size = 100),
                ObjectModel(name = "c.mp3", type = 3, size = 100),
            ),
        )
        val vm = makeVm("/music/", "b.mp3", "", holder)
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(3, state.queue.size)
        assertEquals(1, state.currentIndex)
        vm.viewModelScope.cancel()
    }

    @Test
    fun queueLoadedWithCurrentIndex() = runBlocking {
        server.enqueue(objectResponse("b.mp3"))
        val vm = makeVm("/music/", "b.mp3", queueJson("a.mp3", "b.mp3", "c.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(3, state.queue.size)
        assertEquals(1, state.currentIndex) // b 在队列下标 1
        assertEquals("b.mp3", state.name)
        vm.viewModelScope.cancel()
    }

    @Test
    fun changePlaylistSwitchesSong() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3", "b.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        // 切到 b：fs/get + 起播
        server.enqueue(objectResponse("b.mp3"))
        vm.changePlaylist(1)
        awaitUntil(5_000) { vm.uiState.value.name == "b.mp3" }

        val state = vm.uiState.first()
        assertEquals(1, state.currentIndex)
        assertEquals("b.mp3", state.name)
        vm.viewModelScope.cancel()
    }

    @Test
    fun changePlaylistSameIndexBlocked() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3", "b.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        // 同下标且非 allowSameIndex：不切（不发新请求）
        val before = server.requestCount
        vm.changePlaylist(0)
        dispatcher.scheduler.advanceUntilIdle()
        Thread.sleep(200)
        assertEquals(before, server.requestCount) // 请求数不变
        assertEquals(0, vm.uiState.value.currentIndex)
        vm.viewModelScope.cancel()
    }

    @Test
    fun nextWrapsAndPreviousWraps() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3", "b.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        // next: a → b
        server.enqueue(objectResponse("b.mp3"))
        vm.next()
        awaitUntil(5_000) { vm.uiState.value.currentIndex == 1 }

        // next: b → 回到 a（列表循环回绕）
        server.enqueue(objectResponse("a.mp3"))
        vm.next()
        awaitUntil(5_000) { vm.uiState.value.currentIndex == 0 }

        // previous: a → 回绕到 b
        server.enqueue(objectResponse("b.mp3"))
        vm.previous()
        awaitUntil(5_000) { vm.uiState.value.currentIndex == 1 }
        vm.viewModelScope.cancel()
    }

    // ---------- 定时停止播放 ----------

    @Test
    fun sleepTimerMinutesStartsCountdown() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.setSleepTimer(30)

        val timer = vm.uiState.value.sleepTimer
        assertEquals(io.xlist.player.SleepTimerMode.MINUTES, timer.mode)
        assertEquals(30 * 60_000L, timer.totalMs)
        assertTrue("设定后应有剩余时间", timer.remainingMs > 0)
        assertTrue(timer.isActive)
        vm.viewModelScope.cancel()
    }

    @Test
    fun sleepTimerEndOfTrackDoesNotCountDown() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.setSleepTimer(io.xlist.player.SleepTimerState.END_OF_TRACK)

        val timer = vm.uiState.value.sleepTimer
        assertEquals(io.xlist.player.SleepTimerMode.END_OF_TRACK, timer.mode)
        // 关键：「播完本曲」没有倒计时，不能被判成已到点而立刻暂停
        assertFalse(timer.isDue)
        assertEquals("本曲", timer.label())
        vm.viewModelScope.cancel()
    }

    @Test
    fun sleepTimerZeroClearsIt() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.setSleepTimer(15)
        assertTrue(vm.uiState.value.sleepTimer.isActive)

        vm.setSleepTimer(0)
        assertFalse("关闭后应不再激活", vm.uiState.value.sleepTimer.isActive)
        assertEquals(io.xlist.player.SleepTimerMode.OFF, vm.uiState.value.sleepTimer.mode)
        vm.viewModelScope.cancel()
    }

    @Test
    fun sleepTimerDoesNotPauseWhileCountingDown() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        vm.setSleepTimer(15)
        // 让 500ms 轮询跑几轮：还在倒计时，不该触发暂停
        repeat(3) {
            dispatcher.scheduler.advanceUntilIdle()
            Thread.sleep(60)
        }
        assertTrue("倒计时未结束前应保持激活", vm.uiState.value.sleepTimer.isActive)
        vm.viewModelScope.cancel()
    }

    // ---------- 队列面板 ----------

    @Test
    fun queueVisibilityToggles() = runBlocking {
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3", "b.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        assertFalse("默认不展开", vm.uiState.value.isQueueVisible)
        vm.setQueueVisible(true)
        assertTrue(vm.uiState.value.isQueueVisible)
        vm.setQueueVisible(false)
        assertFalse(vm.uiState.value.isQueueVisible)
        vm.viewModelScope.cancel()
    }

    @Test
    fun selectingQueueItemByIndexSwitchesSong() = runBlocking {
        // 队列面板点击第 2 首 → changePlaylist(1)
        server.enqueue(objectResponse("a.mp3"))
        val vm = makeVm("/music/", "a.mp3", queueJson("a.mp3", "b.mp3", "c.mp3"))
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        server.enqueue(objectResponse("c.mp3"))
        vm.setQueueVisible(true)
        vm.changePlaylist(2)
        awaitUntil(5_000) { vm.uiState.value.name == "c.mp3" }

        assertEquals(2, vm.uiState.value.currentIndex)
        assertEquals("c.mp3", vm.uiState.value.name)
        vm.viewModelScope.cancel()
    }
}
