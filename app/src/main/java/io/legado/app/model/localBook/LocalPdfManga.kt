package io.legado.app.model.localBook

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.core.graphics.createBitmap
import io.legado.app.data.entities.Book
import io.legado.app.help.book.getLocalUri
import io.legado.app.utils.isContentScheme
import splitties.init.appCtx
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 本地 PDF 漫画：用系统 PdfRenderer 把每一页渲染成位图，再交给漫画阅读器分页。
 * PDF 没有可直接提取的“页面图片列表”，以整页渲染结果作为漫画页面；
 * 文本模式的 PdfFile 仍然保留（每 10 页一章），两者只在书籍类型为图片时切换。
 */
internal object LocalPdfManga {
    /** 单页渲染后最长边像素；2400² 的 ARGB 位图约 23MB，逐页渲染并及时回收。 */
    private const val MAX_PAGE_LONG_SIDE = 2400
    private const val JPEG_QUALITY = 88
    private const val CACHE_DIR_NAME = "pdf-cache"
    private const val CACHE_VERSION = 1

    /** 返回 PDF 总页数；文件打不开或加密时抛出异常。 */
    fun pageCount(book: Book): Int = withRenderer(book) { renderer -> renderer.pageCount }

    /**
     * 返回按页序排列的页面文件（0001.jpg…）。首次渲染整本 PDF 写入
     * [cacheRoot]/pdf-cache/<key>/，之后同一文件再次打开直接复用，不再重新渲染。
     */
    fun cachedPages(book: Book, cacheRoot: File): List<File> {
        return withRenderer(book) { renderer ->
            val count = renderer.pageCount
            if (count <= 0) {
                emptyList()
            } else {
                val prefix = bookCachePrefix(book.bookUrl)
                val dir = File(File(cacheRoot, CACHE_DIR_NAME), cacheKey(book.bookUrl, fileStamp(book)))
                if (!isComplete(dir, count)) {
                    renderToCache(renderer, dir, count)
                    removeStaleCaches(dir.parentFile, prefix, dir)
                }
                (1..count).map { pageFile(dir, it) }
            }
        }
    }

    /** 按页尺寸（PDF 点）等比缩放到最长边不超过 [maxLongSide] 的像素尺寸，至少 1×1。 */
    internal fun renderSize(
        pageWidth: Int,
        pageHeight: Int,
        maxLongSide: Int = MAX_PAGE_LONG_SIDE,
    ): Pair<Int, Int> {
        val longSide = max(pageWidth, pageHeight).coerceAtLeast(1)
        val scale = maxLongSide.toDouble() / longSide
        return Pair(
            (pageWidth * scale).roundToInt().coerceAtLeast(1),
            (pageHeight * scale).roundToInt().coerceAtLeast(1),
        )
    }

    internal fun pageFileName(pageNumber: Int): String =
        "%04d.jpg".format(Locale.ROOT, pageNumber)

    internal fun bookCachePrefix(bookUrl: String): String = sha256(bookUrl).take(16)

    internal fun cacheKey(bookUrl: String, stamp: String): String {
        val content = "v$CACHE_VERSION|$MAX_PAGE_LONG_SIDE|$JPEG_QUALITY|$bookUrl|$stamp"
        return "${bookCachePrefix(bookUrl)}-${sha256(content).take(16)}"
    }

    internal fun isComplete(dir: File, pageCount: Int): Boolean =
        pageCount > 0 && dir.isDirectory &&
            (1..pageCount).all { pageNumber ->
                val file = pageFile(dir, pageNumber)
                file.isFile && file.length() > 0L
            }

    /** 删除某本书的全部渲染缓存（含旧文件指纹与中断残留），供清理缓存/移除书架调用。 */
    fun evict(bookUrl: String): Boolean = evict(defaultCacheRoot(), bookUrl)

    internal fun evict(cacheRoot: File, bookUrl: String): Boolean {
        val parent = File(cacheRoot, CACHE_DIR_NAME)
        val prefix = bookCachePrefix(bookUrl)
        var deleted = false
        parent.listFiles()?.forEach { entry ->
            if (entry.name.startsWith("$prefix-") && entry.deleteRecursively()) {
                deleted = true
            }
        }
        return deleted
    }

    /** 清空全部 PDF 渲染缓存，供全量清理缓存调用。 */
    fun clearAll(): Boolean = clearAll(defaultCacheRoot())

    internal fun clearAll(cacheRoot: File): Boolean =
        File(cacheRoot, CACHE_DIR_NAME).deleteRecursively()

    private fun defaultCacheRoot(): File = File(appCtx.cacheDir, "local-manga")

    private fun pageFile(dir: File, pageNumber: Int): File =
        File(dir, pageFileName(pageNumber))

    private fun renderToCache(renderer: PdfRenderer, target: File, pageCount: Int) {
        val parent = target.parentFile
            ?: throw IOException("无效的 PDF 漫画缓存目录: ${target.path}")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw IOException("无法创建 PDF 漫画缓存目录: ${parent.path}")
        }
        val temp = File(parent, target.name + ".tmp-" + System.nanoTime())
        try {
            if (!temp.mkdirs()) {
                throw IOException("无法创建 PDF 漫画临时目录: ${temp.path}")
            }
            for (index in 0 until pageCount) {
                renderPage(renderer, index, pageFile(temp, index + 1))
            }
            if (target.exists()) target.deleteRecursively()
            if (!temp.renameTo(target)) {
                throw IOException("无法写入 PDF 漫画缓存目录: ${target.path}")
            }
        } catch (error: Exception) {
            temp.deleteRecursively()
            throw error
        }
    }

    private fun renderPage(renderer: PdfRenderer, index: Int, file: File) {
        renderer.openPage(index).use { page ->
            val (width, height) = renderSize(page.width, page.height)
            val bitmap = createBitmap(width, height)
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** 删除同一本书旧文件指纹（或中断残留）的缓存目录，只保留本次使用的 [keep]。 */
    private fun removeStaleCaches(parent: File?, prefix: String, keep: File) {
        parent?.listFiles()?.forEach { sibling ->
            if (sibling != keep && sibling.name.startsWith(prefix)) {
                sibling.deleteRecursively()
            }
        }
    }

    /** 源文件大小与修改时间；文件变化后缓存 key 随之变化，不会复用过期页面。 */
    private fun fileStamp(book: Book): String {
        val uri = book.getLocalUri()
        if (!uri.isContentScheme()) {
            val path = uri.path ?: return "no-path"
            val file = File(path)
            return "${file.length()}:${file.lastModified()}"
        }
        val stamp = runCatching {
            appCtx.contentResolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) "${cursor.getLong(0)}:${cursor.getLong(1)}" else null
            }
        }.getOrNull()
        return stamp ?: "no-stamp"
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and 0xff) }

    private fun <T> withRenderer(book: Book, block: (PdfRenderer) -> T): T {
        val uri = book.getLocalUri()
        val pfd = if (uri.isContentScheme()) {
            appCtx.contentResolver.openFileDescriptor(uri, "r")
        } else {
            uri.path?.let {
                ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY)
            }
        } ?: throw FileNotFoundException("无法打开 PDF 文件: ${book.bookUrl}")
        val renderer = try {
            PdfRenderer(pfd)
        } catch (error: SecurityException) {
            runCatching { pfd.close() }
            throw IOException("PDF 已加密，无法作为漫画读取: ${book.name}", error)
        } catch (error: Exception) {
            runCatching { pfd.close() }
            throw error
        }
        try {
            return block(renderer)
        } finally {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }
}
