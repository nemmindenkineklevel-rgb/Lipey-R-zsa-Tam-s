package hu.civilosszefogas.ugykezelo

import android.app.Application
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.security.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.*
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class RepositoryTest {
    private lateinit var repo: LocalRepository
    private lateinit var name: String
    private val cipher = AesLocalCipher { SecretKeySpec(ByteArray(32) { 17 }, "AES") }
    private val context get() = RuntimeEnvironment.getApplication()
    @Before fun setup() = runBlocking { name = "test-" + UUID.randomUUID() + ".db"; repo = LocalRepository(context, cipher, name); repo.load() }
    @After fun cleanup() { repo.close(); context.deleteDatabase(name) }
    @Test fun recordsAndMembersSurviveRepositoryRecreation() = runBlocking {
        val m = Member(name = "Titkos Próbatag", email = "private@example.org"); repo.saveMember(m)
        val r = CaseRecord(title = "Tartós ügy", memberIds = listOf(m.id)); repo.saveRecord(r)
        repo.close(); repo = LocalRepository(context, cipher, name); repo.load()
        assertEquals(m.id, repo.snapshot.value.members.single().id); assertEquals(listOf(m.id), repo.snapshot.value.records.single().memberIds)
        assertFalse(context.getDatabasePath(name).readBytes().toString(Charsets.ISO_8859_1).contains("private@example.org"))
    }
    @Test fun editCloseAndReopenRecordPersist() = runBlocking {
        val r = CaseRecord(title = "Eredeti"); repo.saveRecord(r)
        repo.saveRecord(r.copy(title = "Átírva", status = Status.CLOSED, priority = Priority.URGENT))
        assertEquals(Status.CLOSED, repo.snapshot.value.records.single().status)
        repo.saveRecord(repo.snapshot.value.records.single().copy(status = Status.IN_PROGRESS))
        assertEquals("Átírva", repo.snapshot.value.records.single().title); assertEquals(Status.IN_PROGRESS, repo.snapshot.value.records.single().status)
    }
    @Test fun deletingMemberRemovesAssignmentsButPreservesRecords() = runBlocking {
        val m = Member(name = "Minta Tag"); repo.saveMember(m)
        val r = CaseRecord(title = "Megmaradó ügy", memberIds = listOf(m.id)); repo.saveRecord(r)
        repo.deleteMember(m.id)
        assertTrue(repo.snapshot.value.members.isEmpty()); assertTrue(repo.snapshot.value.records.single().memberIds.isEmpty())
        assertFalse(repo.snapshot.value.activities.any { it.text.contains(m.name) })
    }
    @Test fun completeBackupRestoresMembersRecordsPhotosAndRelations() = runBlocking {
        val m = Member(name = "Árvíztűrő Tükörfúrógép", phone = "+36301234567"); repo.saveMember(m)
        val bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
        val photo = repo.addPhoto(bytes)
        val r = CaseRecord(title = "Fényképes program", kind = RecordKind.EVENT, photoIds = listOf(photo), memberIds = listOf(m.id))
        repo.saveRecord(r)
        val output = ByteArrayOutputStream(); repo.backup(output, "jelszo-123".toCharArray())
        repo.deleteRecord(r.id); repo.deleteMember(m.id)
        repo.restore(ByteArrayInputStream(output.toByteArray()), "jelszo-123".toCharArray())
        assertEquals(m.name, repo.snapshot.value.members.single().name); assertEquals(listOf(m.id), repo.snapshot.value.records.single().memberIds)
        assertArrayEquals(bytes, repo.photo(photo)); assertTrue(repo.snapshot.value.activities.any { it.text.contains("visszaállítva") })
    }
    @Test fun wrongPasswordCannotReplaceCurrentData() = runBlocking {
        val r = CaseRecord(title = "Megőrzendő"); repo.saveRecord(r)
        val output = ByteArrayOutputStream(); repo.backup(output, "helyes-123".toCharArray())
        assertTrue(runCatching { repo.restore(ByteArrayInputStream(output.toByteArray()), "hibas-123".toCharArray()) }.isFailure)
        assertEquals(r.id, repo.snapshot.value.records.single().id)
    }
    @Test fun authenticatedButInvalidBackupCannotReplaceData() = runBlocking {
        val r = CaseRecord(title = "Ezt nem törölhetjük"); repo.saveRecord(r)
        val invalid = JsonCodec.snapshot(Snapshot(listOf(r.copy(memberIds = listOf(UUID.randomUUID().toString())))))
        val zip = ByteArrayOutputStream(); ZipOutputStream(zip).use { it.putNextEntry(ZipEntry("data.json")); it.write(invalid.toString().toByteArray()); it.closeEntry() }
        val encrypted = ByteArrayOutputStream(); BackupCrypto.encrypt(ByteArrayInputStream(zip.toByteArray()), encrypted, "teszt-123".toCharArray())
        assertTrue(runCatching { repo.restore(ByteArrayInputStream(encrypted.toByteArray()), "teszt-123".toCharArray()) }.isFailure)
        assertEquals(r.id, repo.snapshot.value.records.single().id)
    }
    @Test fun removedAndCancelledPhotosAreCleanedUp() = runBlocking {
        val bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
        val id = repo.addPhoto(bytes); repo.cleanOrphanPhotos(); assertNull(repo.photo(id))
        val second = repo.addPhoto(bytes); val r = CaseRecord(title = "Képpel", photoIds = listOf(second)); repo.saveRecord(r)
        repo.deleteRecord(r.id); assertNull(repo.photo(second))
    }
    @Test fun malformedAndFutureSchemaAreRejected() {
        val json = JsonCodec.snapshot(Snapshot()); json.put("schema", 999)
        assertTrue(runCatching { JsonCodec.snapshot(json) }.isFailure)
        val duplicate = Member(name = "Dupla"); assertTrue(runCatching { JsonCodec.validate(Snapshot(members = listOf(duplicate, duplicate))) }.isFailure)
    }
}
