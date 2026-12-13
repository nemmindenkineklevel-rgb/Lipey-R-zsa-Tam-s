package hu.civilosszefogas.ugykezelo

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.civilosszefogas.ugykezelo.data.LocalRepository
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.sync.*
import hu.civilosszefogas.ugykezelo.security.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SyncDeviceTest {
    @Test fun largeKeystoreCipherAuthenticatesAcrossProviderChunkBoundaries() {
        val cipher = AesLocalCipher(DeviceKey::load)
        listOf(16, 65520, 65536, 65537, 262144, 1048576).forEach { size ->
            val bytes = ByteArray(size) { (it % 211).toByte() }
            val encrypted = cipher.encrypt(bytes)
            assertEquals("Titkosított hossz: $size", size + 28, encrypted.size)
            assertArrayEquals("Titkosítási körút: $size", bytes, cipher.decrypt(encrypted))
            encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
            assertTrue("A sérült blokk nem fogadható el: $size", runCatching { cipher.decrypt(encrypted) }.isFailure)
        }
    }
    @Test fun realAndroidKeystoreSqliteAndTcpExchangePreserveDataAndConflicts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val names = List(3) { "sync-device-${UUID.randomUUID()}.db" }
        val repos = names.map { LocalRepository(context, databaseName = it) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val host = LocalSync(repos[0], context.cacheDir, scope, true)
        val guest = LocalSync(repos[1], context.cacheDir, scope, true)
        val archive = File.createTempFile("native-sync-test-", ".zip", context.cacheDir)
        suspend fun wait(s: LocalSync, predicate: (SyncUiState) -> Boolean) = withTimeout(120000) { s.state.first(predicate) }
        try {
            repos.forEach { it.load() }
            val a = repos[0]; val b = repos[1]; val c = repos[2]
            a.saveMember(Member(name = "Natív tag", phone = "+36301112233"))
            val bytes = ByteArray(512 * 1024) { (it % 211).toByte() }
            val attachment = Attachment(name = "natív.pdf", mime = "application/pdf", size = bytes.size)
            b.addDocument(attachment, bytes); b.saveRecord(CaseRecord(title = "Natív ügy", attachments = listOf(attachment)))
            b.saveSettings(b.snapshot.value.settings.copy(theme = ThemeMode.DARK))
            host.host("127.0.0.1"); guest.join(wait(host) { it.pairing != null }.pairing!!)
            val approval = wait(host) { it.approval }; assertEquals(approval.code, wait(guest) { it.code != null }.code)
            assertTrue(a.snapshot.value.records.isEmpty()); assertTrue(b.snapshot.value.members.isEmpty())
            host.approve(true)
            val result = wait(host) { !it.active }; assertTrue(result.message, result.success)
            val resultB = wait(guest) { !it.active }; assertTrue(resultB.message, resultB.success)
            assertArrayEquals(bytes, a.document(attachment.id)); assertEquals(ThemeMode.DARK, b.snapshot.value.settings.theme)
            a.exportSync(archive); c.importSync(archive)
            a.saveRecord(a.snapshot.value.records.single().copy(title = "A szerkesztés"))
            c.saveRecord(c.snapshot.value.records.single().copy(title = "C szerkesztés"))
            c.exportSync(archive); a.importSync(archive); assertEquals(1, a.syncConflicts.value.size)
            val conflict = a.syncConflicts.value.single(); a.resolveSync(conflict.entry.key, conflict.entry.versions.single { it.body!!.contains("C szerkesztés") }.fingerprint)
            a.exportSync(archive); b.importSync(archive); c.importSync(archive)
            repos.forEach { assertEquals("C szerkesztés", it.snapshot.value.records.single().title); assertTrue(it.syncConflicts.value.isEmpty()) }
            a.deleteRecord(a.snapshot.value.records.single().id); a.exportSync(archive); b.importSync(archive)
            c.exportSync(archive); b.importSync(archive); assertTrue(b.snapshot.value.records.isEmpty())
        } finally { host.stop(); guest.stop(); scope.cancel(); repos.forEach { it.close() }; names.forEach { context.deleteDatabase(it) }; archive.delete() }
    }
}
