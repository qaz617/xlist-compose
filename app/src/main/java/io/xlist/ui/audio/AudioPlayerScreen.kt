package io.xlist.ui.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.ArrowBack
import io.xlist.ui.icons.MusicNote
import io.xlist.ui.icons.Pause
import io.xlist.ui.icons.PlayArrow
import io.xlist.ui.icons.QueueMusic
import io.xlist.ui.icons.Repeat
import io.xlist.ui.icons.RepeatOne
import io.xlist.ui.icons.Shuffle
import io.xlist.ui.icons.SkipNext
import io.xlist.ui.icons.SkipPrevious
import io.xlist.ui.icons.Stop
import io.xlist.ui.icons.Timer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xlist.player.PlayMode
import io.xlist.ui.common.Formatters

@Composable
fun AudioPlayerRoute(
    onBack: () -> Unit,
    viewModel: AudioPlayerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    AudioPlayerScreen(
        uiState = uiState,
        onBack = onBack,
        onTogglePlay = viewModel::togglePlayPause,
        onSeek = viewModel::seekTo,
        onNextPlayMode = viewModel::nextPlayMode,
        onDismissError = viewModel::clearError,
        onPrevious = viewModel::previous,
        onNext = viewModel::next,
        onOpenQueue = { viewModel.setQueueVisible(true) },
        onCloseQueue = { viewModel.setQueueVisible(false) },
        onSelectQueueItem = { index ->
            viewModel.setQueueVisible(false)
            viewModel.changePlaylist(index)
        },
        onSetSleepTimer = viewModel::setSleepTimer,
        hasQueue = uiState.queue.size > 1,
    )
}

@Composable
fun AudioPlayerScreen(
    uiState: AudioPlayerUiState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onNextPlayMode: () -> Unit,
    onDismissError: () -> Unit,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onCloseQueue: () -> Unit = {},
    onSelectQueueItem: (Int) -> Unit = {},
    onSetSleepTimer: (Int) -> Unit = {},
    hasQueue: Boolean = false,
) {
    var showSleepTimerDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 顶栏：返回 / 标题 / 定时停止（最右上角）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "正在播放",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            SleepTimerButton(
                state = uiState.sleepTimer,
                onClick = { showSleepTimerDialog = true },
            )
        }

        Spacer(Modifier.weight(0.3f))

        // 封面占位
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(240.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(96.dp),
                )
            }
        }

        Spacer(Modifier.height(32.dp))

        // 曲名
        Text(
            text = Formatters.fileName(uiState.name),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.weight(0.7f))

        // 进度
        if (uiState.isLoading) {
            CircularProgressIndicator()
        } else {
            Slider(
                value = uiState.positionMs.toFloat(),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..(if (uiState.durationMs > 0) uiState.durationMs.toFloat() else 1f),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(uiState.positionMs), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatTime(uiState.durationMs), style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(16.dp))

        PlayerControls(
            isPlaying = uiState.isPlaying,
            playMode = uiState.playMode,
            hasQueue = hasQueue,
            onTogglePlay = onTogglePlay,
            onNextPlayMode = onNextPlayMode,
            onPrevious = onPrevious,
            onNext = onNext,
            onOpenQueue = onOpenQueue,
        )

        Spacer(Modifier.height(40.dp))
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            current = uiState.sleepTimer,
            onSelect = { onSetSleepTimer(it) },
            onDismiss = { showSleepTimerDialog = false },
        )
    }

    if (uiState.isQueueVisible) {
        AudioQueueSheet(
            queue = uiState.queue,
            currentIndex = uiState.currentIndex,
            onSelect = onSelectQueueItem,
            onDismiss = onCloseQueue,
        )
    }

    if (uiState.error != null) {
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("播放失败") },
            text = { Text(uiState.error ?: "") },
            confirmButton = { TextButton(onClick = onDismissError) { Text("知道了") } },
        )
    }
}

/**
 * 播放控制条：循环 → 上一首 → 播放/暂停 → 下一首 → 队列。
 *
 * 五个槽位等宽（每个 `weight(1f)`），播放/暂停固定在正中间 ——
 * 之前 4 个按钮各自占内容宽度、靠 Arrangement 排布，播放键被挤得偏右，
 * 整条控件看起来歪向一侧。等宽分槽后中轴严格对齐，两侧按钮增减也不会再歪。
 */
@Composable
private fun PlayerControls(
    isPlaying: Boolean,
    playMode: Int,
    hasQueue: Boolean,
    onTogglePlay: () -> Unit,
    onNextPlayMode: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 最左：播放模式（循环/单曲/顺序/随机）
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = onNextPlayMode) {
                Icon(
                    imageVector = when (playMode) {
                        PlayMode.SINGLE_LOOP -> Icons.Filled.RepeatOne
                        PlayMode.PLAY_PAUSE -> Icons.Filled.Stop
                        PlayMode.SHUFFLE -> Icons.Filled.Shuffle
                        else -> Icons.Filled.Repeat
                    },
                    contentDescription = playModeLabel(playMode),
                )
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = onPrevious, enabled = hasQueue) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "上一首")
            }
        }
        // 正中：播放/暂停（尺寸不参与 weight，保证绝对居中）
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large)
                    .clickable(onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = onNext, enabled = hasQueue) {
                Icon(Icons.Filled.SkipNext, contentDescription = "下一首")
            }
        }
        // 最右：播放队列
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = onOpenQueue) {
                Icon(Icons.Filled.QueueMusic, contentDescription = "播放队列")
            }
        }
    }
}

/** 定时停止按钮：启用时显示剩余时间（文字比图标更能一眼看出还有多久） */
@Composable
private fun SleepTimerButton(
    state: io.xlist.player.SleepTimerState,
    onClick: () -> Unit,
) {
    val label = state.label()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        if (label.isNotEmpty()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.size(2.dp))
        }
        Icon(
            imageVector = Icons.Filled.Timer,
            contentDescription = "定时停止播放",
            tint = if (state.isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .padding(12.dp)
                .size(24.dp),
        )
    }
}

private fun playModeLabel(playMode: Int): String = when (playMode) {
    PlayMode.LIST_LOOP -> "列表循环"
    PlayMode.SINGLE_LOOP -> "单曲循环"
    PlayMode.PLAY_PAUSE -> "播完暂停"
    PlayMode.SHUFFLE -> "随机播放"
    else -> "播放模式"
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
    }
}
