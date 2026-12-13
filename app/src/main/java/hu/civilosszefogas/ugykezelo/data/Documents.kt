package hu.civilosszefogas.ugykezelo.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import hu.civilosszefogas.ugykezelo.domain.Attachment

object Documents {
    const val MAX_BYTES = 20 * 1024 * 1024
    val MIME_TYPES = setOf("application/pdf", "text/plain", "text/csv", "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.oasis.opendocument.text",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel")
    fun import(context: Context, uri: Uri): Pair<Attachment, ByteArray> {
        var name = "dokumentum"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        name = name.replace(Regex("[\\p{Cntrl}/\\\\]"), "_").take(180)
        val mime = context.contentResolver.getType(uri).takeIf { it in MIME_TYPES } ?: when (name.substringAfterLast('.').lowercase()) {
            "pdf" -> "application/pdf"; "txt" -> "text/plain"; "csv" -> "text/csv"; "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "odt" -> "application/vnd.oasis.opendocument.text"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "xls" -> "application/vnd.ms-excel"; else -> error("PDF, Word, szöveg, ODT, Excel vagy CSV csatolható.")
        }
        val bytes = context.contentResolver.openInputStream(uri).use { LocalRepository.readLimited(requireNotNull(it), MAX_BYTES) }
        require(bytes.isNotEmpty()) { "Üres dokumentum nem csatolható." }
        if (mime == "application/pdf") require(bytes.take(5).toByteArray().toString(Charsets.US_ASCII) == "%PDF-") { "A fájl nem érvényes PDF." }
        return Attachment(name = name, mime = mime, size = bytes.size) to bytes
    }
}
