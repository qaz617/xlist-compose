package io.xlist.ui.common

import io.xlist.ui.icons.Icons
import io.xlist.ui.icons.InsertDriveFile
import io.xlist.ui.icons.AudioFile
import io.xlist.ui.icons.Code
import io.xlist.ui.icons.Description
import io.xlist.ui.icons.Folder
import io.xlist.ui.icons.Image
import io.xlist.ui.icons.Language
import io.xlist.ui.icons.PictureAsPdf
import io.xlist.ui.icons.VideoFile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 文件类型图标映射（判定顺序：目录 → 图 → 视频 → 音频 → pdf → md/txt → html → 代码 → office → 未知）。 */
@RunWith(RobolectricTestRunner::class)
class FileIconsTest {

    @Test
    fun folder() {
        assertEquals(Icons.Filled.Folder, FileIcons.of(1, "whatever.zip"))
    }

    @Test
    fun mediaTypes() {
        assertEquals(Icons.Filled.Image, FileIcons.of(0, "a.JPG"))
        assertEquals(Icons.Filled.VideoFile, FileIcons.of(0, "a.mkv"))
        assertEquals(Icons.Filled.VideoFile, FileIcons.of(0, "a.strm"))
        assertEquals(Icons.Filled.AudioFile, FileIcons.of(0, "a.flac"))
    }

    @Test
    fun documentTypes() {
        assertEquals(Icons.Filled.PictureAsPdf, FileIcons.of(0, "a.pdf"))
        assertEquals(Icons.Filled.Description, FileIcons.of(0, "readme.md"))
        assertEquals(Icons.Filled.Description, FileIcons.of(0, "notes.txt"))
        assertEquals(Icons.Filled.Language, FileIcons.of(0, "index.html"))
        assertEquals(Icons.Filled.Code, FileIcons.of(0, "main.kt"))
        assertEquals(Icons.Filled.Description, FileIcons.of(0, "report.docx"))
    }

    @Test
    fun unknownFallsBackToFile() {
        assertEquals(Icons.AutoMirrored.Filled.InsertDriveFile, FileIcons.of(0, "a.zip"))
        assertEquals(Icons.AutoMirrored.Filled.InsertDriveFile, FileIcons.of(0, "noext"))
        assertEquals(Icons.AutoMirrored.Filled.InsertDriveFile, FileIcons.of(0, null))
    }
}
