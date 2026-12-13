package hu.civilosszefogas.ugykezelo.data

import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.io.OutputStream
import java.io.File
import hu.civilosszefogas.ugykezelo.sync.*

/** Repository boundary for a future authenticated multi-user data source. */
interface Repository {
    val snapshot: StateFlow<Snapshot>
    suspend fun load()
    suspend fun saveRecord(record: CaseRecord)
    suspend fun saveMember(member: Member)
    suspend fun deleteRecord(id: String)
    suspend fun deleteMember(id: String)
    suspend fun addPhoto(bytes: ByteArray): String
    suspend fun photo(id: String): ByteArray?
    suspend fun cleanOrphanPhotos()
    suspend fun saveSettings(settings: AppSettings, categoryReassignments: Map<String, String> = emptyMap())
    suspend fun addDocument(attachment: Attachment, bytes: ByteArray)
    suspend fun document(id: String): ByteArray?
    suspend fun backup(output: OutputStream, password: CharArray)
    suspend fun restore(input: InputStream, password: CharArray)
    val syncConflicts: StateFlow<List<SyncConflict>>
    val syncWarnings: StateFlow<List<String>>
    suspend fun exportSync(file: File)
    suspend fun importSync(file: File): SyncResult
    suspend fun resolveSync(key: String, fingerprint: String)
}
