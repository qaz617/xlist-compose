package io.xlist.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.xlist.ui.XlistScaffold

@Composable
fun settingsScreen() {
    XlistScaffold(title = "设置", onBack = {}) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("设置（骨架占位）")
        }
    }
}
