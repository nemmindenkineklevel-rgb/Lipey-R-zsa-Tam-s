package hu.civilosszefogas.ugykezelo

import android.app.Application
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.security.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class CategoryDeletionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val cipher = AesLocalCipher { SecretKeySpec(ByteArray(32) { 19 }, "AES") }
    private lateinit var repo: LocalRepository
    private lateinit var dbName: String
    @Before fun setup() = runBlocking {
        dbName = "category-${UUID.randomUUID()}.db"; repo = LocalRepository(context, cipher, dbName); repo.load()
    }
    @After fun cleanup() { repo.close(); context.deleteDatabase(dbName) }

    @Test fun unusedBuiltInAndCustomCategoriesCanBeDeletedPermanently() = runBlocking {
        val settings = AppSettings(categories = AppSettings().categories + Choice("custom", "Saját kategória"))
        repo.saveSettings(settings)
        val reduced = settings.copy(categories = settings.categories.filterNot { it.id in listOf("OTHER", "custom") })
        repo.saveSettings(reduced); repo.load()
        assertEquals(reduced, repo.snapshot.value.settings)
        assertEquals(reduced, JsonCodec.snapshot(JsonCodec.snapshot(repo.snapshot.value)).settings)
    }

    @Test fun reassignmentPreservesRecordsMembersPhotosDocumentsAndBackup() = runBlocking {
        val member = Member(name = "Teszt Felelős"); repo.saveMember(member)
        val savedMember = repo.snapshot.value.members.single()
        val image = byteArrayOf(-1, -40, -1, -39); val photo = repo.addPhoto(image)
        val bytes = "%PDF-1.4\nKategóriateszt".toByteArray()
        val attachment = Attachment(name = "irat.pdf", mime = "application/pdf", size = bytes.size)
        repo.addDocument(attachment, bytes)
        val record = CaseRecord(title = "Megőrzendő ügy", category = Category.SECURITY,
            description = "Belső leírás", publicSummary = "Nyilvános összefoglaló", location = "Fő tér",
            photoIds = listOf(photo), attachments = listOf(attachment), memberIds = listOf(member.id),
            updates = listOf(CaseUpdate(text = "Korábbi fejlemény", public = true)))
        repo.saveRecord(record)
        val before = repo.snapshot.value.records.single()
        val settings = repo.snapshot.value.settings.copy(categories = repo.snapshot.value.settings.categories.filterNot { it.id == "SECURITY" })
        repo.saveSettings(settings, mapOf("SECURITY" to "COMMUNITY")); repo.load()
        val after = repo.snapshot.value.records.single()
        assertEquals(before.copy(category = Category.COMMUNITY, categoryKey = "COMMUNITY", updatedAt = after.updatedAt), after)
        assertEquals(listOf(savedMember), repo.snapshot.value.members)
        assertArrayEquals(image, repo.photo(photo)); assertArrayEquals(bytes, repo.document(attachment.id))
        assertTrue(repo.snapshot.value.activities.any { it.text.contains("Kategória törölve: Közbiztonság") && it.text.contains("1 bejegyzés") })
        val backup = ByteArrayOutputStream(); repo.backup(backup, "kategoria-teszt-123".toCharArray())
        repo.restore(backup.toByteArray().inputStream(), "kategoria-teszt-123".toCharArray())
        assertEquals(after, repo.snapshot.value.records.single())
        assertFalse(repo.snapshot.value.settings.categories.any { it.id == "SECURITY" })
        assertArrayEquals(image, repo.photo(photo)); assertArrayEquals(bytes, repo.document(attachment.id))
    }

    @Test fun missingReplacementUnknownTargetAndLastCategoryAreRejectedWithoutChanges() = runBlocking {
        repo.saveRecord(CaseRecord(title = "Megőrzendő", category = Category.SECURITY))
        val before = repo.snapshot.value
        val reduced = before.settings.copy(categories = before.settings.categories.filterNot { it.id == "SECURITY" })
        assertTrue(runCatching { repo.saveSettings(reduced) }.isFailure)
        assertTrue(runCatching { repo.saveSettings(reduced, mapOf("SECURITY" to "missing")) }.isFailure)
        assertTrue(runCatching { repo.saveSettings(reduced.copy(categories = emptyList())) }.isFailure)
        assertTrue(runCatching { repo.saveSettings(reduced.copy(categories = reduced.categories.map { it.copy(hidden = true) })) }.isFailure)
        repo.load(); assertEquals(before, repo.snapshot.value)
    }

    @Test fun failureAfterMovingRecordsRollsBackTheWholeTransaction() = runBlocking {
        repo.saveRecord(CaseRecord(title = "Tranzakciós próba", category = Category.SECURITY))
        val before = repo.snapshot.value
        repo.close()
        var failSettingsWrite = false
        val failing = object : LocalCipher {
            override fun decrypt(bytes: ByteArray) = cipher.decrypt(bytes)
            override fun encrypt(bytes: ByteArray): ByteArray {
                if (failSettingsWrite && bytes.toString(Charsets.UTF_8).contains("\"organization\"")) error("Szimulált mentési hiba")
                return cipher.encrypt(bytes)
            }
        }
        repo = LocalRepository(context, failing, dbName); repo.load()
        failSettingsWrite = true
        val reduced = before.settings.copy(categories = before.settings.categories.filterNot { it.id == "SECURITY" })
        assertTrue(runCatching { repo.saveSettings(reduced, mapOf("SECURITY" to "OTHER")) }.isFailure)
        failSettingsWrite = false
        repo.load(); assertEquals(before, repo.snapshot.value)
    }
}
