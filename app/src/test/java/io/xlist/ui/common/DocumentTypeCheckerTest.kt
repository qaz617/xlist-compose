package io.xlist.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文档判定：md/txt/html/代码/pdf 都必须算文档（漏一个就会被顶进视频播放器）。 */
class DocumentTypeCheckerTest {

    @Test
    fun markdownIsDocument() {
        assertTrue(DocumentTypeChecker.isDocument("readme.md"))
        assertTrue(DocumentTypeChecker.isMarkdown("readme.md"))
    }

    @Test
    fun textAndCodeAreDocuments() {
        assertTrue(DocumentTypeChecker.isDocument("notes.txt"))
        assertTrue(DocumentTypeChecker.isDocument("main.kt"))
        assertTrue(DocumentTypeChecker.isDocument("data.json"))
    }

    @Test
    fun htmlAndPdfAreDocuments() {
        assertTrue(DocumentTypeChecker.isDocument("index.html"))
        assertTrue(DocumentTypeChecker.isDocument("index.htm"))
        assertTrue(DocumentTypeChecker.isDocument("manual.pdf"))
        assertTrue(DocumentTypeChecker.isPdf("manual.pdf"))
    }

    @Test
    fun nonDocumentsStayOut() {
        assertFalse(DocumentTypeChecker.isDocument("movie.mp4"))
        assertFalse(DocumentTypeChecker.isDocument("song.mp3"))
        assertFalse(DocumentTypeChecker.isDocument("photo.jpg"))
        assertFalse(DocumentTypeChecker.isDocument("archive.zip"))
        assertFalse(DocumentTypeChecker.isDocument("noext"))
    }
}
