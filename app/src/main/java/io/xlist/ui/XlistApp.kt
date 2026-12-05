package io.xlist.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavHost
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.xlist.ui.audio.AudioPlayerRoute
import io.xlist.ui.image.ImagePreviewRoute
import io.xlist.ui.detail.DetailRoute
import io.xlist.ui.document.DocumentRoute
import io.xlist.ui.download.DownloadRoute
import io.xlist.ui.home.HomeRoute
import io.xlist.ui.player.MiniPlayerBar
import io.xlist.ui.player.VideoPlayerRoute
import io.xlist.player.PlaybackSession
import io.xlist.ui.settings.SettingsRoute

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"

    /** 目录下钻：path/name 为 URL 编码后的路径段 */
    const val DETAIL = "detail/{path}/{name}"
    fun detail(path: String, name: String) = "detail/${android.net.Uri.encode(path)}/${android.net.Uri.encode(name)}"

    /** 视频播放：path/name 同上 */
    const val VIDEO = "video/{path}/{name}"
    fun video(path: String, name: String) = "video/${android.net.Uri.encode(path)}/${android.net.Uri.encode(name)}"

    /** 音频播放：path/name 同上，objects 为同目录队列（JSON，可选） */
    const val AUDIO = "audio/{path}/{name}?objects={objects}"
    fun audio(path: String, name: String, objectsJson: String = ""): String {
        val q = if (objectsJson.isEmpty()) "" else "?objects=${android.net.Uri.encode(objectsJson)}"
        return "audio/${android.net.Uri.encode(path)}/${android.net.Uri.encode(name)}$q"
    }

    /** 图片预览：path/name 同上 */
    const val IMAGE = "image/{path}/{name}"
    fun image(path: String, name: String) = "image/${android.net.Uri.encode(path)}/${android.net.Uri.encode(name)}"

    /** 文档预览：path/name 同上 */
    const val DOCUMENT = "document/{path}/{name}"
    fun document(path: String, name: String) = "document/${android.net.Uri.encode(path)}/${android.net.Uri.encode(name)}"

    /** 下载管理 */
    const val DOWNLOADS = "downloads"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XlistApp(session: PlaybackSession) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeRoute(
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenFolder = { path, name ->
                    navController.navigate(Routes.detail(path, name))
                },
                onOpenFile = { path, name ->
                    navController.navigate(Routes.video(path, name))
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsRoute(
                onBack = { navController.popBackStack() },
                onOpenDownloads = { navController.navigate(Routes.DOWNLOADS) },
            )
        }
        composable(Routes.DETAIL) { backStackEntry ->
            val path = backStackEntry.arguments?.getString("path")?.let { android.net.Uri.decode(it) } ?: ""
            val name = backStackEntry.arguments?.getString("name")?.let { android.net.Uri.decode(it) } ?: ""
            DetailRoute(
                onBack = { navController.popBackStack() },
                onOpenFolder = { childPath, childName ->
                    navController.navigate(Routes.detail(childPath, childName))
                },
                onOpenFile = { filePath, fileName, objectsJson ->
                    when {
                        io.xlist.ui.common.FileTypeChecker.isImage(fileName) ->
                            navController.navigate(Routes.image(filePath, fileName))
                        io.xlist.ui.common.FileTypeChecker.isAudio(fileName) ->
                            navController.navigate(Routes.audio(filePath, fileName, objectsJson))
                        io.xlist.ui.common.DocumentTypeChecker.isDocument(fileName) ->
                            navController.navigate(Routes.document(filePath, fileName))
                        else ->
                            navController.navigate(Routes.video(filePath, fileName))
                    }
                },
            )
        }
        composable(
            Routes.AUDIO,
            arguments = listOf(
                androidx.navigation.navArgument("objects") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val objectsJson = backStackEntry.arguments?.getString("objects") ?: ""
            AudioPlayerRoute(
                onBack = { navController.popBackStack() },
                objectsJson = objectsJson,
            )
        }
        composable(Routes.IMAGE) { backStackEntry ->
            ImagePreviewRoute(onBack = { navController.popBackStack() })
        }
        composable(Routes.DOCUMENT) { backStackEntry ->
            DocumentRoute(onBack = { navController.popBackStack() })
        }
        composable(Routes.DOWNLOADS) {
            DownloadRoute(onBack = { navController.popBackStack() })
        }
        composable(Routes.VIDEO) { backStackEntry ->
            val path = backStackEntry.arguments?.getString("path")?.let { android.net.Uri.decode(it) } ?: ""
            val name = backStackEntry.arguments?.getString("name")?.let { android.net.Uri.decode(it) } ?: ""
            VideoPlayerRoute(onBack = { navController.popBackStack() })
        }
        }

        // mini 播放条：全局常驻，全屏音频页自身不显示（对应 Flutter 版 MiniPlayerOverlay）
        if (currentRoute != Routes.AUDIO) {
            MiniPlayerBar(
                session = session,
                onOpenPlayer = { path, name ->
                    navController.navigate(Routes.audio(path, name))
                },
                onTogglePlay = {
                    val player = session.player
                    if (player.isPlaying) player.pause() else player.play()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XlistScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    }
                },
                actions = { actions() },
            )
        },
    ) { padding ->
        content(Modifier.padding(padding).fillMaxSize())
    }
}
