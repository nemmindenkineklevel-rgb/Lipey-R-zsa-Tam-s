package hu.civilosszefogas.ugykezelo.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

object PlatformActions {
    fun share(context: Context, r: CaseRecord, members: List<Member>, settings: AppSettings = AppSettings()) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, PublicExport.redact(r.title, members))
            putExtra(Intent.EXTRA_TEXT, PublicExport.summary(r, members, settings))
        }, "Megosztás"))
    }
    fun copy(context: Context, r: CaseRecord, members: List<Member>, settings: AppSettings = AppSettings()) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nyilvános összefoglaló", PublicExport.summary(r, members, settings)))
    }
    fun dial(context: Context, phone: String) { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone.filter { it.isDigit() || it == '+' }, null))) }
    fun email(context: Context, email: String) { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email, null))) }
    suspend fun sharePhotos(context: Context, r: CaseRecord, members: List<Member>, repository: Repository) {
        val files = withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "shared").apply { mkdirs() }
            r.photoIds.map { id ->
                val bytes = requireNotNull(repository.photo(id)) { "A fénykép nem található." }
                val file = File(directory, UUID.randomUUID().toString() + ".jpg").apply { writeBytes(bytes) }
                FileProvider.getUriForFile(context, context.packageName + ".share", file)
            }
        }
        val intent = Intent(if (files.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            if (files.size == 1) putExtra(Intent.EXTRA_STREAM, files.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
            putExtra(Intent.EXTRA_TEXT, PublicExport.summary(r, members, repository.snapshot.value.settings))
            clipData = ClipData.newUri(context.contentResolver, "Fényképek", files.first()).also { clip -> files.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Képek megosztása"))
    }
    fun fileUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
    fun shareFileIntent(context: Context, file: File, mime: String): Intent {
        val uri = fileUri(context, file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    fun shareFile(context: Context, file: File, mime: String) { context.startActivity(Intent.createChooser(shareFileIntent(context, file, mime), "Dokumentum megosztása")) }
    fun viewFile(context: Context, file: File, mime: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW).apply { setDataAndType(fileUri(context, file), mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
    suspend fun documentFile(context: Context, attachment: Attachment, repository: Repository): File = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "shared/${UUID.randomUUID()}").apply { mkdirs() }
        File(directory, attachment.name.replace(Regex("[\\p{Cntrl}/\\\\]"), "_").ifBlank { "dokumentum" }).apply { writeBytes(requireNotNull(repository.document(attachment.id))) }
    }
}
