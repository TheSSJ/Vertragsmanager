package de.vertragsmanager.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import androidx.exifinterface.media.ExifInterface
import kotlin.math.roundToInt

internal class MemoryPdf(context: Context, private val bytes: ByteArray) : AutoCloseable {
    private val worker = HandlerThread("PDF memory").apply { start() }
    private val renderer: PdfRenderer

    init {
        var fd: ParcelFileDescriptor? = null
        try {
            fd = context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, object : ProxyFileDescriptorCallback() {
                    override fun onGetSize() = bytes.size.toLong()
                    override fun onRelease() = Unit
                    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                        if (offset >= bytes.size) return 0
                        val start = offset.toInt()
                        val count = minOf(size, bytes.size - start)
                        bytes.copyInto(data, 0, start, start + count)
                        return count
                    }
                }, Handler(worker.looper)
            )
            renderer = PdfRenderer(fd)
        } catch (failure: Exception) {
            fd?.close()
            worker.quitSafely()
            throw failure
        }
    }

    val pageCount: Int get() = renderer.pageCount

    fun page(index: Int): Bitmap = renderer.openPage(index).use { page ->
        val scale = 1440.0 / maxOf(page.width, page.height)
        Bitmap.createBitmap((page.width * scale).roundToInt().coerceAtLeast(1),
            (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    override fun close() {
        try { renderer.close() } finally {
            worker.quitSafely()
            bytes.fill(0)
        }
    }
}

internal fun documentBitmap(bytes: ByteArray): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
    val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample
        inMutable = true
    }))
    val orientation = runCatching { ExifInterface(bytes.inputStream()).getAttributeInt(
        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val transform = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(270f); transform.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(270f)
        else -> return bitmap
    }
    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
    if (rotated !== bitmap) bitmap.eraseColor(Color.TRANSPARENT)
    return rotated
}
