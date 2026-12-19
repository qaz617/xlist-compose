package io.xlist.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 添加/编辑服务器对话框（对应 Flutter 版 AddServerBottomSheet，简化为 AlertDialog）。
 *
 * 逻辑：填了用户名/密码 → 登录测试（含 2FA 402 二次输入）；
 * 只填 URL → 匿名测试（GET /api/me）。测试通过才允许保存。
 * 编辑场景传 [title] 与 [initialUrl]/[initialUsername]/[initialPassword] 预填。
 */
@Composable
fun AddServerDialog(
    isTesting: Boolean,
    testResult: String?,
    onTest: (url: String, username: String, password: String, otp: String?) -> Unit,
    onSave: (url: String, username: String, password: String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "添加服务器",
    initialUrl: String = "",
    initialUsername: String = "",
    initialPassword: String = "",
) {
    var url by remember { mutableStateOf(initialUrl) }
    var username by remember { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf(initialPassword) }
    var otp by remember { mutableStateOf("") }
    var showOtp by remember { mutableStateOf(false) }
    var tested by remember { mutableStateOf(false) }

    fun normalizedUrl(): String {
        var u = url.trim()
        while (u.endsWith("/")) u = u.dropLast(1)
        return u
    }

    fun validUrl(): Boolean {
        val u = normalizedUrl()
        return u.startsWith("http://") || u.startsWith("https://")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; tested = false },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://your-alist.com") },
                    singleLine = true,
                    isError = url.isNotEmpty() && !validUrl(),
                    supportingText = if (url.isNotEmpty() && !validUrl()) {
                        { Text("必须以 http:// 或 https:// 开头") }
                    } else null,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; tested = false },
                    label = { Text("用户名（留空为匿名）") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; tested = false },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (showOtp) {
                    OutlinedTextField(
                        value = otp,
                        onValueChange = { otp = it },
                        label = { Text("两步验证码") },
                        singleLine = true,
                    )
                }
                if (testResult != null) {
                    Text(
                        text = testResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tested) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                    )
                }
                if (isTesting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CircularProgressIndicator(Modifier.width(18.dp).height(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("测试中…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(
                    onClick = {
                        showOtp = false
                        onTest(normalizedUrl(), username.trim(), password, null)
                        tested = true
                    },
                    enabled = validUrl() && !isTesting,
                ) { Text("测试") }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = {
                        if (showOtp && otp.isNotBlank()) {
                            onTest(normalizedUrl(), username.trim(), password, otp)
                        } else {
                            onSave(normalizedUrl(), username.trim(), password)
                        }
                    },
                    enabled = validUrl() && !isTesting,
                ) { Text("保存") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
