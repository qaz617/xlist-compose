package io.xlist.player

import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 音频后台播放服务（对应 Flutter 版 AudioPlayerService + PlayerNotificationService）。
 *
 * 全局常驻：返回上一页继续播、通知栏/锁屏控制持续可用。
 * player 由 PlaybackPlayerManager 单例持有 —— service 销毁不释放播放器，
 * 页面/通知栏/mini 条都操作同一实例。
 */
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var playerManager: PlaybackPlayerManager

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val session = MediaSession.Builder(this, playerManager.player).build()
        mediaSession = session
        // 关键：没有 MediaController 连接时，必须手动把 session 注册给通知管理器。
        // 否则 media3 不会 post 媒体通知（也就不会 startForeground），
        // startForegroundService 5s 内没 startForeground → 系统抛
        // RemoteServiceException$ForegroundServiceDidNotStartInTimeException 直接崩。
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
