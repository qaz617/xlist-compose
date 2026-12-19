package io.xlist.ui.icons

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 本地图标集的**像素级**验证。
 *
 * [XlistIconsTest] 只保证路径数据非空；但「路径非空」不等于「画出来有东西」——
 * 复制时坐标写错（比如全在 viewport 外）、fill 颜色透明、或者 ImageVector 尺寸算错，
 * 都会得到一个「有路径但屏幕上空白」的图标。这里真渲染成位图，数不透明像素。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class XlistIconsRenderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun everyIconRendersVisiblePixels() {
        val sample = listOf(
            "Folder" to Icons.Filled.Folder,
            "Pause" to Icons.Filled.Pause,
            "VolumeUp" to Icons.AutoMirrored.Filled.VolumeUp,
            "ArrowBack" to Icons.AutoMirrored.Filled.ArrowBack,
        )

        // setContent 每次测试只能调一次，所以一次性渲染全部，按 tag 分别截图
        composeRule.setContent {
            androidx.compose.foundation.layout.Column {
                sample.forEach { (name, vector) ->
                    Icon(
                        imageVector = vector,
                        contentDescription = name,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag(name),
                    )
                }
            }
        }

        sample.forEach { (name, _) ->
            val bitmap = composeRule.onNodeWithTag(name)
                .captureToImage()
                .asAndroidBitmap()
            val opaque = countOpaque(bitmap)
            assertTrue(
                "$name: 渲染后应有不透明像素（否则是空白图标），实际 $opaque / ${bitmap.width * bitmap.height}",
                opaque > 0,
            )
        }
    }

    private fun countOpaque(bitmap: Bitmap): Int {
        var n = 0
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        pixels.forEach { if ((it ushr 24) and 0xFF > 0) n++ }
        return n
    }
}
