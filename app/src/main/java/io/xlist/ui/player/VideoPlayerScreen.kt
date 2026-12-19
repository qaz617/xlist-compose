package io.xlist.ui.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.ArrowBack
import io.xlist.ui.icons.LockOpen
import io.xlist.ui.icons.Lock
import io.xlist.ui.icons.Pause
import io.xlist.ui.icons.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.LocalActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import io.xlist.R
import io.xlist.ui.common.Formatters
import kotlinx.coroutines.delay

@Composable
fun VideoPlayerRoute(
    onBack: () -> Unit,
    viewModel: VideoPlayerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val controller = rememberVideoGestureController(
        player = viewModel.player,
        settings = uiState.gesture,
        onTogglePlay = viewModel::togglePlayPause,
        onSeek = viewModel::seekTo,
        onTemporarySpeed = viewModel::applyTemporarySpeed,
        onRestoreSpeed = viewModel::restoreSpeed,
    )

    VideoPlayerScreen(
        uiState = uiState,
        player = viewModel.player,
        gesture = controller,
        onBack = onBack,
        onSeek = viewModel::seekTo,
        onDismissError = viewModel::clearError,
    )
}

/**
 * 构建手势会话：播放器/系统音量/窗口亮度三个副作用都经接口注入，
 * 手势数学与状态在 [PlayerGestureController] 里（可单测）。
 */
@Composable
private fun rememberVideoGestureController(
    player: androidx.media3.common.Player,
    settings: io.xlist.player.PlayerGestureSettings,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onTemporarySpeed: (Float) -> Unit,
    onRestoreSpeed: () -> Unit,
): PlayerGestureController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val latestSettings = androidx.compose.runtime.rememberUpdatedState(settings)
    // remember 块只跑一次：回调必须经 rememberUpdatedState 取最新引用
    val latestTogglePlay = androidx.compose.runtime.rememberUpdatedState(onTogglePlay)
    val latestSeek = androidx.compose.runtime.rememberUpdatedState(onSeek)
    val latestTemporarySpeed = androidx.compose.runtime.rememberUpdatedState(onTemporarySpeed)
    val latestRestoreSpeed = androidx.compose.runtime.rememberUpdatedState(onRestoreSpeed)

    return remember(player, audioManager, activity) {
        PlayerGestureController(
            settings = { latestSettings.value },
            player = object : PlayerControl {
                override val positionMs: Long get() = player.currentPosition
                override val durationMs: Long get() = player.duration.coerceAtLeast(0L)
                override fun togglePlayPause() = latestTogglePlay.value()
                override fun seekTo(positionMs: Long) = latestSeek.value(positionMs)
                override fun setSpeed(speed: Float) {
                    // 1.0x = 恢复用户倍速；其余为长按临时倍速（ViewModel 侧落 playbackParameters）
                    if (speed == 1f) latestRestoreSpeed.value() else latestTemporarySpeed.value(speed)
                }
            },
            volume = object : SystemVolumeControl {
                override fun percent(): Float {
                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    if (max <= 0) return 0f
                    return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max
                }

                override fun setPercent(percent: Float) {
                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    if (max <= 0) return
                    // 四舍五入到最近的系统档位：截断会让半格滑动「吃掉」一格，手感发涩
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        kotlin.math.round(percent.coerceIn(0f, 100f) / 100f * max).toInt(),
                        0,
                    )
                }
            },
            brightness = object : SystemBrightnessControl {
                override fun current(): Float {
                    val window = activity?.window?.attributes?.screenBrightness ?: -1f
                    // 窗口亮度 -1 = 跟随系统：读系统亮度作为手势起点（0–255 → 0–1）
                    if (window >= 0f) return window
                    val system = runCatching {
                        android.provider.Settings.System.getInt(
                            context.contentResolver,
                            android.provider.Settings.System.SCREEN_BRIGHTNESS,
                        )
                    }.getOrNull() ?: return -1f
                    return (system / 255f).coerceIn(0f, 1f)
                }

                override fun set(value: Float) {
                    val window = activity?.window ?: return
                    window.attributes = window.attributes.apply { screenBrightness = value }
                }
            },
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    uiState: VideoPlayerUiState,
    player: androidx.media3.common.Player,
    gesture: PlayerGestureController,
    onBack: () -> Unit,
    onSeek: (Long) -> Unit,
    onDismissError: () -> Unit,
) {
    // 离开播放页：亮度交还系统（-1 = 跟随系统），避免手势改的亮度泄漏到其他页面
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            window.attributes = window.attributes.apply {
                screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
    // 暂停时自动呼出控制层（播完停在结尾 / 手动暂停都要能看到播放键）
    LaunchedEffect(uiState.isPlaying) {
        if (!uiState.isPlaying) gesture.revealControls()
    }
    // 控制层自动隐藏：每次交互（controlsTick）重新计时
    LaunchedEffect(gesture.controlsTick, uiState.isPlaying, gesture.locked) {
        if (!uiState.isPlaying || gesture.locked || !gesture.controlsVisible) return@LaunchedEffect
        delay(PlayerGestureController.CONTROLS_HIDE_DELAY_MS)
        gesture.hideControls()
    }
    // 解锁按钮："锁定后呼出 → 3 秒自动收回
    LaunchedEffect(gesture.unlockTick, gesture.locked) {
        if (!gesture.locked || !gesture.unlockVisible) return@LaunchedEffect
        delay(PlayerGestureController.CONTROLS_HIDE_DELAY_MS)
        gesture.hideUnlock()
    }
    // HUD 自动隐藏：拖动中持续更新即自动续期
    LaunchedEffect(gesture.hudTick) {
        if (gesture.hud == null) return@LaunchedEffect
        delay(PlayerGestureController.HUD_HIDE_DELAY_MS)
        gesture.dismissHud()
    }
    // seek 预览淡出后清理
    LaunchedEffect(gesture.seekPreview) {
        val preview = gesture.seekPreview ?: return@LaunchedEffect
        if (preview.visible) return@LaunchedEffect
        delay(260)
        gesture.dismissSeekPreview()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // ============ 视频画面（双指缩放/平移作用在这一层）============
        AndroidView(
            factory = { ctx ->
                // TextureView 版 PlayerView：SurfaceView 的独立 surface 不吃 graphicsLayer 变换
                val view = android.view.LayoutInflater.from(ctx)
                    .inflate(R.layout.view_player_texture, null, false) as PlayerView
                view.apply {
                    view.player = player
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { view -> view.player = player },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = gesture.zoom.scale
                    scaleY = gesture.zoom.scale
                    translationX = gesture.zoom.offsetX
                    translationY = gesture.zoom.offsetY
                },
        )

        // ============ 手势层（在控制层之下：控件命中优先）============
        // 单击=显隐控制层；双击=暂停/左退右进/混合（跟随设置）；
        // 水平拖动=实时 seek；竖直拖动=左半屏亮度、右半屏音量；
        // 长按 500ms=倍速（左右滑动态调速）；双指=缩放/平移。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .playerGestureLayer(
                    PlayerGestureCallbacks(
                        isLocked = { gesture.locked },
                        onTap = { gesture.onTap() },
                        onDoubleTap = { position, viewport ->
                            gesture.onDoubleTap(position, viewport)
                            gesture.notifyInteraction()
                        },
                        onLongPressStart = { gesture.onLongPressStart() },
                        onLongPressUpdate = { down, current, width ->
                            gesture.onLongPressUpdate(down, current, width)
                        },
                        onLongPressEnd = { gesture.onLongPressEnd() },
                        onSwipeStart = { gesture.onSwipeStart() },
                        onSwipeCancel = { gesture.onSwipeCancel() },
                        onVerticalSwipe = { dy, left, height ->
                            gesture.onVerticalSwipe(dy, left, height)
                        },
                        onHorizontalSwipe = { totalDx, width ->
                            gesture.onHorizontalSwipe(totalDx, width)
                        },
                        onSwipeEnd = { gesture.onSwipeEnd() },
                        onZoomStart = { gesture.onZoomStart() },
                        onZoomUpdate = { centroid, zoom, pan, viewport ->
                            gesture.onZoomUpdate(centroid, zoom, pan, viewport)
                        },
                        onZoomEnd = { gesture.onZoomEnd() },
                    ),
                ),
        )

        // ============ 中央播放/暂停指示（纯展示：不拦截手势）============
        // 这里不能挂 clickable —— 吃掉按下会让手势层收不到事件，从画面中央起手的
        // 左右滑动 seek / 上下滑音量亮度就全失效。单击=显隐控制层、双击中央=暂停
        // 已由手势层负责，语义与源项目一致。
        AnimatedVisibility(
            visible = gesture.controlsVisible && !gesture.locked &&
                !uiState.isLoading && !uiState.isBuffering,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Icon(
                imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(72.dp),
            )
        }

        // ============ 手势 HUD（音量/亮度垂直胶囊 · 快进快退）============
        gesture.hud?.let { hud ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (hud.kind) {
                    GestureHudKind.VOLUME, GestureHudKind.BRIGHTNESS -> GestureIndicatorHud(hud)
                    GestureHudKind.SEEK_BACKWARD, GestureHudKind.SEEK_FORWARD -> SeekHud(hud)
                }
            }
        }

        // ============ 水平滑动 seek 预览 ============
        gesture.seekPreview?.let { preview ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SwipeSeekOverlay(preview)
            }
        }

        // ============ 长按倍速指示器（顶部居中）============
        SpeedIndicator(
            speed = if (gesture.longPressSpeed > 0f) gesture.longPressSpeed else uiState.gesture.longPressSpeed,
            visible = gesture.longPressSpeed > 0f,
            showBar = gesture.speedBarVisible,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp),
        )

        // ============ 加载中 ============
        if (uiState.isLoading || uiState.isBuffering) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        // ============ 顶部栏：返回 + 标题 + 锁定 ============
        AnimatedVisibility(
            visible = gesture.controlsVisible && !gesture.locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .consumePointerEvents()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Text(
                    text = uiState.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { gesture.toggleLock() }) {
                    Icon(Icons.Filled.Lock, contentDescription = "锁定", tint = Color.White)
                }
            }
        }

        // ============ 底部栏：进度条 + 时间 ============
        AnimatedVisibility(
            visible = gesture.controlsVisible && !gesture.locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.4f),
                modifier = Modifier
                    .fillMaxWidth()
                    .consumePointerEvents(),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Slider(
                        value = uiState.positionMs.toFloat()
                            .coerceIn(0f, (if (uiState.durationMs > 0) uiState.durationMs else 1L).toFloat()),
                        onValueChange = {
                            gesture.notifyInteraction()
                            onSeek(it.toLong())
                        },
                        valueRange = 0f..(if (uiState.durationMs > 0) uiState.durationMs.toFloat() else 1f),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            Formatters.duration(uiState.positionMs),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            Formatters.duration(uiState.durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // ============ 锁定态：单击呼出的解锁按钮 ============
        AnimatedVisibility(
            visible = gesture.locked && gesture.unlockVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            IconButton(onClick = { gesture.unlock() }) {
                Icon(
                    Icons.Filled.LockOpen,
                    contentDescription = "解锁",
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        // ============ 「还原画面」胶囊（已缩放时） ============
        AnimatedVisibility(
            visible = gesture.zoom.isZoomed && gesture.controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 64.dp, end = 16.dp),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.clickable { gesture.resetZoom() },
            ) {
                Text(
                    text = "还原画面",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        // ============ 错误弹窗 ============
        if (uiState.error != null) {
            AlertDialog(
                onDismissRequest = onDismissError,
                title = { Text("播放失败") },
                text = { Text(uiState.error.orEmpty()) },
                confirmButton = { TextButton(onClick = onDismissError) { Text("知道了") } },
            )
        }
    }
}
