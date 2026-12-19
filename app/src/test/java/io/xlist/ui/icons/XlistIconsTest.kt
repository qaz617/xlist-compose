package io.xlist.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地图标集 [Icons] 冒烟测试。
 *
 * 图标路径数据是从 androidx material-icons 源码复制的，最容易出的问题是
 * 「复制时漏了 moveTo/close，路径变成空」或「autoMirror 标志丢了」——
 * 这些在编译期完全不报错，只有真机上看才是一片空白或方向反了。
 * 这里钉住：44 个图标都能构建出非空 ImageVector、24dp 规格、镜像标志正确。
 */
class XlistIconsTest {

    /** RTL 语言（阿拉伯语/希伯来语）下需要镜像的图标 */
    private val mirroredNames = setOf(
        "ArrowBack", "InsertDriveFile",
        "VolumeDown", "VolumeMute", "VolumeOff", "VolumeUp",
    )

    private val allIcons: List<Pair<String, ImageVector>> = listOf(
        "ArrowBack" to Icons.AutoMirrored.Filled.ArrowBack,
        "InsertDriveFile" to Icons.AutoMirrored.Filled.InsertDriveFile,
        "VolumeDown" to Icons.AutoMirrored.Filled.VolumeDown,
        "VolumeMute" to Icons.AutoMirrored.Filled.VolumeMute,
        "VolumeOff" to Icons.AutoMirrored.Filled.VolumeOff,
        "VolumeUp" to Icons.AutoMirrored.Filled.VolumeUp,
        "AccountCircle" to Icons.Filled.AccountCircle,
        "Add" to Icons.Filled.Add,
        "AudioFile" to Icons.Filled.AudioFile,
        "Brightness5" to Icons.Filled.Brightness5,
        "Brightness6" to Icons.Filled.Brightness6,
        "Brightness7" to Icons.Filled.Brightness7,
        "Close" to Icons.Filled.Close,
        "Code" to Icons.Filled.Code,
        "ContentCopy" to Icons.Filled.ContentCopy,
        "Delete" to Icons.Filled.Delete,
        "Description" to Icons.Filled.Description,
        "Download" to Icons.Filled.Download,
        "DownloadDone" to Icons.Filled.DownloadDone,
        "DriveFileMove" to Icons.Filled.DriveFileMove,
        "Edit" to Icons.Filled.Edit,
        "ErrorOutline" to Icons.Filled.ErrorOutline,
        "FastForward" to Icons.Filled.FastForward,
        "FastRewind" to Icons.Filled.FastRewind,
        "Folder" to Icons.Filled.Folder,
        "Image" to Icons.Filled.Image,
        "Language" to Icons.Filled.Language,
        "Lock" to Icons.Filled.Lock,
        "LockOpen" to Icons.Filled.LockOpen,
        "MusicNote" to Icons.Filled.MusicNote,
        "Pause" to Icons.Filled.Pause,
        "PictureAsPdf" to Icons.Filled.PictureAsPdf,
        "PlayArrow" to Icons.Filled.PlayArrow,
        "Refresh" to Icons.Filled.Refresh,
        "Repeat" to Icons.Filled.Repeat,
        "RepeatOne" to Icons.Filled.RepeatOne,
        "Settings" to Icons.Filled.Settings,
        "Shuffle" to Icons.Filled.Shuffle,
        "SkipNext" to Icons.Filled.SkipNext,
        "SkipPrevious" to Icons.Filled.SkipPrevious,
        "Speed" to Icons.Filled.Speed,
        "Star" to Icons.Filled.Star,
        "Stop" to Icons.Filled.Stop,
        "VideoFile" to Icons.Filled.VideoFile,
    )

    @Test
    fun iconCountMatchesProjectUsage() {
        // 全仓 Icons.xxx.Filled.Yyy 去重后正好 44 个；增删图标时同步这里，
        // 避免「生成了但没人用」的图标白白占 dex
        assertEquals(44, allIcons.size)
        assertEquals("名字不能重复", allIcons.size, allIcons.map { it.first }.toSet().size)
    }

    @Test
    fun everyIconBuildsNonEmptyPath() {
        allIcons.forEach { (label, icon) ->
            assertTrue("$label: 应有名字", icon.name.isNotBlank())
            assertTrue("$label: 应至少有一条路径", icon.root.size > 0)
            assertTrue(
                "$label: 路径命令为空（复制时漏了 moveTo/close？）",
                countPathCommands(icon.root) > 0,
            )
        }
    }

    @Test
    fun everyIconUsesMaterialStandardSize() {
        allIcons.forEach { (label, icon) ->
            assertEquals("$label: defaultWidth 应为 24dp", 24f, icon.defaultWidth.value, 1e-4f)
            assertEquals("$label: defaultHeight 应为 24dp", 24f, icon.defaultHeight.value, 1e-4f)
            assertEquals("$label: viewportWidth 应为 24", 24f, icon.viewportWidth, 1e-4f)
            assertEquals("$label: viewportHeight 应为 24", 24f, icon.viewportHeight, 1e-4f)
        }
    }

    @Test
    fun autoMirrorFlagsMatchMaterialSpec() {
        allIcons.forEach { (label, icon) ->
            if (label in mirroredNames) {
                assertTrue("$label: 应保留 autoMirror", icon.autoMirror)
            } else {
                assertFalse("$label: 不该被镜像", icon.autoMirror)
            }
        }
    }

    @Test
    fun iconVectorsAreCachedAcrossReads() {
        // getter 里 `?: materialIcon(...).also { _x = it }` 是懒缓存：
        // 每次读都重建 ImageVector 会在列表滚动时反复分配，白白触发 GC
        assertTrue("重复读取应返回同一实例", Icons.Filled.Pause === Icons.Filled.Pause)
        assertTrue(
            "AutoMirrored 同样应缓存",
            Icons.AutoMirrored.Filled.VolumeUp === Icons.AutoMirrored.Filled.VolumeUp,
        )
    }

    /** 递归统计 VectorGroup 里所有路径的绘图命令数 */
    private fun countPathCommands(group: VectorGroup): Int {
        var total = 0
        for (i in 0 until group.size) {
            when (val node = group[i]) {
                is VectorPath -> total += node.pathData.size
                is VectorGroup -> total += countPathCommands(node)
                else -> Unit
            }
        }
        return total
    }
}
