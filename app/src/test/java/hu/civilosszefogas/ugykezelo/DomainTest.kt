package hu.civilosszefogas.ugykezelo

import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.security.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.spec.SecretKeySpec

class DomainTest {
    private val member = Member(name = "Minta Márton", phone = "+36 30 123 4567", email = "minta@example.org", notes = "TITKOS TAGMEGJEGYZÉS")
    @Test fun publicSummaryNeverSelectsPrivateFields() {
        val r = CaseRecord(title = "Új gyalogátkelő", description = "TITKOS BELSŐ LEÍRÁS", memberIds = listOf(member.id), publicSummary = "A munka elindult.")
        val summary = PublicExport.summary(r, listOf(member))
        assertTrue(summary.contains("A munka elindult.")); assertFalse(summary.contains("TITKOS"))
        assertFalse(summary.contains(member.name)); assertFalse(summary.contains(member.phone)); assertFalse(summary.contains(member.email)); assertFalse(summary.contains(member.id))
    }
    @Test fun knownPersonalValuesAreRedactedWhenCopiedIntoPublicFields() {
        val r = CaseRecord(title = "Egyeztetés Minta Márton részvételével", publicSummary = "minta@example.org, 06-30-123-4567 és +36 30 123 4567")
        val result = PublicExport.summary(r, listOf(member))
        assertFalse(result.contains(member.name)); assertFalse(result.contains(member.email)); assertFalse(result.contains("123"))
    }
    @Test fun caseCsvContainsNoInternalTextOrAssignments() {
        val r = CaseRecord(title = "Közös ügy", description = "BELSŐ MEGJEGYZÉS", memberIds = listOf(member.id))
        val csv = PublicExport.recordsCsv(Snapshot(listOf(r), listOf(member)))
        assertTrue(csv.startsWith("\uFEFF")); assertFalse(csv.contains("BELSŐ")); assertFalse(csv.contains(member.id)); assertFalse(csv.contains(member.name))
    }
    @Test fun csvQuotesNewlinesAndNeutralizesSpreadsheetFormulas() {
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", PublicExport.csvCell("=HYPERLINK(\"x\")"))
        assertEquals("\"'+36301234567\"", PublicExport.csvCell("+36301234567"))
        assertEquals("\"első;\r\nmásodik\"", PublicExport.csvCell("első;\r\nmásodik"))
        assertTrue(PublicExport.csvCell("  @SUM(A1)").startsWith("\"'"))
    }
    @Test fun authorizedMemberExportIncludesAllRequestedFields() {
        val csv = PublicExport.membersCsv(listOf(member.copy(residence = "Mintaváros", role = "Szervező", active = false)))
        assertTrue(csv.contains(member.name)); assertTrue(csv.contains(member.email)); assertTrue(csv.contains("Mintaváros")); assertTrue(csv.contains("Szervező")); assertTrue(csv.contains("Inaktív")); assertTrue(csv.contains("TITKOS TAGMEGJEGYZÉS"))
    }
    @Test fun accentInsensitiveSearchCombinesWithStatusAndCategory() {
        val r = CaseRecord(title = "HÉV átjáró", location = "Másik település", category = Category.TRANSPORT, status = Status.IN_PROGRESS)
        assertEquals(listOf(r), filterRecords(listOf(r), RecordFilter(query = "hev atjaro", category = Category.TRANSPORT, status = Status.IN_PROGRESS)))
        assertTrue(filterRecords(listOf(r), RecordFilter(category = Category.SECURITY)).isEmpty())
    }
    @Test fun overdueFilterExcludesClosedAndUnscheduledRecords() {
        val open = CaseRecord(title = "Elmaradt", deadline = "2026-10-20")
        val closed = open.copy(id = "different", status = Status.CLOSED)
        assertEquals(listOf(open), filterRecords(listOf(open, closed, CaseRecord(title = "Nincs határidő")), RecordFilter(overdueOnly = true), "2026-10-21"))
    }
    @Test fun allRecordTypesAndPrioritiesAreFilterable() {
        val event = CaseRecord(title = "Program", kind = RecordKind.EVENT, priority = Priority.HIGH, memberIds = listOf(member.id))
        assertEquals(listOf(event), filterRecords(listOf(event, CaseRecord(title = "Ügy")), RecordFilter(kind = RecordKind.EVENT, priority = Priority.HIGH, memberId = member.id)))
        assertEquals(7, Category.entries.size)
    }
    @Test fun invalidUserInputIsRejected() {
        assertNotNull(validateRecord(CaseRecord()))
        assertNotNull(validateRecord(CaseRecord(title = "Ügy", date = "2026-02-31")))
        assertNotNull(validateMember(Member(name = "Teszt", email = "hibás")))
        assertNotNull(validateMember(Member(name = "Teszt", phone = "123")))
        assertNull(validateMember(Member(name = "Csak Név")))
        assertNull(validateRecord(CaseRecord(title = "Más település ügye", location = "Pécs")))
    }
    @Test fun localEncryptionIsRandomizedAuthenticatedAndReversible() {
        val cipher = AesLocalCipher { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        val bytes = "Személyes adat".toByteArray()
        val first = cipher.encrypt(bytes); val second = cipher.encrypt(bytes)
        assertFalse(first.contentEquals(second)); assertArrayEquals(bytes, cipher.decrypt(first))
        first[first.lastIndex] = (first.last().toInt() xor 1).toByte()
        assertTrue(runCatching { cipher.decrypt(first) }.isFailure)
    }
    private fun backup(): ByteArray = ByteArrayOutputStream().also { BackupCrypto.encrypt(ByteArrayInputStream("Mentés őűá".toByteArray()), it, "teszt-jelszo-123".toCharArray()) }.toByteArray()
    @Test fun encryptedBackupRoundTripsHungarianText() {
        val out = ByteArrayOutputStream(); BackupCrypto.decrypt(ByteArrayInputStream(backup()), out, "teszt-jelszo-123".toCharArray())
        assertEquals("Mentés őűá", out.toString("UTF-8"))
    }
    @Test fun wrongBackupPasswordIsRejected() { assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(backup()), ByteArrayOutputStream(), "rossz-jelszo".toCharArray()) }.isFailure) }
    @Test fun tamperedAndTruncatedBackupsAreRejected() {
        val bytes = backup(); bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(bytes), ByteArrayOutputStream(), "teszt-jelszo-123".toCharArray()) }.isFailure)
        assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(bytes.copyOf(20)), ByteArrayOutputStream(), "teszt-jelszo-123".toCharArray()) }.isFailure)
    }
    @Test fun weakBackupPasswordIsRejected() { assertTrue(runCatching { BackupCrypto.encrypt(ByteArrayInputStream(byteArrayOf(1)), ByteArrayOutputStream(), "short".toCharArray()) }.isFailure) }
    @Test fun multiChunkBackupRejectsTruncationReorderingAndAppendedBytes() {
        val original = ByteArray(180000) { (it % 251).toByte() }
        val encoded = ByteArrayOutputStream().also { BackupCrypto.encrypt(ByteArrayInputStream(original), it, "chunk-test-123".toCharArray()) }.toByteArray()
        val decoded = ByteArrayOutputStream(); BackupCrypto.decrypt(ByteArrayInputStream(encoded), decoded, "chunk-test-123".toCharArray())
        assertArrayEquals(original, decoded.toByteArray())
        assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(encoded.copyOf(encoded.size - 20)), ByteArrayOutputStream(), "chunk-test-123".toCharArray()) }.isFailure)
        assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(encoded + byteArrayOf(1)), ByteArrayOutputStream(), "chunk-test-123".toCharArray()) }.isFailure)
        val swapped = encoded.copyOf(); val blockSize = 65536 + 20
        System.arraycopy(encoded, 36 + blockSize, swapped, 36, blockSize)
        System.arraycopy(encoded, 36, swapped, 36 + blockSize, blockSize)
        assertTrue(runCatching { BackupCrypto.decrypt(ByteArrayInputStream(swapped), ByteArrayOutputStream(), "chunk-test-123".toCharArray()) }.isFailure)
    }
}
