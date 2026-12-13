package hu.civilosszefogas.ugykezelo

import android.app.Application
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.security.*
import hu.civilosszefogas.ugykezelo.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.json.JSONObject
import java.io.*
import java.net.Socket
import java.util.UUID
import java.util.zip.*
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SyncTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val cipher = AesLocalCipher { SecretKeySpec(ByteArray(32) { 19 }, "AES") }
    private val repositories = mutableListOf<Pair<LocalRepository, String>>()
    private val files = mutableListOf<File>()
    private val sessions = mutableListOf<LocalSync>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private suspend fun repo(): LocalRepository {
        val name = "sync-${UUID.randomUUID()}.db"
        return LocalRepository(context, cipher, name).also { it.load(); repositories += it to name }
    }
    private fun file() = File.createTempFile("sync-test-", ".zip", context.cacheDir).also(files::add)
    private suspend fun copy(from: LocalRepository, to: LocalRepository) { val f = file(); from.exportSync(f); to.importSync(f) }
    private suspend fun both(a: LocalRepository, b: LocalRepository) { copy(a, b); copy(b, a) }
    @After fun cleanup() { sessions.forEach(LocalSync::stop); scope.cancel(); repositories.forEach { it.first.close(); context.deleteDatabase(it.second) }; files.forEach { it.delete() } }
    @Test fun separateEntitiesAndAttachmentsMergeBothWaysWithoutOverwritingLocalPreferences() = runBlocking {
        val a = repo(); val b = repo()
        val member = Member(name = "Tag", phone = "+36301234567", email = "tag@example.org", notes = "belső")
        a.saveMember(member)
        val bytes = "%PDF-1.4 teszt melléklet".toByteArray(); val doc = Attachment(name = "irat.pdf", mime = "application/pdf", size = bytes.size)
        val photo = a.addPhoto(byteArrayOf(-1, -40, 2, 3, -1, -39)); a.addDocument(doc, bytes)
        a.saveRecord(CaseRecord(title = "A ügy", memberIds = listOf(member.id), photoIds = listOf(photo), attachments = listOf(doc), updates = listOf(CaseUpdate(text = "Szemle"))))
        a.saveSettings(a.snapshot.value.settings.copy(organization = "Közös szervezet", theme = ThemeMode.DARK, currentMemberId = member.id))
        b.saveRecord(CaseRecord(title = "B ügy")); b.saveSettings(b.snapshot.value.settings.copy(theme = ThemeMode.LIGHT, reminders = true))
        both(a, b)
        assertEquals(a.snapshot.value.records.toSet(), b.snapshot.value.records.toSet()); assertEquals(2, a.snapshot.value.records.size)
        assertEquals(a.snapshot.value.members, b.snapshot.value.members)
        assertEquals("Közös szervezet", b.snapshot.value.settings.organization)
        assertEquals(ThemeMode.LIGHT, b.snapshot.value.settings.theme); assertTrue(b.snapshot.value.settings.reminders)
        assertEquals("", b.snapshot.value.settings.currentMemberId); assertEquals(member.id, a.snapshot.value.settings.currentMemberId)
        assertEquals(ThemeMode.DARK, a.snapshot.value.settings.theme)
        assertArrayEquals(bytes, b.document(doc.id)); assertArrayEquals(a.photo(photo), b.photo(photo)); assertTrue(b.syncConflicts.value.isEmpty())
    }
    @Test fun concurrentEditsRetainBothVersionsAndResolutionPropagatesAcrossThreeReplicas() = runBlocking {
        val a = repo(); val b = repo(); val c = repo()
        a.saveRecord(CaseRecord(title = "Alap")); both(a, b); both(a, c)
        a.saveRecord(a.snapshot.value.records.single().copy(title = "A változat"))
        b.saveRecord(b.snapshot.value.records.single().copy(title = "B változat"))
        both(a, b); both(a, c)
        assertEquals(1, a.syncConflicts.value.size); assertEquals(1, b.syncConflicts.value.size); assertEquals(1, c.syncConflicts.value.size)
        assertEquals(2, a.syncConflicts.value.single().entry.versions.size)
        val conflict = a.syncConflicts.value.single(); val chosen = conflict.entry.versions.single { it.body!!.contains("B változat") }
        a.resolveSync(conflict.entry.key, chosen.fingerprint)
        both(a, b); both(a, c)
        listOf(a,b,c).forEach { assertTrue(it.syncConflicts.value.isEmpty()); assertEquals("B változat", it.snapshot.value.records.single().title) }
        both(b, c); assertTrue(c.syncConflicts.value.isEmpty())
    }
    @Test fun deletionSurvivesStaleReplicaAndReopen() = runBlocking {
        val a = repo(); val b = repo(); val c = repo()
        val m = Member(name = "Törlendő tag"); a.saveMember(m); a.saveRecord(CaseRecord(title = "Törlendő", memberIds = listOf(m.id)))
        both(a, b); both(a, c)
        a.deleteRecord(a.snapshot.value.records.single().id); a.deleteMember(m.id)
        both(a, b); both(a, c); both(c, b); a.load()
        listOf(a,b,c).forEach { assertTrue(it.snapshot.value.records.isEmpty()); assertTrue(it.snapshot.value.members.isEmpty()); assertTrue(it.syncConflicts.value.isEmpty()) }
    }
    @Test fun concurrentDeleteAndEditBecomesExplicitConflictNotSilentLoss() = runBlocking {
        val a = repo(); val b = repo(); a.saveRecord(CaseRecord(title = "Alap")); both(a,b)
        a.deleteRecord(a.snapshot.value.records.single().id)
        b.saveRecord(b.snapshot.value.records.single().copy(description = "Új fontos adat")); both(a,b)
        assertEquals("Új fontos adat", a.snapshot.value.records.single().description)
        val conflict = a.syncConflicts.value.single(); assertTrue(conflict.entry.versions.any { it.body == null })
        a.resolveSync(conflict.entry.key, conflict.entry.versions.single { it.body == null }.fingerprint); both(a,b)
        assertTrue(b.snapshot.value.records.isEmpty()); assertTrue(b.syncConflicts.value.isEmpty())
    }
    @Test fun conflictingAttachmentsSurviveCleanupAndEncryptedBackupRestore() = runBlocking {
        val a = repo(); val b = repo(); a.saveRecord(CaseRecord(title = "Alap")); both(a,b)
        val pa = a.addPhoto(byteArrayOf(-1,-40,1,-1,-39)); val pb = b.addPhoto(byteArrayOf(-1,-40,2,-1,-39))
        a.saveRecord(a.snapshot.value.records.single().copy(photoIds = listOf(pa)))
        b.saveRecord(b.snapshot.value.records.single().copy(photoIds = listOf(pb))); both(a,b)
        a.cleanOrphanPhotos(); assertNotNull(a.photo(pa)); assertNotNull(a.photo(pb))
        val output = ByteArrayOutputStream(); a.backup(output, "teszt-123".toCharArray())
        val restored = repo(); restored.restore(output.toByteArray().inputStream(), "teszt-123".toCharArray())
        assertEquals(1, restored.syncConflicts.value.size); assertNotNull(restored.photo(pa)); assertNotNull(restored.photo(pb))
        val conflict = restored.syncConflicts.value.single()
        restored.resolveSync(conflict.entry.key, conflict.entry.versions.single { it.body!!.contains(pa) }.fingerprint)
        both(restored,b); assertEquals(listOf(pa), b.snapshot.value.records.single().photoIds); assertNull(b.photo(pb))
    }
    @Test fun restoredDeviceDoesNotCloneWriterIdentity() = runBlocking {
        val a = repo(); a.saveMember(Member(name = "Tag")); val out = ByteArrayOutputStream(); a.backup(out, "teszt-123".toCharArray())
        val b = repo(); b.restore(out.toByteArray().inputStream(), "teszt-123".toCharArray())
        a.saveMember(a.snapshot.value.members.single().copy(notes = "A")); b.saveMember(b.snapshot.value.members.single().copy(notes = "B"))
        both(a,b); assertEquals(2, b.syncConflicts.value.single().entry.versions.size)
    }
    @Test fun categoryDeletionAndConcurrentNewCaseNeverDropsCase() = runBlocking {
        val a = repo(); val b = repo(); both(a,b)
        a.saveSettings(a.snapshot.value.settings.copy(categories = a.snapshot.value.settings.categories.filterNot { it.id == "SECURITY" }))
        b.saveRecord(CaseRecord(title = "Új ügy régi kategóriában", category = Category.SECURITY)); both(a,b)
        assertEquals(1, a.snapshot.value.records.size); assertTrue(a.snapshot.value.settings.categories.any { it.id == "SECURITY" && it.hidden })
        assertFalse(a.syncWarnings.value.isEmpty())
        a.saveSettings(a.snapshot.value.settings.copy(categories = a.snapshot.value.settings.categories.filterNot { it.id == "SECURITY" }), mapOf("SECURITY" to "OTHER")); both(a,b)
        assertEquals("OTHER", b.snapshot.value.records.single().categoryId); assertTrue(b.syncWarnings.value.isEmpty())
    }
    @Test fun concurrentAssignmentToDeletedMemberProducesReviewWarningAndValidBackup() = runBlocking {
        val a = repo(); val b = repo(); val m = Member(name = "Tag"); a.saveMember(m); both(a,b)
        a.deleteMember(m.id); b.saveRecord(CaseRecord(title = "Új hozzárendelés", memberIds = listOf(m.id))); both(a,b)
        assertTrue(a.snapshot.value.members.isEmpty()); assertTrue(a.snapshot.value.records.single().memberIds.isEmpty()); assertFalse(a.syncWarnings.value.isEmpty())
        val backup = ByteArrayOutputStream(); a.backup(backup, "teszt-123".toCharArray()); val c = repo(); c.restore(backup.toByteArray().inputStream(), "teszt-123".toCharArray())
        assertFalse(c.syncWarnings.value.isEmpty())
    }
    @Test fun corruptedOrMissingAttachmentRollsBackEverything() = runBlocking {
        val a = repo(); val b = repo(); b.saveMember(Member(name = "Megőrzendő"))
        val p = a.addPhoto(byteArrayOf(-1,-40,1,-1,-39)); a.saveRecord(CaseRecord(title = "Érkező", photoIds = listOf(p)))
        val original = file(); a.exportSync(original); val bad = file()
        ZipFile(original).use { zip -> ZipOutputStream(bad.outputStream()).use { out ->
            zip.entries().asSequence().forEach { e -> out.putNextEntry(ZipEntry(e.name)); out.write(if(e.name.startsWith("photos/")) byteArrayOf(-1,-40,99,-1,-39) else zip.getInputStream(e).readBytes()); out.closeEntry() }
        } }
        assertTrue(runCatching { b.importSync(bad) }.isFailure); assertEquals("Megőrzendő", b.snapshot.value.members.single().name); assertTrue(b.snapshot.value.records.isEmpty()); assertNull(b.photo(p))
    }
    @Test fun matchingIdentityWithDifferentAttachmentBytesIsRejected() = runBlocking {
        val a = repo(); val b = repo(); val id = UUID.randomUUID().toString()
        val doc = Attachment(id = id, name = "a.pdf", mime = "application/pdf", size = 4)
        a.addDocument(doc, byteArrayOf(1,2,3,4)); a.saveRecord(CaseRecord(title = "A", attachments = listOf(doc)))
        b.addDocument(doc, byteArrayOf(5,6,7,8)); b.saveRecord(CaseRecord(title = "B", attachments = listOf(doc)))
        assertTrue(runCatching { copy(a,b) }.isFailure); assertEquals("B", b.snapshot.value.records.single().title); assertArrayEquals(byteArrayOf(5,6,7,8), b.document(id))
    }
    @Test fun mergeIsCommutativeAssociativeIdempotentAndDoesNotUseWallClock() {
        val m = Member(name = "Alap", updatedAt = 1); val root = SyncModel.initial("member", m.id, JsonCodec.member(m))
        val actors = List(3) { UUID.randomUUID().toString() }
        val a = SyncModel.edited(root, JsonCodec.member(m.copy(notes = "A", updatedAt = 999999999999)), actors[0])
        val b = SyncModel.edited(root, JsonCodec.member(m.copy(notes = "B", updatedAt = 0)), actors[1])
        val c = SyncModel.edited(root, null, actors[2])
        fun norm(e: SyncEntry) = SyncModel.canonical(SyncModel.json(e))
        assertEquals(norm(SyncModel.merge(a,b)), norm(SyncModel.merge(b,a)))
        assertEquals(norm(SyncModel.merge(SyncModel.merge(a,b),c)), norm(SyncModel.merge(a,SyncModel.merge(b,c))))
        assertEquals(norm(SyncModel.merge(a,a)), norm(a))
        assertEquals(3, SyncModel.merge(SyncModel.merge(a,b),c).versions.size)
        val resolved = SyncModel.edited(SyncModel.merge(a,b), JsonCodec.member(m.copy(notes = "Döntés")), actors[0])
        assertEquals(norm(resolved), norm(SyncModel.merge(resolved,a)))
    }
    @Test fun pairingRejectsPublicHostsDnsAndWeakTokens() {
        listOf("SZU1|8.8.8.8|9999|" + "a".repeat(64), "SZU1|example.org|9999|" + "a".repeat(64), "SZU1|192.168.1.1|9999|123456", "SZU1|127.0.0.1|9999|" + "a".repeat(64)).forEach { assertTrue(runCatching { Pairing.parse(it) }.isFailure) }
        val valid = "SZU1|192.168.43.1|23456|" + "a".repeat(64); assertEquals(valid, Pairing.parse(valid).encode())
    }
    @Test fun generatedQrCanBeDecodedWithoutNetworkOrExternalScanner() {
        val text = Pairing("192.168.43.1", 23456, ByteArray(32) { it.toByte() }).encode()
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640)
        val pixels = IntArray(640 * 640) { if(matrix[it % 640, it / 640]) -16777216 else -1 }
        val source = com.google.zxing.RGBLuminanceSource(640, 640, pixels)
        val result = com.google.zxing.MultiFormatReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source)))
        assertEquals(text, result.text); assertEquals(text, Pairing.parse(result.text).encode())
    }
    @Test fun chunkedLocalCipherRemainsCompatibleWithExistingSingleShotRecords() {
        val key = SecretKeySpec(ByteArray(32) { 19 }, "AES")
        val bytes = ByteArray(300000) { (it % 211).toByte() }
        val old = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply { init(javax.crypto.Cipher.ENCRYPT_MODE, key) }
        val legacy = old.iv + old.doFinal(bytes)
        assertArrayEquals(bytes, cipher.decrypt(legacy))
        val newer = cipher.encrypt(bytes)
        val oldReader = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply { init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, newer.copyOfRange(0,12))) }
        assertArrayEquals(bytes, oldReader.doFinal(newer.copyOfRange(12,newer.size)))
    }
    private fun session(r: Repository) = LocalSync(r, context.cacheDir, scope, allowLoopback = true).also(sessions::add)
    private suspend fun waitFor(s: LocalSync, predicate: (SyncUiState) -> Boolean): SyncUiState = withTimeout(30000) { s.state.first(predicate) }
    @Test fun authenticatedSocketExchangeTransfersBothDirectionsAndCanBeRepeated() = runBlocking {
        val a = repo(); val b = repo(); a.saveMember(Member(name = "A tag")); b.saveRecord(CaseRecord(title = "B ügy"))
        val host = session(a); val guest = session(b)
        repeat(2) {
            host.host("127.0.0.1"); val pairing = waitFor(host) { it.pairing != null }.pairing!!; guest.join(pairing)
            val approval = waitFor(host) { it.approval }; val joining = waitFor(guest) { it.code != null }
            assertEquals(approval.code, joining.code); assertTrue(b.snapshot.value.members.isEmpty() || it > 0)
            host.approve(true)
            val h = waitFor(host) { !it.active }; val g = waitFor(guest) { !it.active }
            assertTrue(h.message, h.success); assertTrue(g.message, g.success)
            assertEquals(a.snapshot.value.records, b.snapshot.value.records); assertEquals(a.snapshot.value.members, b.snapshot.value.members)
        }
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("local-sync-") })
    }
    @Test fun wrongPairingSecretAndHostRejectionNeverTransferData() = runBlocking {
        val a = repo(); val b = repo(); a.saveMember(Member(name = "Titkos"))
        val host = session(a); val guest = session(b)
        host.host("127.0.0.1"); val original = Pairing.parse(waitFor(host) { it.pairing != null }.pairing!!, true)
        guest.join(original.copy(secret = ByteArray(32) { 55 }).encode())
        assertFalse(waitFor(host) { !it.active }.success); assertFalse(waitFor(guest) { !it.active }.success); assertTrue(b.snapshot.value.members.isEmpty())
        host.host("127.0.0.1"); guest.join(waitFor(host) { it.pairing != null }.pairing!!)
        waitFor(host) { it.approval }; host.approve(false)
        assertFalse(waitFor(host) { !it.active }.success); assertFalse(waitFor(guest) { !it.active }.success); assertTrue(b.snapshot.value.members.isEmpty())
    }
    @Test fun stopClosesListenerAndRetryStartsWithNewToken() = runBlocking {
        val host = session(repo()); host.host("127.0.0.1"); val first = Pairing.parse(waitFor(host) { it.pairing != null }.pairing!!, true)
        host.stopAndWait(); assertFalse(host.state.value.active)
        assertTrue(runCatching { Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", first.port), 500) } }.isFailure)
        host.host("127.0.0.1"); val second = Pairing.parse(waitFor(host) { it.pairing != null }.pairing!!, true)
        assertFalse(first.secret.contentEquals(second.secret)); host.stop()
    }
    @Test fun immediateStopNeverLeavesAnUnstartedSessionBusy() = runBlocking {
        val host = session(repo())
        repeat(20) { host.host("127.0.0.1"); host.stopAndWait(); assertFalse(host.state.value.active) }
    }
    @Test fun interruptedReturnLegCanBeRetriedWithoutDuplicatesOrLosingEitherSide() = runBlocking {
        val a = repo(); val b = repo(); a.saveMember(Member(name = "A")); b.saveRecord(CaseRecord(title = "B"))
        val host = session(a)
        val failingGuest = session(object : Repository by b { override suspend fun importSync(file: File): SyncResult = throw IOException("Szimulált megszakítás az átvétel előtt") })
        host.host("127.0.0.1"); failingGuest.join(waitFor(host) { it.pairing != null }.pairing!!)
        waitFor(host) { it.approval }; host.approve(true)
        assertFalse(waitFor(failingGuest) { !it.active }.success); assertFalse(waitFor(host) { !it.active }.success)
        assertEquals(1, a.snapshot.value.records.size); assertTrue(b.snapshot.value.members.isEmpty())
        val guest = session(b); host.host("127.0.0.1"); guest.join(waitFor(host) { it.pairing != null }.pairing!!)
        waitFor(host) { it.approval }; host.approve(true)
        assertTrue(waitFor(host) { !it.active }.success); assertTrue(waitFor(guest) { !it.active }.success)
        assertEquals(1, a.snapshot.value.records.size); assertEquals(1, b.snapshot.value.members.size); assertTrue(b.syncConflicts.value.isEmpty())
    }
    @Test fun authenticatedButCorruptedNetworkArchiveIsNotApplied() = runBlocking {
        val a = repo(); a.saveMember(Member(name = "Megőrzendő")); val host = session(a)
        host.host("127.0.0.1"); val pairing = Pairing.parse(waitFor(host) { it.pairing != null }.pairing!!, true)
        withContext(Dispatchers.IO) {
            Socket("127.0.0.1", pairing.port).use { socket ->
                socket.soTimeout = 5000
                val input = DataInputStream(socket.getInputStream()); val output = DataOutputStream(socket.getOutputStream())
                assertEquals("SZU-SYNC-1", input.readUTF()); val serverNonce = ByteArray(32).also(input::readFully); val clientNonce = ByteArray(32) { 29 }
                output.write(clientNonce); output.write(LocalSync.mac(pairing.secret, "client", serverNonce, clientNonce)); output.flush()
                val proof = ByteArray(32).also(input::readFully); assertArrayEquals(LocalSync.mac(pairing.secret,"server",serverNonce,clientNonce),proof)
                waitFor(host) { it.approval }; host.approve(true); input.readFully(ByteArray(32))
                val key = LocalSync.mac(pairing.secret,"session",serverNonce,clientNonce)
                val password = LocalSync.mac(key,"to-host").joinToString("") { "%02x".format(it) }.toCharArray()
                val encoded = ByteArrayOutputStream().also { BackupCrypto.encrypt("nem archívum".byteInputStream(), it, password) }.toByteArray()
                encoded[encoded.lastIndex] = (encoded.last().toInt() xor 1).toByte()
                output.writeLong(encoded.size.toLong()); output.write(encoded); output.flush()
                assertFalse(waitFor(host) { !it.active }.success)
            }
        }
        assertEquals("Megőrzendő", a.snapshot.value.members.single().name); assertTrue(a.snapshot.value.records.isEmpty())
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("local-sync-") })
    }
    @Test fun sharedSettingsConflictDoesNotPreventLocalThemeChangeAndNeedsExplicitChoice() = runBlocking {
        val a = repo(); val b = repo(); both(a,b)
        a.saveSettings(a.snapshot.value.settings.copy(organization = "A szervezet")); b.saveSettings(b.snapshot.value.settings.copy(organization = "B szervezet")); both(a,b)
        assertEquals(1, a.syncConflicts.value.size)
        a.saveSettings(a.snapshot.value.settings.copy(theme = ThemeMode.DARK)); assertEquals(1, a.syncConflicts.value.size)
        assertTrue(runCatching { a.saveSettings(a.snapshot.value.settings.copy(organization = "Nem jóváhagyott")) }.isFailure)
        val conflict = a.syncConflicts.value.single(); a.resolveSync(conflict.entry.key, conflict.entry.versions.single { it.body!!.contains("B szervezet") }.fingerprint)
        both(a,b); assertEquals("B szervezet", b.snapshot.value.settings.organization); assertEquals(ThemeMode.DARK, a.snapshot.value.settings.theme)
    }
    @Test fun legacyBackupGetsStableBaselinesAndNewPhoneDefaultsDoNotConflict() = runBlocking {
        val old = Snapshot(records = listOf(CaseRecord(title = "Régi ügy")), settings = AppSettings(organization = "Meglévő szervezet"))
        val zipped = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("data.json")); zip.write(JsonCodec.snapshot(old).toString().toByteArray()); zip.closeEntry()
        } }.toByteArray()
        val encrypted = ByteArrayOutputStream().also { BackupCrypto.encrypt(zipped.inputStream(), it, "teszt-123".toCharArray()) }.toByteArray()
        val a = repo(); val b = repo(); val fresh = repo()
        a.restore(encrypted.inputStream(), "teszt-123".toCharArray()); b.restore(encrypted.inputStream(), "teszt-123".toCharArray())
        both(a,b); both(a,fresh)
        assertEquals("Meglévő szervezet", fresh.snapshot.value.settings.organization)
        listOf(a,b,fresh).forEach { assertTrue(it.syncConflicts.value.isEmpty()); assertEquals(1, it.snapshot.value.records.size) }
    }
    @Test fun individuallyValidLargeVersionsCannotCreateAnOversizedUnreadableConflict() = runBlocking {
        val a = repo(); val b = repo()
        val text = "ő".repeat(8000)
        a.saveRecord(CaseRecord(title = "Nagy ügy", updates = List(700) { CaseUpdate(text = text) }))
        copy(a,b)
        a.saveRecord(a.snapshot.value.records.single().copy(title = "A változat"))
        b.saveRecord(b.snapshot.value.records.single().copy(title = "B változat"))
        val archive = file(); a.exportSync(archive)
        val failure = runCatching { b.importSync(archive) }.exceptionOrNull()
        assertNotNull(failure); assertTrue(failure!!.message.orEmpty().contains("20 MB"))
        b.load(); assertEquals("B változat", b.snapshot.value.records.single().title); assertTrue(b.syncConflicts.value.isEmpty())
    }
}
