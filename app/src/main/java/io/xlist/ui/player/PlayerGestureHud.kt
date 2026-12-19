package io.xlist.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.VolumeDown
import io.xlist.ui.icons.VolumeMute
import io.xlist.ui.icons.VolumeOff
import io.xlist.ui.icons.VolumeUp
import io.xlist.ui.icons.Brightness5
import io.xlist.ui.icons.Brightness6
import io.xlist.ui.icons.Brightness7
import io.xlist.ui.icons.FastForward
import io.xlist.ui.icons.FastRewind
import io.xlist.ui.icons.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.xlist.ui.common.Formatters
import kotlin.math.roundToInt

private val HudBackground = Color.Black.copy(alpha = 0.55f)
private val VolumeFill = Color(0xFF4FC3F7)
private val BrightnessFill = Color(0xFFFFB74D)

/**
 * 音量 / 亮度手势指示器（对齐 xiaomiao-player 的 PlayerGestureIndicator）：
 * 圆角半透明胶囊 + 档位图标 + 垂直胶囊进度条（底部向上填充）+ 百分比文字。
 */
@Composable
fun GestureIndicatorHud(hud: GestureHud, modifier: Modifier = Modifier) {
    val isVolume = hud.kind == GestureHudKind.VOLUME
    val fillColor = if (isVolume) VolumeFill else BrightnessFill
    val icon: ImageVector = when (hud.kind) {
        GestureHudKind.VOLUME -> when {
            hud.progress <= 0f -> Icons.AutoMirrored.Filled.VolumeOff
            hud.progress <= 0.33f -> Icons.AutoMirrored.Filled.VolumeMute
            hud.progress <= 0.66f -> Icons.AutoMirrored.Filled.VolumeDown
            else -> Icons.AutoMirrored.Filled.VolumeUp
        }
        GestureHudKind.BRIGHTNESS -> when {
            hud.progress <= 0.33f -> Icons.Filled.Brightness5
            hud.progress <= 0.66f -> Icons.Filled.Brightness6
            else -> Icons.Filled.Brightness7
        }
        else -> Icons.Filled.Speed
    }
    val progress by animateFloatAsState(
        targetValue = hud.progress.coerceIn(0f, 1f),
        animationSpec = tween(180),
        label = "gestureHudProgress",
    )

    Column(
        modifier = modifier
            .background(HudBackground, RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Crossfade(targetState = icon, label = "gestureHudIcon") { current ->
            Icon(current, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(90.dp)
                .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(progress)
                    .background(fillColor, RoundedCornerShape(4.dp)),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = hud.text.substringAfter(' '),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** 快进 / 快退反馈（双击与滑动共用） */
@Composable
fun SeekHud(hud: GestureHud, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(HudBackground, RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (hud.kind == GestureHudKind.SEEK_FORWARD) {
                Icons.Filled.FastForward
            } else {
                Icons.Filled.FastRewind
            },
            contentDescription = null,
            tint = Color.White,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = hud.text,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/**
 * 水平滑动 seek 预览浮层（对齐 xiaomiao-player 的 PlayerSwipeSeekOverlay）：
 * 大号目标时间 + 带符号偏移（快进蓝色 / 快退橙色），松手淡出。
 */
@Composable
fun SwipeSeekOverlay(preview: SwipeSeekPreview, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = preview.visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(150)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .background(HudBackground, RoundedCornerShape(16.dp))
                .padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = Formatters.duration(preview.targetMs),
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = Formatters.signedDuration(preview.deltaMs),
                color = if (preview.deltaMs >= 0L) VolumeFill else Color(0xFFFF8A65),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * 长按倍速指示器（顶部居中）：速度胶囊 + 动态调速时的倍速条
 * （全部档位一排，当前档位高亮）。
 */
@Composable
fun SpeedIndicator(
    speed: Float,
    visible: Boolean,
    showBar: Boolean,
    modifier: Modifier = Modifier,
) {
    val presets = PlayerGestureMath.dynamicSpeedPresets()
    AnimatedVisibility(visible = visible, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier
                    .background(HudBackground, RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Speed,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "正在 ${formatSpeed(speed)} 倍速播放",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (showBar) {
                Row(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .background(HudBackground, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    presets.forEach { preset ->
                        val selected = kotlin.math.abs(preset - speed) < 0.01f
                        Text(
                            text = formatSpeed(preset),
                            color = if (selected) Color.Black else Color.White.copy(alpha = 0.75f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .background(
                                    if (selected) Color(0xFF64B5F6) else Color.Transparent,
                                    RoundedCornerShape(50),
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 倍速文案：整数不带小数（2x），半档保留一位（1.5x） */
private fun formatSpeed(speed: Float): String {
    val rounded = (speed * 10).roundToInt() / 10f
    return if (rounded % 1f == 0f) {
        "${rounded.toInt()}x"
    } else {
        String.format(java.util.Locale.US, "%.1fx", rounded)
    }
}
