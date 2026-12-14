package com.aichat.local.util

import com.aichat.local.ai.RichMediaParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileDownloadManagerTest {

    @Test
    fun detectKind_routesImagesVideosAndFilesCorrectly() {
        assertEquals(DownloadedKind.IMAGE, FileDownloadManager.detectKind("image/png", "bin", null))
        assertEquals(DownloadedKind.IMAGE, FileDownloadManager.detectKind("application/octet-stream", "webp", null))
        assertEquals(DownloadedKind.VIDEO, FileDownloadManager.detectKind("video/mp4", "bin", null))
        assertEquals(DownloadedKind.VIDEO, FileDownloadManager.detectKind("", "mov", null))
        assertEquals(DownloadedKind.FILE, FileDownloadManager.detectKind("application/pdf", "pdf", null))
    }

    @Test
    fun sanitizeFileName_blocksPathTraversalAndBadChars() {
        assertEquals("_etc_passwd", FileDownloadManager.sanitizeFileName("../etc/passwd"))
        assertEquals("report_2026_.pdf", FileDownloadManager.sanitizeFileName("report:2026?.pdf"))
    }

    @Test
    fun resolveDisplayName_prefersExplicitThenHeaderThenUrl() {
        assertEquals(
            "我的报告.pdf",
            FileDownloadManager.resolveDisplayName(
                "https://example.com/a/b",
                "我的报告",
                "",
                "application/pdf"
            )
        )
        assertEquals(
            "demo.mp4",
            FileDownloadManager.resolveDisplayName(
                "https://example.com/dl?id=1",
                null,
                "attachment; filename=\"demo.mp4\"",
                "video/mp4"
            )
        )
        assertEquals(
            "photo.jpg",
            FileDownloadManager.resolveDisplayName(
                "https://cdn.example.com/path/photo.jpg?w=800",
                null,
                "",
                "image/jpeg"
            )
        )
    }

    @Test
    fun isTextPreviewable_identifiesCommonTextAndCodeFiles() {
        assertTrue(FileDownloadManager.isTextPreviewable("notes.md"))
        assertTrue(FileDownloadManager.isTextPreviewable("data.json"))
        assertTrue(FileDownloadManager.isTextPreviewable("Main.kt"))
        assertFalse(FileDownloadManager.isTextPreviewable("archive.zip"))
        assertFalse(FileDownloadManager.isTextPreviewable("movie.mp4"))
    }

    @Test
    fun richMediaParser_extractsVideoFileAndTextFileTags() {
        val raw = """
            给你找了视频和资料：
            [VIDEO:https://cdn.example.com/clip.mp4|演示视频.mp4]
            [FILE:https://cdn.example.com/guide.pdf|攻略.pdf]
            [FILE_TEXT:清单.md|# 旅行清单
            - 护照
            - 充电器]
        """.trimIndent()

        val (t1, videos) = RichMediaParser.extractVideoTags(raw)
        assertEquals(1, videos.size)
        assertEquals("https://cdn.example.com/clip.mp4", videos[0].url)
        assertEquals("演示视频.mp4", videos[0].preferredName)

        val (t2, textFiles) = RichMediaParser.extractTextFileTags(t1)
        assertEquals(1, textFiles.size)
        assertEquals("清单.md", textFiles[0].fileName)
        assertTrue(textFiles[0].content.contains("护照"))

        val (t3, files) = RichMediaParser.extractFileTags(t2)
        assertEquals(1, files.size)
        assertEquals("https://cdn.example.com/guide.pdf", files[0].url)
        assertEquals("攻略.pdf", files[0].preferredName)
        assertEquals("给你找了视频和资料：", t3)
    }
}
