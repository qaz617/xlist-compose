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
import io.xlist.player.SleepTimerMode
import io.xlist.player.SleepTimerState
import io.xlist.player.nextActionOnCompleted
import io.xlist.player.tick
import kotlinx.coroutines.Dispatchers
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

/** 主线程读出的播放器快照（后台轮询用） */
private data class AudioSnapshot(
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
)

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
    /** 定时停止播放（睡眠定时器） */
    val sleepTimer: SleepTimerState = SleepTimerState(),
    /** 队列面板是否展开 */
    val isQueueVisible: Boolean = false,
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
    private val audioQueueHolder: io.xlist.player.AudioQueueHolder,
) : ViewModel() {

    private val path: String = savedStateHandle["path"] ?: ""
    private val name: String = savedStateHandle["name"] ?: ""

    /**
     * 播放队列（同目录音频）：
     * 1. 路由/测试传的 objects JSON（兼容旧入口）
     * 2. 目录页写入的 [AudioQueueHolder]（正常点击路径 —— 队列不能走路由，见 holder 注释）
     */
    private val queue: List<ObjectModel> = runCatching {
        val json = savedStateHandle.get<String>("objects") ?: ""
        if (json.isEmpty()) emptyList() else
            io.xlist.data.api.NetworkDefaults.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(ObjectModel.serializer()), json,
            )
    }.getOrDefault(emptyList()).ifEmpty { audioQueueHolder.queueFor(path) }

    private val _uiState = MutableStateFlow(AudioPlayerUiState(name = name))
    val uiState: StateFlow<AudioPlayerUiState> = _uiState.asStateFlow()

    val player: Player get() = playerManager.player

    private var progressId: Int = 0
    private var currentPosMs: Long = 0
    private var progressJob: Job? = null
    private var positionJob: Job? = null

    /**
     * 定时停止的绝对截止时刻（wall clock）。
     * 用截止时刻而非「每 tick 减 500ms」：系统后台节流下 delay 会漂移，
     * 累减会让 30 分钟的定时实际跑 35 分钟。
     */
    private var sleepDeadlineMs: Long = 0

    // 注意：viewModelScope 是 Main.immediate，构造期 launch 会同步跑 start()；
    // 这里的 listener 必须在 init 之前声明，否则属性还没初始化就被 addListener（NPE）。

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

    init {
        viewModelScope.launch { start() }
    }

    private suspend fun start() {
        try {
            // 从 mini 播放条点回来（或页面重建）时同一首还在播：只接状态，不重新起播。
            // 走下面那条正常路径会重新 setMediaItem + prepare，听感上就是「暂停一下再恢复」。
            if (playbackSession.isSameSource(path, name)) {
                // 接状态失败也只影响 UI（音频还在播），不能把整个播放页顶成「播放失败」
                try {
                    bindToRunningPlayback()
                } catch (e: Exception) {
                    android.util.Log.e("AudioPlayerViewModel", "bind to running playback failed", e)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isActive = true,
                            name = playbackSession.state.value.name.ifEmpty { name },
                            queue = queue,
                        )
                    }
                }
                return
            }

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
            player.setMediaItem(
                MediaItem.Builder()
                    .setUri(playUrl)
                    // 媒体通知/锁屏要用标题，不设只有 App 名
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(objectModel.name ?: name)
                            .build(),
                    )
                    .build(),
            )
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
            android.util.Log.e("AudioPlayerViewModel", "start failed, path=$path name=$name", e)
            _uiState.update { it.copy(isLoading = false, error = e.message ?: "播放失败") }
        }
    }

    /**
     * 接上已经在播的那一首（从 mini 条返回、旋转重建）：只挂监听 + 定时器 + UI 状态，
     * 不碰 player 的 mediaItem/prepare/seek —— 那会让正在播的音频顿一下。
     */
    private suspend fun bindToRunningPlayback() {
        val session = playbackSession.state.value
        player.addListener(playerListener)

        // 进度记录只为后续 5s 落库，不重新起播
        val serverId = userStorage.currentServerId()
        val saved = progressDao.findProgressByServerIdAndPath(serverId, path, session.name)
        progressId = saved?.id ?: progressDao.insertProgress(
            ProgressEntity(serverId = serverId, path = path, name = session.name, currentPos = 0),
        ).toInt()
        // 会话镜像可能是旧值（离开页面后没人刷新），以播放器实时状态为准
        val live = withContext(Dispatchers.Main.immediate) {
            AudioSnapshot(
                positionMs = player.currentPosition,
                durationMs = player.duration,
                isPlaying = player.isPlaying,
            )
        }
        currentPosMs = if (live.positionMs > 0) live.positionMs else session.positionMs

        if (live.isPlaying) playerManager.startPlaybackService()
        startTimers()

        val index = queue.indexOfFirst { it.name == session.name }
        _uiState.update {
            it.copy(
                isLoading = false,
                isActive = true,
                name = session.name,
                isPlaying = live.isPlaying,
                positionMs = currentPosMs,
                durationMs = if (live.durationMs > 0) live.durationMs else session.durationMs,
                queue = queue,
                currentIndex = if (index >= 0) index else 0,
            )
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

        // 「播完本曲就停」优先于播放模式：用户设该模式就是要它在曲末停住，
        // 若先按 LIST_LOOP 切下一首，这一首永远不会以「停下」收尾。
        if (_uiState.value.sleepTimer.mode == SleepTimerMode.END_OF_TRACK) {
            _uiState.update { it.copy(sleepTimer = SleepTimerState()) }
            player.pause()
            return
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
                // 播放器只能在 main（applicationLooper）访问，后台线程直读会抛
                // IllegalStateException: Player is accessed on the wrong thread
                val snapshot = withContext(Dispatchers.Main.immediate) {
                    AudioSnapshot(
                        positionMs = player.currentPosition,
                        durationMs = player.duration,
                        isPlaying = player.isPlaying,
                    )
                }
                currentPosMs = snapshot.positionMs
                _uiState.update { it.copy(positionMs = snapshot.positionMs) }
                playbackSession.onPlaybackChanged(
                    snapshot.isPlaying, snapshot.positionMs, snapshot.durationMs,
                )
                tickSleepTimer()
            }
        }
    }

    /**
     * 定时停止的每 tick 结算（挂在已有的 500ms 轮询上，不开新协程）。
     *
     * 到点立刻暂停而不是 stop：stop 会清空 mediaItem，用户再按播放得重新
     * 走一遍网络取流；pause 保留当前位置，唤醒后按播放即续。
     */
    private fun tickSleepTimer() {
        val timer = _uiState.value.sleepTimer
        if (timer.mode != SleepTimerMode.MINUTES) return

        val remaining = (sleepDeadlineMs - System.currentTimeMillis()).coerceAtLeast(0)
        if (remaining <= 0) {
            _uiState.update { it.copy(sleepTimer = SleepTimerState()) }
            sleepDeadlineMs = 0
            viewModelScope.launch(Dispatchers.Main.immediate) { player.pause() }
        } else {
            _uiState.update { it.copy(sleepTimer = timer.copy(remainingMs = remaining)) }
        }
    }

    /** 设定定时停止（option: 0=关闭，-1=播完本曲，正数=分钟） */
    fun setSleepTimer(option: Int) {
        val timer = SleepTimerState.fromOption(option)
        sleepDeadlineMs = if (timer.mode == SleepTimerMode.MINUTES) {
            System.currentTimeMillis() + timer.totalMs
        } else {
            0
        }
        _uiState.update { it.copy(sleepTimer = timer) }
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
                player.setMediaItem(
                    androidx.media3.common.MediaItem.Builder()
                        .setUri(playUrl)
                        .setMediaMetadata(
                            androidx.media3.common.MediaMetadata.Builder()
                                .setTitle(next.name ?: "")
                                .build(),
                        )
                        .build(),
                )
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

    /** 队列面板显隐 */
    fun setQueueVisible(visible: Boolean) {
        _uiState.update { it.copy(isQueueVisible = visible) }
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
