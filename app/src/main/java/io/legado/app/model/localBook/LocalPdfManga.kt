package io.legado.app.model.localBook

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import io.legado.app.data.entities.Book
import io.legado.app.help.book.getLocalUri
import io.legado.app.utils.isContentScheme
import splitties.init.appCtx
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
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

    /** 返回 PDF 总页数；文件打不开或加密时抛出异常。 */
    fun pageCount(book: Book): Int = withRenderer(book) { renderer -> renderer.pageCount }

    /** 把每一页渲染成 JPEG 写入 [targetDir]（0001.jpg…），返回按页序排列的文件列表。 */
    fun renderPages(book: Book, targetDir: File): List<File> {
        if (!targetDir.isDirectory && !targetDir.mkdirs()) {
            throw IOException("无法创建 PDF 漫画缓存目录: ${targetDir.path}")
        }
        return withRenderer(book) { renderer ->
            (0 until renderer.pageCount).map { index ->
                val file = File(targetDir, "%04d.jpg".format(Locale.ROOT, index + 1))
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
                file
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
