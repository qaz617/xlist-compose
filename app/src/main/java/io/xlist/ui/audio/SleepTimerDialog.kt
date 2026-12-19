package io.xlist.ui.audio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.xlist.player.SleepTimerMode
import io.xlist.player.SleepTimerState

/**
 * 定时停止播放选择器。
 *
 * 选项用「15/30/60/90 分钟 + 播完本曲 + 关闭」而不是自由输入：
 * 睡前场景几乎只会用到这几个值，滚轮/输入框反而多一层操作。
 */
@Composable
fun SleepTimerDialog(
    current: SleepTimerState,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    // 当前模式的选中值：MINUTES 反推分钟数，END_OF_TRACK 用 -1，OFF 用 0
    val selectedOption = when (current.mode) {
        SleepTimerMode.OFF -> 0
        SleepTimerMode.END_OF_TRACK -> SleepTimerState.END_OF_TRACK
        SleepTimerMode.MINUTES -> (current.totalMs / 60_000L).toInt()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("定时停止播放") },
        text = {
            Column {
                Text(
                    text = if (current.isActive && current.mode == SleepTimerMode.MINUTES) {
                        "剩余 ${current.label()}"
                    } else if (current.mode == SleepTimerMode.END_OF_TRACK) {
                        "当前曲目播完后停止"
                    } else {
                        "到点后自动暂停，可继续播放"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                HorizontalDivider()

                TimerOption(
                    label = "关闭",
                    selected = selectedOption == 0,
                    onClick = { onSelect(0) },
                )
                SleepTimerState.PRESET_MINUTES.forEach { minutes ->
                    TimerOption(
                        label = "$minutes 分钟",
                        selected = selectedOption == minutes,
                        onClick = { onSelect(minutes) },
                    )
                }
                TimerOption(
                    label = "播完当前曲目",
                    selected = selectedOption == SleepTimerState.END_OF_TRACK,
                    onClick = { onSelect(SleepTimerState.END_OF_TRACK) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

@Composable
private fun TimerOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}
