package io.xlist.ui

import android.content.Context
import androidx.navigation.NavController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 路由字符串匹配（不渲染 UI，只验证 Navigation 能否解析我们拼出来的 route）。
 *
 * 只覆盖小 route：Robolectric（SDK 36）不复现真机上的超长 route 匹配失败 ——
 * 长度上限的实测结论见 [io.xlist.player.AudioQueueHolder] 注释（别把大对象放进路由）。
 */
@RunWith(RobolectricTestRunner::class)
class RoutesNavTest {

    private fun controller(): NavController {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val nav = NavController(ctx)
        nav.navigatorProvider.addNavigator(ComposeNavigator())
        nav.graph = nav.createGraph(startDestination = Routes.HOME) {
            composable(Routes.HOME) {}
            composable(Routes.DETAIL) {}
            composable(Routes.VIDEO) {}
            composable(Routes.AUDIO) {}
            composable(Routes.IMAGE) {}
            composable(Routes.DOCUMENT) {}
        }
        return nav
    }

    @Test
    fun fileDispatchRoutesByType() {
        // 文档族：md/txt/pdf/html/代码都必须落 document（md 曾被误分去视频播放器）
        listOf("readme.md", "notes.txt", "manual.pdf", "index.html", "main.kt").forEach { name ->
            val nav = controller()
            nav.navigate(Routes.file("/docs/", name))
            assertEquals("$name 应进文档预览", Routes.DOCUMENT, nav.currentDestination?.route)
        }
        // 媒体族各回各家
        val video = controller()
        video.navigate(Routes.file("/v/", "movie.mp4"))
        assertEquals(Routes.VIDEO, video.currentDestination?.route)
        val audio = controller()
        audio.navigate(Routes.file("/a/", "song.mp3"))
        assertEquals(Routes.AUDIO, audio.currentDestination?.route)
        val image = controller()
        image.navigate(Routes.file("/i/", "photo.jpg"))
        assertEquals(Routes.IMAGE, image.currentDestination?.route)
    }

    @Test
    fun topLevelFolderRoute() {
        val nav = controller()
        nav.navigate(Routes.detail("/", "音乐"))
        assertEquals(Routes.DETAIL, nav.currentDestination?.route)
    }

    @Test
    fun nestedFolderRouteKeepsSlashInPathSegment() {
        val nav = controller()
        nav.navigate(Routes.detail("/网抑云音乐/", "陈升"))
        assertEquals(Routes.DETAIL, nav.currentDestination?.route)
        // 路径段里的 / 必须靠 Uri.encode 撑住，解密后原样还原
        assertEquals(
            "/网抑云音乐/",
            android.net.Uri.decode(nav.currentBackStackEntry?.arguments?.getString("path")),
        )
    }

    @Test
    fun audioRoute() {
        val nav = controller()
        nav.navigate(Routes.audio("/网抑云音乐/", "09 陳昇 1996_10 ELLE特別專輯 Track 9 最後一迴燈.mp3"))
        assertEquals(Routes.AUDIO, nav.currentDestination?.route)
    }
}
