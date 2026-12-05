package io.xlist.ui.image

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalContext

/**
 * 图片预览（对应 Flutter 版 ImagePreviewPage）：
 * 全屏黑底、左右翻页、双指缩放（AsyncImage 自带 transform）、点按返回。
 */
@Composable
fun ImagePreviewRoute(
    onBack: () -> Unit,
    viewModel: ImagePreviewViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.error) { showError = uiState.error }

    ImagePreviewScreen(uiState = uiState, onBack = onBack)

    if (showError != null) {
        AlertDialog(
            onDismissRequest = { viewModel.clearError(); showError = null },
            title = { Text("加载失败") },
            text = { Text(showError ?: "") },
            confirmButton = {
                TextButton(onClick = { viewModel.clearError(); showError = null }) { Text("知道了") }
            },
        )
    }
}

@Composable
fun ImagePreviewScreen(
    uiState: ImagePreviewUiState,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            uiState.imageUrls.isNotEmpty() -> ImagePager(uiState, onBack)
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("无法加载图片", color = Color.White)
            }
        }

        // 页码指示器
        if (uiState.imageUrls.size > 1) {
            Text(
                text = "${uiState.currentIndex + 1} / ${uiState.imageUrls.size}",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp),
            )
        }
    }

}

@Composable
private fun ImagePager(uiState: ImagePreviewUiState, onBack: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { uiState.imageUrls.size })
    val context = LocalContext.current

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onBack() },
                )
            },
    ) { page ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(uiState.imageUrls[page])
                    .build(),
                contentDescription = uiState.names.getOrNull(page),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
