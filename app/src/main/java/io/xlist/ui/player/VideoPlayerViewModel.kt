package io.xlist.ui.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dagger.hilt.android.lifecycle.HiltViewModel
import io.xlist.data.api.ObjectModel
import io.xlist.data.db.ProgressDao
import io.xlist.data.db.ProgressEntity
import io.xlist.data.db.RecentDao
import io.xlist.data.db.RecentEntity
import io.xlist.data.repository.AListRepository
import io.xlist.data.repository.StrmResolver
import io.xlist.data.storage.PreferencesStorage
import io.xlist.data.storage.UserStorage
import io.xlist.player.PlayerGestureSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Provider

data class VideoPlayerUiState(
    val isLoading: Boolean = true,
    val name: String = "",
    val error: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val bufferedMs: Long = 0,
    val durationMs: Long = 0,
    /** 播放列表（同目录视频，对应 Flutter 版 objects 过滤） */
    val playlist: List<ObjectModel> = emptyList(),
    val currentIndex: Int = -1,
    /** 播放页手势配置（双击模式 / 快进秒数 / 长按倍速 / 灵敏度 / 锁定豁免） */
    val gesture: PlayerGestureSettings = PlayerGestureSettings(),
)

/** 主线程读出的播放器快照（后台轮询用） */
private data class PlayerSnapshot(
    val positionMs: Long,
    val bufferedMs: Long,
    val durationMs: Long,
)

/**
 * 视频播放页（对应 Flutter 版 VideoPlayerController，Media3 ExoPlayer 实现）。
 *
 * 播放器实例由 ViewModel 持有（页面旋转/重建不重播），
 * onCleared 时释放 —— 对应 Flutter 版页面级 player 生命周期。
 */
@HiltViewModel
class VideoPlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AListRepository,
    private val strmResolver: StrmResolver,
    private val progressDao: ProgressDao,
    private val recentDao: RecentDao,
    private val userStorage: UserStorage,
    private val preferencesStorage: PreferencesStorage,
    playerProvider: Provider<Player>,
) : ViewModel() {

    private val path: String = savedStateHandle["path"] ?: ""
    private val name: String = savedStateHandle["name"] ?: ""

    private val _uiState = MutableStateFlow(VideoPlayerUiState(name = name))
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    /** 播放器实例（接口注入：真机 ExoPlayer，测试 fake —— ExoPlayer 在 Robolectric 里 prepare 后死转） */
    val player: Player = playerProvider.get()

    private var progressId: Int = 0
    private var progressJob: Job? = null
    private var currentPosMs: Long = 0

    // 注意：viewModelScope 是 Main.immediate，构造期 launch 会同步跑 start()；
    // 这里的 listener 必须在 init 之前声明，否则属性还没初始化就被 addListener（NPE）。

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _uiState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = if (playbackState == Player.STATE_READY) player.duration else it.durationMs,
                )
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _uiState.update { it.copy(error = error.errorCodeName) }
        }
    }

    init {
        viewModelScope.launch { start() }
        // 手势配置（设置页改完立即生效，无需重进播放页）
        viewModelScope.launch {
            preferencesStorage.gestureSettings.collect { gesture ->
                _uiState.update { it.copy(gesture = gesture) }
            }
        }
    }

    private suspend fun start() {
        try {
            // 1. 取对象信息（raw_url 在里面）
            val objectModel = repository.get("$path$name")
            _uiState.update { it.copy(name = objectModel.name ?: name) }

            // 2. 解析播放地址（strm → 内部地址）
            val playUrl = strmResolver.resolvePlayUrl(objectModel, objectModel.name ?: name)
            val headers = strmResolver.headersFor(objectModel, playUrl)

            // 3. 续播进度
            val serverId = userStorage.currentServerId()
            val saved = progressDao.findProgressByServerIdAndPath(serverId, path, objectModel.name ?: name)
            if (saved != null) {
                progressId = saved.id ?: 0
                currentPosMs = saved.currentPos
            } else {
                progressId = progressDao.insertProgress(
                    ProgressEntity(serverId = serverId, path = path, name = objectModel.name ?: name, currentPos = 0),
                ).toInt()
            }

            // 4. 起播（先挂监听再 open，对应 Flutter 版注释）
            player.addListener(playerListener)
            val mediaItem = MediaItem.Builder()
                .setUri(playUrl)
                .build()
            val isAutoPlay = preferencesStorage.isAutoPlay.first()
            player.setMediaItem(mediaItem)
            player.prepare()
            player.playWhenReady = isAutoPlay
            if (currentPosMs > 0) player.seekTo(currentPosMs)

            // 5. 记最近浏览
            addRecent(objectModel)

            // 6. 每 5 秒存进度（对应 Flutter 版 Timer.periodic）
            startProgressTimer()

            _uiState.update { it.copy(isLoading = false) }
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "播放失败") }
        }
    }


    /** 位置轮询（ExoPlayer 没有 position 流，用 500ms 轮询近似 Flutter 版 positionStream） */
    private var positionJob: Job? = null

    private fun startProgressTimer() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            while (true) {
                delay(5_000)
                val serverId = userStorage.currentServerId()
                progressDao.updateProgress(
                    ProgressEntity(
                        id = progressId,
                        serverId = serverId,
                        path = path,
                        name = _uiState.value.name,
                        currentPos = currentPosMs,
                    ),
                )
            }
        }
        positionJob?.cancel()
        positionJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            while (true) {
                delay(500)
                // ExoPlayer 只能在 applicationLooper（main）访问：后台线程直接读
                // 会抛 IllegalStateException: Player is accessed on the wrong thread
                val snapshot = withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    PlayerSnapshot(
                        positionMs = player.currentPosition,
                        bufferedMs = player.bufferedPosition,
                        durationMs = player.duration,
                    )
                }
                currentPosMs = snapshot.positionMs
                _uiState.update {
                    it.copy(
                        positionMs = snapshot.positionMs,
                        bufferedMs = snapshot.bufferedMs,
                        durationMs = if (snapshot.durationMs > 0) snapshot.durationMs else it.durationMs,
                    )
                }
            }
        }
    }

    private suspend fun addRecent(objectModel: ObjectModel) {
        val serverId = userStorage.currentServerId()
        val existing = recentDao.findRecentByServerIdAndPath(serverId, path, objectModel.name ?: name)
        if (existing != null) {
            recentDao.updateRecent(
                existing.copy(
                    type = objectModel.type ?: existing.type,
                    size = (objectModel.size ?: 0).toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        } else {
            recentDao.insertRecent(
                RecentEntity(
                    serverId = serverId,
                    path = path,
                    name = objectModel.name ?: name,
                    type = objectModel.type ?: 0,
                    size = (objectModel.size ?: 0).toInt(),
                    updatedAt = System.currentTimeMillis() / 1000,
                ),
            )
        }
    }

    // ============ 控制接口（UI 调用） ============

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        currentPosMs = positionMs
    }

    /** 用户选定倍速（长按临时倍速结束后恢复的基准） */
    private var userSpeed = 1f

    /** 临时倍速（长按手势用）：只改播放器，不改用户选定倍速 */
    fun applyTemporarySpeed(speed: Float) {
        player.playbackParameters = androidx.media3.common.PlaybackParameters(speed)
    }

    /** 长按结束：恢复用户选定倍速 */
    fun restoreSpeed() {
        player.playbackParameters = androidx.media3.common.PlaybackParameters(userSpeed)
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    override fun onCleared() {
        // 存最后一次进度再释放（对应 Flutter 版 onClose）
        progressJob?.cancel()
        positionJob?.cancel()
        val serverId = kotlinx.coroutines.runBlocking { userStorage.currentServerId() }
        if (progressId > 0) {
            kotlinx.coroutines.runBlocking {
                progressDao.updateProgress(
                    ProgressEntity(
                        id = progressId,
                        serverId = serverId,
                        path = path,
                        name = _uiState.value.name,
                        currentPos = currentPosMs,
                    ),
                )
            }
        }
        player.removeListener(playerListener)
        player.release()
        super.onCleared()
    }
}
