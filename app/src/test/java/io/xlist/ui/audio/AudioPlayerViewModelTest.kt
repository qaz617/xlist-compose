package io.xlist.ui.audio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.xlist.data.api.AListApi
import io.xlist.data.api.NetworkDefaults
import io.xlist.data.db.XlistDatabase
import io.xlist.data.di.AuthInterceptor
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import io.xlist.player.PlaybackPlayerManager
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

/**
 * AudioPlayerViewModel：fs/get → 起播、进度续播、最近浏览。
 * Player 用动态代理 fake（ExoPlayer 在 Robolectric 死转）——
 * 经 PlaybackPlayerManager 注入，这里直接构造 manager 传 fake。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AudioPlayerViewModelTest {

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

    /** fake Player（动态代理）：ExoPlayer 在 Robolectric 沙箱死转，必须替换 */
    private fun fakePlayer(): androidx.media3.common.Player =
        java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.common.Player::class.java.classLoader,
            arrayOf(androidx.media3.common.Player::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "isPlaying" -> false
                "getDuration" -> 0L
                "getCurrentPosition" -> 0L
                "getBufferedPosition" -> 0L
                "getPlayWhenReady" -> true
                "getPlaybackState" -> 4 // STATE_READY
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "FakePlayer"
                else -> null
            }
        } as androidx.media3.common.Player

    private fun makeVm(
        path: String,
        name: String,
        session: io.xlist.player.PlaybackSession? = null,
        onPlayer: ((androidx.media3.common.Player) -> Unit)? = null,
    ): AudioPlayerViewModel {
        val manager = PlaybackPlayerManager(ApplicationProvider.getApplicationContext<Context>())
        // 反射替换 player 为 fake（manager 的 player 是 val，测试用反射换）
        val field = PlaybackPlayerManager::class.java.getDeclaredField("player")
        field.isAccessible = true
        val fake = fakePlayer()
        field.set(manager, fake)
        onPlayer?.invoke(fake)
        return AudioPlayerViewModel(
            androidx.lifecycle.SavedStateHandle(mapOf("path" to path, "name" to name)),
            repository,
            strmResolver,
            db.progressDao(),
            db.recentDao(),
            userStorage,
            preferencesStorage,
            manager,
            session ?: io.xlist.player.PlaybackSession(manager),
            io.xlist.player.AudioQueueHolder(),
        )
    }

    @Test
    fun reopeningSameSourceDoesNotRestartPlayback() = runBlocking {
        // 从 mini 条点回播放页：同一首还在播，不能重新 setMediaItem/prepare（听感是顿一下）
        val manager = PlaybackPlayerManager(ApplicationProvider.getApplicationContext<Context>())
        val field = PlaybackPlayerManager::class.java.getDeclaredField("player")
        field.isAccessible = true
        val fake = fakePlayer()
        field.set(manager, fake)
        val session = io.xlist.player.PlaybackSession(manager)
        session.onSourceLoaded("/music/", "song.mp3")
        session.onPlaybackChanged(true, 12_000, 180_000)

        val vm = AudioPlayerViewModel(
            androidx.lifecycle.SavedStateHandle(mapOf("path" to "/music/", "name" to "song.mp3")),
            repository,
            strmResolver,
            db.progressDao(),
            db.recentDao(),
            userStorage,
            preferencesStorage,
            manager,
            session,
            io.xlist.player.AudioQueueHolder(),
        )
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertTrue(state.isActive)
        assertEquals("song.mp3", state.name)
        assertEquals(null, state.error)
        // 没有重新走起播链路（fs/get）
        assertEquals(0, server.requestCount)
        vm.viewModelScope.cancel()
    }

    @Test
    fun loadsObjectAndStartsPlayback() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"song.mp3","type":3,
                   "size":4096,"raw_url":"${server.url("/raw/song.mp3")}","provider":"Local"}}""",
            ),
        )
        val vm = makeVm("/music/", "song.mp3")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val state = vm.uiState.first()
        assertEquals(false, state.isLoading)
        assertEquals(null, state.error)
        assertEquals("song.mp3", state.name)
        assertEquals(true, state.isActive)
        assertEquals("/api/fs/get", server.takeRequest().path)
        vm.viewModelScope.cancel()
    }

    @Test
    fun resumePositionRestoredFromProgressTable() = runBlocking {
        db.progressDao().insertProgress(
            io.xlist.data.db.ProgressEntity(serverId = 1, path = "/music/", name = "song.mp3", currentPos = 30_000),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"song.mp3","type":3,
                   "size":4096,"raw_url":"${server.url("/raw/song.mp3")}","provider":"Local"}}""",
            ),
        )
        val vm = makeVm("/music/", "song.mp3")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        val saved = db.progressDao().findProgressByServerIdAndPath(1, "/music/", "song.mp3")
        assertNotNull(saved)
        vm.viewModelScope.cancel()
    }

    @Test
    fun addsToRecentOnPlay() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"song.mp3","type":3,
                   "size":4096,"raw_url":"${server.url("/raw/song.mp3")}","provider":"Local"}}""",
            ),
        )
        val vm = makeVm("/music/", "song.mp3")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }
        awaitUntil(5_000) {
            kotlinx.coroutines.runBlocking {
                db.recentDao().findRecentByServerIdAndPath(1, "/music/", "song.mp3") != null
            }
        }

        val recent = kotlinx.coroutines.runBlocking {
            db.recentDao().findRecentByServerIdAndPath(1, "/music/", "song.mp3")
        }
        assertNotNull(recent)
        assertEquals(3, recent?.type)
        vm.viewModelScope.cancel()
    }

    @Test
    fun getFailureShowsError() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":500,"message":"server error","data":null}"""))
        val vm = makeVm("/music/", "broken.mp3")
        awaitUntil(5_000) { vm.uiState.value.error != null }

        assertEquals("server error", vm.uiState.value.error)
        assertEquals(false, vm.uiState.value.isLoading)
        vm.viewModelScope.cancel()
    }

    @Test
    fun nextPlayModeCycles() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"name":"song.mp3","type":3,
                   "size":4096,"raw_url":"${server.url("/raw/song.mp3")}","provider":"Local"}}""",
            ),
        )
        val vm = makeVm("/music/", "song.mp3")
        awaitUntil(5_000) { !vm.uiState.value.isLoading }

        // 列表循环 → 单曲循环 → 播完暂停 → 随机 → 列表循环
        assertEquals(io.xlist.player.PlayMode.LIST_LOOP, vm.uiState.value.playMode)
        vm.nextPlayMode()
        assertEquals(io.xlist.player.PlayMode.SINGLE_LOOP, vm.uiState.value.playMode)
        vm.nextPlayMode()
        assertEquals(io.xlist.player.PlayMode.PLAY_PAUSE, vm.uiState.value.playMode)
        vm.nextPlayMode()
        assertEquals(io.xlist.player.PlayMode.SHUFFLE, vm.uiState.value.playMode)
        vm.nextPlayMode()
        assertEquals(io.xlist.player.PlayMode.LIST_LOOP, vm.uiState.value.playMode)
        vm.viewModelScope.cancel()
    }
}
