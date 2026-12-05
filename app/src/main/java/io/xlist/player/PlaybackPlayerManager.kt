package io.xlist.player

import android.content.Context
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
    @ApplicationContext context: Context,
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
        .build()
}
