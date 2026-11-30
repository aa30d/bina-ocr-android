package ir.bina.ocr.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import ir.bina.ocr.model.PageItem
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes source pages to bitmaps: images through [ImageDecoder] (which applies
 * EXIF orientation) or [BitmapFactory] plus [ExifInterface] on older releases,
 * and PDF pages through [PdfRenderer].
 */
class PageLoader(private val context: Context) {

    fun displayName(uri: Uri): String {
        val fallback = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Page"
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) cursor.getString(index) else null
                    } else {
                        null
                    }
                } ?: fallback
        }.getOrDefault(fallback)
    }

    fun loadPage(item: PageItem, maxSide: Int): Bitmap? =
        if (item.isPdf) {
            renderPdfPage(item.uri, item.pdfPageIndex, maxSide)
        } else {
            loadImage(item.uri, maxSide)
        }

    fun loadImage(uri: Uri, maxSide: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            loadWithImageDecoder(uri, maxSide)
        } else {
            loadWithBitmapFactory(uri, maxSide)
        }
    }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.P)
    private fun loadWithImageDecoder(uri: Uri, maxSide: Int): Bitmap? {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            val longest = max(width, height)
            if (maxSide > 0 && longest > maxSide) {
                val factor = maxSide.toFloat() / longest.toFloat()
                decoder.setTargetSize(
                    max(1, (width * factor).roundToInt()),
                    max(1, (height * factor).roundToInt()),
                )
            }
        }
    }

    private fun loadWithBitmapFactory(uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        if (maxSide > 0) {
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = context.contentResolver.openInputStream(uri)
            ?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
            ?: return null

        val longest = max(bitmap.width, bitmap.height)
        if (maxSide > 0 && longest > maxSide) {
            val factor = maxSide.toFloat() / longest.toFloat()
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                max(1, (bitmap.width * factor).roundToInt()),
                max(1, (bitmap.height * factor).roundToInt()),
                true,
            )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }

        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }
        return bitmap
    }

    fun pdfPageCount(uri: Uri): Int {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return 0
        var renderer: PdfRenderer? = null
        return try {
            renderer = PdfRenderer(descriptor)
            renderer.pageCount
        } catch (error: Throwable) {
            0
        } finally {
            runCatching { renderer?.close() }
            runCatching { descriptor.close() }
        }
    }

    fun renderPdfPage(uri: Uri, pageIndex: Int, maxSide: Int): Bitmap? {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        return try {
            renderer = PdfRenderer(descriptor)
            if (pageIndex !in 0 until renderer.pageCount) return null
            page = renderer.openPage(pageIndex)
            val longest = max(page.width, page.height)
            val scale = if (longest <= 0) 2f else (maxSide.toFloat() / longest.toFloat()).coerceIn(1f, 6f)
            val width = max(1, (page.width * scale).roundToInt())
            val height = max(1, (page.height * scale).roundToInt())
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            bitmap
        } catch (error: Throwable) {
            null
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { descriptor.close() }
        }
    }
}
