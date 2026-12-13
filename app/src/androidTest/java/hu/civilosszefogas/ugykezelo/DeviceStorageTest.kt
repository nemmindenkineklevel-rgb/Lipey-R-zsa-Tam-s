package hu.civilosszefogas.ugykezelo

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.civilosszefogas.ugykezelo.data.LocalRepository
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DeviceStorageTest {
    @Test fun documentsCustomizationAndPdfWorkWithRealAndroid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "v2-device-${UUID.randomUUID()}.db"
        val repo = LocalRepository(context, databaseName = dbName)
        try {
            repo.load()
            repo.saveSettings(AppSettings(organization = "Készülékes Tesztközösség", categories = AppSettings().categories + Choice("sajat", "Saját kategória")))
            val content = "%PDF-1.4\nTeszt dokumentum".toByteArray()
            val attachment = Attachment(name = "probairat.pdf", mime = "application/pdf", size = content.size)
            repo.addDocument(attachment, content)
            val r = CaseRecord(title = "Készüléken vizsgált ügy", categoryKey = "sajat", publicSummary = "Árvíztűrő tükörfúrógép - magyar PDF-próba.",
                attachments = listOf(attachment), updates = listOf(CaseUpdate(text = "Nyilvános előzmény", public = true)))
            repo.saveRecord(r)
            val backup = ByteArrayOutputStream(); repo.backup(backup, "keszulek-123".toCharArray())
            repo.deleteRecord(r.id); repo.restore(backup.toByteArray().inputStream(), "keszulek-123".toCharArray())
            assertEquals("Készülékes Tesztközösség", repo.snapshot.value.settings.organization)
            assertArrayEquals(content, repo.document(attachment.id))
            val pdf = hu.civilosszefogas.ugykezelo.export.PdfReport.create(context, repo.snapshot.value, repo.snapshot.value.records, hu.civilosszefogas.ugykezelo.export.ReportOptions(), repo)
            android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                    assertTrue(renderer.pageCount > 0)
                    renderer.openPage(0).use { page ->
                        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); bitmap.recycle()
                    }
                }
            }
            val intent = hu.civilosszefogas.ugykezelo.ui.PlatformActions.shareFileIntent(context, pdf, "application/pdf")
            assertEquals("application/pdf", intent.type)
            assertTrue(intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        } finally { repo.close(); context.deleteDatabase(dbName) }
    }
    @Test fun photoImportRotatesAndStripsGpsMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File.createTempFile("source-photo-", ".jpg", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
            file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 90, it) }; source.recycle()
            androidx.exifinterface.media.ExifInterface(file).apply {
                setLatLong(47.4, 19.1)
                setAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            val bytes = hu.civilosszefogas.ugykezelo.data.Photos.import(context, android.net.Uri.fromFile(file))
            val output = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(40, output.width); assertEquals(80, output.height); output.recycle()
            val exif = androidx.exifinterface.media.ExifInterface(ByteArrayInputStream(bytes))
            assertNull(exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_GPS_LATITUDE))
            assertNull(exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_GPS_LONGITUDE))
        } finally { file.delete() }
    }
    @Test fun realKeystorePhotoPersistenceAndBackupRoundtrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "device-test-" + UUID.randomUUID() + ".db"
        var repo = LocalRepository(context, databaseName = dbName)
        try {
            repo.load(); val member = Member(name = "Készülék Teszt", email = "teszt@example.org"); repo.saveMember(member)
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff155c4f.toInt()) }
            val bytes = ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, this) }.toByteArray(); bitmap.recycle()
            val id = repo.addPhoto(bytes); val record = CaseRecord(title = "Natív tárolási próba", photoIds = listOf(id), memberIds = listOf(member.id)); repo.saveRecord(record)
            repo.close(); repo = LocalRepository(context, databaseName = dbName); repo.load()
            assertEquals(record.id, repo.snapshot.value.records.single().id); assertArrayEquals(bytes, repo.photo(id))
            val backup = ByteArrayOutputStream(); repo.backup(backup, "keszulek-teszt-123".toCharArray())
            assertTrue(runCatching { repo.restore(ByteArrayInputStream(backup.toByteArray()), "rossz-jelszo".toCharArray()) }.isFailure)
            assertEquals(record.id, repo.snapshot.value.records.single().id)
            repo.deleteRecord(record.id); repo.deleteMember(member.id)
            repo.restore(ByteArrayInputStream(backup.toByteArray()), "keszulek-teszt-123".toCharArray())
            assertArrayEquals(bytes, repo.photo(id)); assertEquals(member.id, repo.snapshot.value.records.single().memberIds.single())
        } finally { repo.close(); context.deleteDatabase(dbName) }
    }
}
