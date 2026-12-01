package de.vertragsmanager.platform

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.domain.Profile
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

object Letters {
    fun pdf(contract: Contract, profile: Profile): ByteArray {
        require(profile.name.isNotBlank() && profile.address.isNotBlank() && contract.providerAddress.isNotBlank())
        val formatter = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY)
        val text = buildString {
            appendLine(profile.name)
            appendLine(profile.address)
            appendLine()
            appendLine(contract.provider)
            appendLine(contract.providerAddress)
            appendLine()
            appendLine(LocalDate.now().format(formatter))
            appendLine()
            appendLine("Kündigung · ${contract.title}")
            if (contract.customerNumber.isNotBlank()) appendLine("Kundennummer: ${contract.customerNumber}")
            if (contract.contractNumber.isNotBlank()) appendLine("Vertragsnummer: ${contract.contractNumber}")
            appendLine()
            appendLine("Sehr geehrte Damen und Herren,")
            appendLine()
            appendLine("hiermit kündige ich den oben genannten Vertrag fristgerecht zum nächstmöglichen Zeitpunkt.")
            appendLine("Bitte bestätigen Sie mir den Eingang der Kündigung und das Datum der Vertragsbeendigung schriftlich.")
            appendLine()
            appendLine("Mit freundlichen Grüßen")
            appendLine()
            appendLine(profile.name)
        }
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 491)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(4f, 1f).build()
        val pdf = PdfDocument()
        try {
            var first = 0
            var pageNumber = 1
            while (first < layout.lineCount) {
                val top = layout.getLineTop(first)
                var end = first + 1
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= 725) end++
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber++).create())
                val canvas = page.canvas
                canvas.save()
                canvas.translate(52f, 58f)
                canvas.clipRect(0, 0, 491, layout.getLineBottom(end - 1) - top)
                canvas.translate(0f, -top.toFloat())
                layout.draw(canvas)
                canvas.restore()
                pdf.finishPage(page)
                first = end
            }
            return ByteArrayOutputStream().use { out -> pdf.writeTo(out); out.toByteArray() }
        } finally {
            pdf.close()
        }
    }

    fun share(context: Context, bytes: ByteArray) {
        val uri = LetterProvider.offer(context, bytes)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "Kündigung.pdf", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Kündigung teilen"))
    }

    fun print(context: Context, bytes: ByteArray) {
        context.getSystemService(PrintManager::class.java).print("Kündigung", object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancellation: CancellationSignal,
                callback: LayoutResultCallback, extras: Bundle?) {
                if (cancellation.isCanceled) callback.onLayoutCancelled()
                else callback.onLayoutFinished(PrintDocumentInfo.Builder("Kündigung.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
            }

            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor,
                cancellation: CancellationSignal, callback: WriteResultCallback) {
                if (cancellation.isCanceled) {
                    destination.close()
                    callback.onWriteCancelled()
                    return
                }
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { it.write(bytes) }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (_: Exception) {
                    callback.onWriteFailed("PDF konnte nicht gedruckt werden.")
                }
            }

            override fun onFinish() { bytes.fill(0) }
        }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}

class LetterProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/pdf"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection?.map { it }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val key = uri.lastPathSegment
        val size = synchronized(offers) { offers[key]?.size }
        return MatrixCursor(columns).apply {
            if (size != null) addRow(columns.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> "Kündigung.pdf"
                    OpenableColumns.SIZE -> size
                    else -> null
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val key = uri.lastPathSegment
        val data = synchronized(offers) { offers[key]?.copyOf() } ?: throw FileNotFoundException()
        return openPipeHelper(uri, "application/pdf", null, data) { output, _, _, _, bytes ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(output).use { pipe -> bytes?.let(pipe::write) }
            } finally {
                bytes?.fill(0)
            }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        private val offers = mutableMapOf<String, ByteArray>()

        fun offer(context: Context, bytes: ByteArray): Uri {
            val token = UUID.randomUUID().toString()
            val uri = Uri.Builder().scheme("content").authority("${context.packageName}.letters").appendPath(token).build()
            synchronized(offers) { offers[token] = bytes }
            Handler(Looper.getMainLooper()).postDelayed({
                context.applicationContext.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                synchronized(offers) { offers.remove(token)?.fill(0) }
            }, 120_000)
            return uri
        }
    }
}
