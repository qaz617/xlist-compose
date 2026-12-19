package io.xlist.player

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局共享的音频播放器（对应 Flutter 版 AudioPlayerService 的常驻语义）。
 *
 * 播放器原先挂路由级 controller，页面 pop 即销毁 —— 「返回即停止播放」的根因。
 * 搬进单例后：返回上一页继续播、通知栏/锁屏控制持续可用、
 * 播放页退化成纯视图，mini 播放条与全屏页共享同一份状态。
 */
@Singleton
class PlaybackPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val player: Player = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus= */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        // 锁屏/后台继续播：持有 CPU 唤醒锁（需要 WAKE_LOCK 权限）
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    init {
        // 真正进入播放才拉前台服务：media3 只有「有播放内容」时才会 post 通知，
        // 提前 startForegroundService 会 5s 内没 startForeground 而崩
        // （RemoteServiceException$ForegroundServiceDidNotStartInTimeException）。
        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) startPlaybackService()
                }
            },
        )
    }

    /**
     * 起播时拉起 [PlaybackService]（MediaSessionService）：
     * 前台服务 + 媒体通知，后台/锁屏被杀的概率才降下来。
     * 只在真正播放时调用，未播放不起服务（避免常驻通知）。
     */
    fun startPlaybackService() {
        // ContextCompat 兜底：Context#startForegroundService 是 API 26+，
        // minSdk 24 直调会在 24/25 上 NoSuchMethodError
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackService::class.java),
            )
        }
    }
}
