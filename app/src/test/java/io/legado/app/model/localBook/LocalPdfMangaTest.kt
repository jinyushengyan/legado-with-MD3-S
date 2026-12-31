package io.legado.app.model.localBook

import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import io.legado.app.help.book.isLocalManga
import io.legado.app.help.book.isLocalPdfManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalPdfMangaTest {

    @Test
    fun `render size keeps aspect ratio within max long side`() {
        // A4 595x842 点，等比放到最长边 2400
        assertEquals(1696 to 2400, LocalPdfManga.renderSize(595, 842))
        assertEquals(2400 to 1696, LocalPdfManga.renderSize(842, 595))
        assertEquals(2400 to 2400, LocalPdfManga.renderSize(500, 500))
        // 极小或异常页尺寸至少保证 1x1
        assertEquals(1 to 1, LocalPdfManga.renderSize(0, 0))
        assertEquals(1 to 2400, LocalPdfManga.renderSize(1, 3000))
        // 自定义上限
        assertEquals(1000 to 1414, LocalPdfManga.renderSize(842, 1191, maxLongSide = 1414))
    }

    @Test
    fun `pdf only counts as local manga when its type is image`() {
        val pdfImage = Book(
            type = BookType.local or BookType.image,
            bookUrl = "/books/a.pdf",
            originName = "a.pdf",
        )
        assertTrue(pdfImage.isLocalPdfManga)
        assertTrue(pdfImage.isLocalManga)
        assertFalse(pdfImage.copy(type = BookType.local or BookType.text).isLocalPdfManga)
        assertFalse(pdfImage.copy(type = BookType.text).isLocalPdfManga)
        assertFalse(pdfImage.copy(originName = "a.epub").isLocalPdfManga)
        assertFalse(pdfImage.copy(originName = "a.mobi").isLocalPdfManga)
    }

    @Test
    fun `pdf page cache is complete only when every page file is non-empty`() {
        val dir = Files.createTempDirectory("pdf-cache-test").toFile()
        try {
            assertFalse(LocalPdfManga.isComplete(dir, 2))
            File(dir, LocalPdfManga.pageFileName(1)).writeBytes(byteArrayOf(1))
            File(dir, LocalPdfManga.pageFileName(2)).writeBytes(byteArrayOf(2))
            assertTrue(LocalPdfManga.isComplete(dir, 2))
            assertFalse(LocalPdfManga.isComplete(dir, 3))
            File(dir, LocalPdfManga.pageFileName(2)).writeBytes(ByteArray(0))
            assertFalse(LocalPdfManga.isComplete(dir, 2))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `evict removes only the target book cache and clearAll empties pdf cache`() {
        val cacheRoot = Files.createTempDirectory("pdf-cache-evict").toFile()
        try {
            val urlA = "content://x/a.pdf"
            val urlB = "content://x/b.pdf"
            val prefixA = LocalPdfManga.bookCachePrefix(urlA)
            val prefixB = LocalPdfManga.bookCachePrefix(urlB)
            val parent = File(cacheRoot, "pdf-cache")
            val dirA = File(parent, "$prefixA-oldstamp").apply { mkdirs() }
            File(dirA, "0001.jpg").writeBytes(byteArrayOf(1))
            // 同一本书旧指纹的残留与中断临时目录也应一起清掉
            File(parent, "$prefixA-tmp").apply { mkdirs() }
            val dirB = File(parent, "$prefixB-keep").apply { mkdirs() }
            File(dirB, "0001.jpg").writeBytes(byteArrayOf(1))

            assertFalse(LocalPdfManga.evict(cacheRoot, "content://x/unknown.pdf"))
            assertTrue(LocalPdfManga.evict(cacheRoot, urlA))
            assertFalse(dirA.exists())
            assertFalse(File(parent, "$prefixA-tmp").exists())
            assertTrue(dirB.exists())
            assertTrue(File(dirB, "0001.jpg").isFile)

            assertTrue(LocalPdfManga.clearAll(cacheRoot))
            assertFalse(parent.exists())
        } finally {
            cacheRoot.deleteRecursively()
        }
    }

    @Test
    fun `pdf page cache key changes with file stamp but stays stable otherwise`() {
        val url = "content://com.android.externalstorage.documents/document/primary%3ABooks%2Fa.pdf"
        val key = LocalPdfManga.cacheKey(url, "100:200")
        assertEquals(key, LocalPdfManga.cacheKey(url, "100:200"))
        assertNotEquals(key, LocalPdfManga.cacheKey(url, "100:201"))
        assertNotEquals(key, LocalPdfManga.cacheKey("content://x/b.pdf", "100:200"))
        assertTrue(key.startsWith(LocalPdfManga.bookCachePrefix(url) + "-"))
        assertEquals("0001.jpg", LocalPdfManga.pageFileName(1))
        assertEquals("0148.jpg", LocalPdfManga.pageFileName(148))
    }
}
