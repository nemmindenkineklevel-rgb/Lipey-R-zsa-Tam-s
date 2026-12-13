package hu.civilosszefogas.ugykezelo

import android.app.Application
import android.content.ContentValues
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.export.*
import hu.civilosszefogas.ugykezelo.notifications.Reminders
import hu.civilosszefogas.ugykezelo.security.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.json.JSONObject
import java.io.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.*
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class V2RepositoryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val cipher = AesLocalCipher { SecretKeySpec(ByteArray(32) { 11 }, "AES") }
    private lateinit var repo: LocalRepository
    private lateinit var name: String
    @Before fun setup() = runBlocking { name = "v2-${UUID.randomUUID()}.db"; repo = LocalRepository(context, cipher, name); repo.load() }
    @After fun cleanup() { repo.close(); context.deleteDatabase(name) }
    private fun pack(json: JSONObject, extras: Map<String, ByteArray> = emptyMap()): ByteArray {
        val zipped = ByteArrayOutputStream()
        ZipOutputStream(zipped).use { z ->
            (mapOf("data.json" to json.toString().toByteArray()) + extras).forEach { (key,value) -> z.putNextEntry(ZipEntry(key)); z.write(value); z.closeEntry() }
        }
        return ByteArrayOutputStream().also { BackupCrypto.encrypt(zipped.toByteArray().inputStream(), it, "teszt-123".toCharArray()) }.toByteArray()
    }
    @Test fun upgradeOpensV1DatabaseWithoutLosingRecordsOrDeviceCipher() = runBlocking {
        repo.close(); context.deleteDatabase(name)
        val r = CaseRecord(title = "Régi telefonos ügy", category = Category.SECURITY)
        context.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL("CREATE TABLE entities (id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL, payload BLOB NOT NULL)")
            db.execSQL("CREATE TABLE photos (id TEXT PRIMARY KEY NOT NULL, payload BLOB NOT NULL)")
            val json = JsonCodec.record(r).apply { remove("updates"); remove("attachments"); remove("categoryKey") }
            db.insertOrThrow("entities", null, ContentValues().apply { put("id", r.id); put("kind", "record"); put("payload", cipher.encrypt(json.toString().toByteArray())) })
            db.version = 1
        }
        repo = LocalRepository(context, cipher, name); repo.load()
        assertEquals(r.id, repo.snapshot.value.records.single().id)
        assertEquals(Category.SECURITY.name, repo.snapshot.value.records.single().categoryId)
        val a = Attachment(name = "új.pdf", mime = "application/pdf", size = 8)
        repo.addDocument(a, "%PDF-1.4".toByteArray()); repo.saveRecord(repo.snapshot.value.records.single().copy(attachments = listOf(a)))
        assertArrayEquals("%PDF-1.4".toByteArray(), repo.document(a.id))
    }
    @Test fun v1BackupImportsWithDefaultSettingsAndPhotos() = runBlocking {
        val photoId = UUID.randomUUID().toString(); val image = byteArrayOf(-1, -40, -1, -39)
        val r = CaseRecord(title = "Régi mentés", photoIds = listOf(photoId))
        val json = JsonCodec.snapshot(Snapshot(records = listOf(r))).apply { put("schema", 1); remove("settings") }
        json.getJSONArray("records").getJSONObject(0).apply { remove("categoryKey"); remove("updates"); remove("attachments") }
        repo.restore(pack(json, mapOf("photos/$photoId.jpg" to image)).inputStream(), "teszt-123".toCharArray())
        assertEquals("Civil Összefogás", repo.snapshot.value.settings.organization)
        assertArrayEquals(image, repo.photo(photoId)); assertEquals(r.id, repo.snapshot.value.records.single().id)
    }
    @Test fun encryptedDocumentsCustomMenusAndTimelineRoundTrip() = runBlocking {
        val settings = AppSettings(organization = "Árvíztűrő Összefogás", categories = AppSettings().categories + Choice("custom", "Új kategória"), theme = ThemeMode.DARK)
        repo.saveSettings(settings)
        val bytes = ByteArray(3 * 1024 * 1024) { (it % 211).toByte() }
        val document = Attachment(name = "BELSŐ-TITKOS.pdf", mime = "application/pdf", size = bytes.size)
        repo.addDocument(document, bytes)
        val record = CaseRecord(title = "Dokumentumos ügy", categoryKey = "custom", attachments = listOf(document), updates = listOf(CaseUpdate(text = "Sikeres szemle", public = true)))
        repo.saveRecord(record)
        val backup = ByteArrayOutputStream(); repo.backup(backup, "teszt-123".toCharArray())
        repo.deleteRecord(record.id); assertNull(repo.document(document.id))
        repo.restore(backup.toByteArray().inputStream(), "teszt-123".toCharArray())
        assertArrayEquals(bytes, repo.document(document.id))
        assertEquals(settings, repo.snapshot.value.settings)
        assertTrue(repo.snapshot.value.records.single().updates.any { it.text == "Sikeres szemle" })
        assertFalse(context.getDatabasePath(name).readBytes().toString(Charsets.ISO_8859_1).contains("BELSŐ-TITKOS"))
    }
    @Test fun renamedHiddenCategoryStillFiltersOldRecords() = runBlocking {
        val record = CaseRecord(title = "Köztéri ügy", category = Category.SECURITY); repo.saveRecord(record)
        val renamed = AppSettings(categories = AppSettings().categories.map { if(it.id == "SECURITY") it.copy(label = "Biztonsági feladatok", hidden = true) else it })
        repo.saveSettings(renamed)
        assertEquals("Biztonsági feladatok", repo.snapshot.value.settings.category(repo.snapshot.value.records.single()))
        assertEquals(1, filterRecords(repo.snapshot.value.records, RecordFilter(query = "biztonsagi", categoryKey = "SECURITY"), settings = renamed).size)
    }
    @Test fun customizedClosedStatusControlsOverdueAndReminderLogic() {
        val today = LocalDate.of(2026,10,22)
        val r = CaseRecord(title = "Várakozó", status = Status.WAITING, deadline = "2026-10-21")
        val settings = AppSettings(closedStatuses = setOf("WAITING"), reminderDays = 1)
        assertTrue(settings.isClosed(r)); assertEquals(Status.WAITING, settings.closingStatus())
        assertTrue(filterRecords(listOf(r), RecordFilter(overdueOnly = true), today.toString(), settings).isEmpty())
        assertTrue(Reminders.due(Snapshot(records = listOf(r), settings = settings), today).isEmpty())
        assertEquals(1, Reminders.due(Snapshot(records = listOf(r.copy(status = Status.OPEN)), settings = settings), today).size)
    }
    @Test fun publicPdfExcludesPrivateNotesContactsAndOriginalDocumentNames() {
        val m = Member(name = "Titkos Szervező", phone = "+36309998877", email = "titkos@example.org")
        val r = CaseRecord(title = "Nyílt ügy", description = "BIZALMAS LEÍRÁS", publicSummary = "Titkos Szervező szemlét tartott.", memberIds = listOf(m.id),
            updates = listOf(CaseUpdate(text = "BELSŐ FEJLEMÉNY"), CaseUpdate(text = "Nyilvános fejlemény", public = true)),
            attachments = listOf(Attachment(name = "SZEMÉLYES LEVÉL.pdf", mime = "application/pdf", size = 10)))
        val s = Snapshot(listOf(r), listOf(m), settings = AppSettings(organization = "Teszt Egyesület"))
        val public = PdfReport.textFor(r,s,ReportOptions())
        listOf("Titkos Szervező", "BIZALMAS", "BELSŐ", "titkos@example.org", "SZEMÉLYES LEVÉL").forEach { assertFalse(public.contains(it)) }
        assertTrue(public.contains("Nyilvános fejlemény")); assertTrue(public.contains("Teszt Egyesület"))
        val internal = PdfReport.textFor(r,s,ReportOptions(internal = true, assignees = true)); assertTrue(internal.contains(m.phone)); assertTrue(internal.contains("BIZALMAS LEÍRÁS"))
    }
    @Test fun authenticatedMissingDocumentCannotReplaceExistingState() = runBlocking {
        repo.saveRecord(CaseRecord(title = "Megőrzendő")); repo.saveSettings(AppSettings(organization = "Megőrzendő közösség"))
        val a = Attachment(name = "hiányzó.pdf", mime = "application/pdf", size = 20)
        val invalid = pack(JsonCodec.snapshot(Snapshot(records = listOf(CaseRecord(title = "Hibás", attachments = listOf(a))))))
        assertTrue(runCatching { repo.restore(invalid.inputStream(), "teszt-123".toCharArray()) }.isFailure)
        assertEquals("Megőrzendő", repo.snapshot.value.records.single().title)
        assertEquals("Megőrzendő közösség", repo.snapshot.value.settings.organization)
    }
    @Test fun settingsRejectNoVisibleCategoryDuplicateLabelsAndAllClosedStatuses() {
        assertNotNull(validateSettings(AppSettings(categories = AppSettings().categories.map { it.copy(hidden = true) })))
        assertNotNull(validateSettings(AppSettings(categories = AppSettings().categories + Choice("bad", "Közbiztonság"))))
        assertNotNull(validateSettings(AppSettings(closedStatuses = Status.entries.map { it.name }.toSet())))
    }
    @Test fun savingAndClosingCreatesPerCaseHistory() = runBlocking {
        val r = CaseRecord(title = "Naplózott ügy"); repo.saveRecord(r)
        val saved = repo.snapshot.value.records.single(); assertEquals(1, saved.updates.size)
        repo.saveRecord(saved.copy(status = Status.CLOSED))
        assertEquals(2, repo.snapshot.value.records.single().updates.size)
        assertTrue(repo.snapshot.value.records.single().updates.last().text.contains("Lezárt"))
    }
    @Test fun largerPhotoDoesNotExceedSqliteCursorWindow() = runBlocking {
        val bytes = ByteArray(3 * 1024 * 1024) { 4 }; val id = repo.addPhoto(bytes)
        assertArrayEquals(bytes, repo.photo(id))
    }
}
