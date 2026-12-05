package io.xlist.player

import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局播放会话状态（对应 Flutter 版 AudioPlayerService 的可观察字段）。
 *
 * mini 播放条与全屏播放页共享同一份状态；播放器实例在
 * [PlaybackPlayerManager]，这里只放 UI 需要的状态镜像。
 */
@Singleton
class PlaybackSession @Inject constructor(
    private val playerManager: PlaybackPlayerManager,
) {

    data class State(
        /** 已装载播放源（决定 mini 播放条是否显示） */
        val isActive: Boolean = false,
        val name: String = "",
        val path: String = "",
        val isPlaying: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        /** 打开全屏页的路由参数（mini 条点击时用） */
        val routePath: String = "",
        val routeName: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val player: Player get() = playerManager.player

    /** 装载播放源时调用（AudioPlayerViewModel.start 成功后） */
    fun onSourceLoaded(path: String, name: String) {
        _state.update {
            it.copy(
                isActive = true,
                name = name,
                path = path,
                routePath = path,
                routeName = name,
            )
        }
    }

    /** 播放状态镜像更新（AudioPlayerViewModel 的 listener 转发） */
    fun onPlaybackChanged(isPlaying: Boolean, positionMs: Long, durationMs: Long) {
        _state.update {
            it.copy(isPlaying = isPlaying, positionMs = positionMs, durationMs = durationMs)
        }
    }

    /** 当前播放源是否与请求一致（避免重复进入播放页时从头播放） */
    fun isSameSource(path: String, name: String): Boolean =
        _state.value.isActive && _state.value.path == path && _state.value.name == name

    /** 停止/清空（对应 Flutter 版 stop） */
    fun clear() {
        _state.update { State() }
    }
}
