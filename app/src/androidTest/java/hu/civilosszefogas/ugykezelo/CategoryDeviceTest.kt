package hu.civilosszefogas.ugykezelo

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.civilosszefogas.ugykezelo.data.LocalRepository
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CategoryDeviceTest {
    @Test fun categoryReassignmentAndBackupPersistWithRealAndroidStorage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "category-device-${UUID.randomUUID()}.db"
        var repo = LocalRepository(context, databaseName = name)
        try {
            repo.load()
            val bytes = "%PDF-1.4\nMegőrzendő irat".toByteArray()
            val document = Attachment(name = "irat.pdf", mime = "application/pdf", size = bytes.size)
            repo.addDocument(document, bytes)
            repo.saveRecord(CaseRecord(title = "Átsorolandó ügy", category = Category.SECURITY,
                attachments = listOf(document), description = "Megőrzendő leírás"))
            val original = repo.snapshot.value.records.single()
            repo.saveSettings(repo.snapshot.value.settings.copy(categories = repo.snapshot.value.settings.categories.filterNot { it.id == "SECURITY" }), mapOf("SECURITY" to "OTHER"))
            repo.close(); repo = LocalRepository(context, databaseName = name); repo.load()
            val moved = repo.snapshot.value.records.single()
            assertEquals(original.copy(category = Category.OTHER, categoryKey = "OTHER", updatedAt = moved.updatedAt), moved)
            assertArrayEquals(bytes, repo.document(document.id))
            val backup = ByteArrayOutputStream(); repo.backup(backup, "kategoriak-123".toCharArray())
            repo.restore(backup.toByteArray().inputStream(), "kategoriak-123".toCharArray())
            assertEquals(moved, repo.snapshot.value.records.single())
            assertFalse(repo.snapshot.value.settings.categories.any { it.id == "SECURITY" })
            assertArrayEquals(bytes, repo.document(document.id))
        } finally { repo.close(); context.deleteDatabase(name) }
    }
}
