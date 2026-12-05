package io.xlist.ui.audio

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
import io.xlist.player.CompletedAction
import io.xlist.player.PlayMode
import io.xlist.player.PlaybackPlayerManager
import io.xlist.player.PlaybackSession
import io.xlist.player.nextActionOnCompleted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AudioPlayerUiState(
    val isLoading: Boolean = true,
    val name: String = "",
    val error: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 播放队列（同目录音频） */
    val queue: List<ObjectModel> = emptyList(),
    val currentIndex: Int = -1,
    val playMode: Int = PlayMode.LIST_LOOP,
    /** 已装载播放源（决定 mini 播放条是否显示） */
    val isActive: Boolean = false,
)

/**
 * 音频播放（对应 Flutter 版 AudioPlayerService，但状态由 ViewModel 流出）。
 *
 * 播放器是 PlaybackPlayerManager 单例 —— 返回上一页继续播；
 * 本 ViewModel 只在音频页存活期间做状态桥接与落库。
 */
@HiltViewModel
class AudioPlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AListRepository,
    private val strmResolver: StrmResolver,
    private val progressDao: ProgressDao,
    private val recentDao: RecentDao,
    private val userStorage: UserStorage,
    private val preferencesStorage: PreferencesStorage,
    private val playerManager: PlaybackPlayerManager,
    private val playbackSession: PlaybackSession,
) : ViewModel() {

    private val path: String = savedStateHandle["path"] ?: ""
    private val name: String = savedStateHandle["name"] ?: ""

    /** 播放队列（同目录音频，JSON 传入 —— 对应 Flutter 版 objects 参数） */
    private val queue: List<ObjectModel> = runCatching {
        val json = savedStateHandle.get<String>("objects") ?: ""
        if (json.isEmpty()) emptyList() else
            io.xlist.data.api.NetworkDefaults.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(ObjectModel.serializer()), json,
            )
    }.getOrDefault(emptyList())

    private val _uiState = MutableStateFlow(AudioPlayerUiState(name = name))
    val uiState: StateFlow<AudioPlayerUiState> = _uiState.asStateFlow()

    val player: Player get() = playerManager.player

    private var progressId: Int = 0
    private var currentPosMs: Long = 0
    private var progressJob: Job? = null
    private var positionJob: Job? = null

    init {
        viewModelScope.launch { start() }
    }

    private suspend fun start() {
        try {
            val objectModel = repository.get("$path$name")
            _uiState.update { it.copy(name = objectModel.name ?: name) }

            val playUrl = strmResolver.resolvePlayUrl(objectModel, objectModel.name ?: name)

            // 续播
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

            // 起播
            player.addListener(playerListener)
            player.setMediaItem(MediaItem.fromUri(playUrl))
            player.prepare()
            player.playWhenReady = true
            if (currentPosMs > 0) player.seekTo(currentPosMs)

            addRecent(objectModel)
            startTimers()

            // 通知全局会话（mini 播放条出现）
            playbackSession.onSourceLoaded(path, objectModel.name ?: name)

            // 队列定位（对应 Flutter 版 objects.indexWhere）
            val index = queue.indexOfFirst { it.name == (objectModel.name ?: name) }
            _uiState.update {
                it.copy(
                    isLoading = false, isActive = true,
                    queue = queue, currentIndex = if (index >= 0) index else 0,
                )
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "播放失败") }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            playbackSession.onPlaybackChanged(
                isPlaying, player.currentPosition, player.duration,
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _uiState.update {
                it.copy(
                    durationMs = if (playbackState == Player.STATE_READY) player.duration else it.durationMs,
                )
            }
            // 播完（STATE_ENDED）：按播放模式决策（对应 _onCompleted）
            if (playbackState == Player.STATE_ENDED) {
                onCompleted()
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _uiState.update { it.copy(error = error.errorCodeName) }
        }
    }

    private fun onCompleted() {
        currentPosMs = 0
        // 进度重置落库
        viewModelScope.launch {
            progressDao.updateProgress(
                ProgressEntity(
                    id = progressId,
                    serverId = userStorage.currentServerId(),
                    path = path,
                    name = _uiState.value.name,
                    currentPos = 0,
                ),
            )
        }

        when (val action = nextActionOnCompleted(
            currentIndex = _uiState.value.currentIndex,
            queueLength = maxOf(_uiState.value.queue.size, 1),
            playMode = _uiState.value.playMode,
        )) {
            is CompletedAction.Replay -> {
                player.seekTo(0)
                player.play()
            }
            is CompletedAction.Stop -> Unit // 播完暂停：停住，不切歌
            is CompletedAction.SwitchTo -> changePlaylist(action.index, allowSameIndex = true)
        }
    }

    private fun startTimers() {
        // 轮询挂 Default：挂 Main（测试 TestDispatcher）时 delay 被虚拟时钟无限推进
        progressJob?.cancel()
        progressJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(5_000)
                progressDao.updateProgress(
                    ProgressEntity(
                        id = progressId,
                        serverId = userStorage.currentServerId(),
                        path = path,
                        name = _uiState.value.name,
                        currentPos = currentPosMs,
                    ),
                )
            }
        }
        positionJob?.cancel()
        positionJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(500)
                currentPosMs = player.currentPosition
                _uiState.update { it.copy(positionMs = player.currentPosition) }
                playbackSession.onPlaybackChanged(
                    player.isPlaying, player.currentPosition, player.duration,
                )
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

    /**
     * 切换播放列表文件（对应 Flutter 版 changePlaylist）。
     * [allowSameIndex] 播完自动切歌时，随机模式可能抽到当前这首。
     */
    fun changePlaylist(index: Int, allowSameIndex: Boolean = false) {
        val state = _uiState.value
        if (index < 0 || index >= state.queue.size) return
        if (index == state.currentIndex && !allowSameIndex) return

        viewModelScope.launch {
            try {
                val next = state.queue[index]
                val objectModel = repository.get("$path${next.name ?: ""}")

                // 进度：新文件查旧进度（每首独立续播）
                val serverId = userStorage.currentServerId()
                val saved = progressDao.findProgressByServerIdAndPath(serverId, path, next.name ?: "")
                if (saved != null) {
                    progressId = saved.id ?: 0
                    currentPosMs = saved.currentPos
                } else {
                    progressId = progressDao.insertProgress(
                        ProgressEntity(serverId = serverId, path = path, name = next.name ?: "", currentPos = 0),
                    ).toInt()
                }

                // 起播
                val playUrl = strmResolver.resolvePlayUrl(objectModel, next.name ?: "")
                player.setMediaItem(androidx.media3.common.MediaItem.fromUri(playUrl))
                player.prepare()
                player.playWhenReady = true
                if (currentPosMs > 0) player.seekTo(currentPosMs)

                _uiState.update {
                    it.copy(name = next.name ?: "", currentIndex = index, positionMs = currentPosMs)
                }
                playbackSession.onSourceLoaded(path, next.name ?: "")
                addRecent(objectModel)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "切歌失败") }
            }
        }
    }

    /** 上一首/下一首（对应 Flutter 版 previous/next：随机模式抽随机下标） */
    fun previous() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val index = if (state.playMode == io.xlist.player.PlayMode.SHUFFLE) {
            state.queue.indices.random()
        } else {
            if (state.currentIndex <= 0) state.queue.size - 1 else state.currentIndex - 1
        }
        changePlaylist(index)
    }

    fun next() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val index = if (state.playMode == io.xlist.player.PlayMode.SHUFFLE) {
            state.queue.indices.random()
        } else {
            if (state.currentIndex >= state.queue.size - 1) 0 else state.currentIndex + 1
        }
        changePlaylist(index)
    }

    // ============ 控制接口 ============

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        currentPosMs = positionMs
    }

    /** 切换播放模式（列表循环 → 单集循环 → 播完暂停 → 随机） */
    fun nextPlayMode() {
        val newMode = if (_uiState.value.playMode == PlayMode.SHUFFLE) {
            PlayMode.LIST_LOOP
        } else {
            _uiState.value.playMode + 1
        }
        _uiState.update { it.copy(playMode = newMode) }
        viewModelScope.launch { preferencesStorage.setPlayMode(newMode) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    override fun onCleared() {
        progressJob?.cancel()
        positionJob?.cancel()
        // 存最后一次进度（player 不释放 —— 全局常驻）
        if (progressId > 0) {
            val serverId = kotlinx.coroutines.runBlocking { userStorage.currentServerId() }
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
        super.onCleared()
    }
}
