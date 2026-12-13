package hu.civilosszefogas.ugykezelo.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.security.*
import hu.civilosszefogas.ugykezelo.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.*
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private class CivilDatabase(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entities (id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL, payload BLOB NOT NULL)")
        db.execSQL("CREATE INDEX entity_kind ON entities(kind)")
        db.execSQL("CREATE TABLE photos (id TEXT PRIMARY KEY NOT NULL, payload BLOB NOT NULL)")
        createDocuments(db)
    }
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createDocuments(db)
    }
    private fun createDocuments(db: SQLiteDatabase) { db.execSQL("CREATE TABLE document_chunks (id TEXT NOT NULL, part INTEGER NOT NULL, payload BLOB NOT NULL, PRIMARY KEY(id,part))") }
}

class LocalRepository(private val context: Context, private val cipher: LocalCipher = AesLocalCipher(DeviceKey::load),
    databaseName: String = "civil.db") : Repository {
    private val helper = CivilDatabase(context, databaseName)
    private val mutex = Mutex()
    private val state = MutableStateFlow(Snapshot())
    override val snapshot: StateFlow<Snapshot> = state
    private val conflicts = MutableStateFlow<List<SyncConflict>>(emptyList())
    override val syncConflicts: StateFlow<List<SyncConflict>> = conflicts
    private val warnings = MutableStateFlow<List<String>>(emptyList())
    override val syncWarnings: StateFlow<List<String>> = warnings
    private var tracking = true
    private val db get() = helper.writableDatabase
    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }
    private fun <T> transaction(block: () -> T): T {
        db.beginTransaction()
        return try { val result = block(); db.setTransactionSuccessful(); result } finally { db.endTransaction() }
    }
    private fun write(kind: String, id: String, value: JSONObject) {
        if (tracking && kind in setOf("record", "member", "settings")) track(kind, id, value)
        val values = ContentValues().apply { put("id", id); put("kind", kind); put("payload", cipher.encrypt(value.toString().toByteArray(Charsets.UTF_8))) }
        check(db.insertWithOnConflict("entities", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L) { "Nem sikerült az adat mentése." }
    }
    private fun encryptedPayload(table: String, id: String): ByteArray? {
        val size = db.rawQuery("SELECT length(payload) FROM $table WHERE id=?", arrayOf(id)).use { if (it.moveToFirst()) it.getInt(0) else return null }
        require(size <= 24 * 1024 * 1024) { "Túl nagy helyi rekord." }
        val bytes = ByteArrayOutputStream(size)
        for (offset in 1..size step 262144) db.rawQuery("SELECT substr(payload,?,262144) FROM $table WHERE id=?", arrayOf(offset.toString(), id)).use { check(it.moveToFirst()); bytes.write(it.getBlob(0)) }
        return bytes.toByteArray()
    }
    private fun entities(kind: String): List<JSONObject> {
        val ids = db.query("entities", arrayOf("id"), "kind=?", arrayOf(kind), null, null, null).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
        return ids.map { JSONObject(cipher.decrypt(requireNotNull(encryptedPayload("entities", it))).toString(Charsets.UTF_8)) }
    }
    private fun readSnapshot() = Snapshot(entities("record").map(JsonCodec::record).sortedByDescending { it.updatedAt },
        entities("member").map(JsonCodec::member).sortedBy { normalized(it.name) }, entities("activity").map(JsonCodec::activity).sortedByDescending { it.timestamp },
        entities("settings").firstOrNull()?.let(JsonCodec::settings) ?: AppSettings())
    private fun refresh() {
        state.value = readSnapshot()
        val entries = syncEntries()
        conflicts.value = SyncModel.conflicts(entries)
        warnings.value = if(entries.isEmpty()) emptyList() else SyncModel.project(entries, state.value).warnings
    }
    private fun syncEntries() = entities("syncstate").map(SyncModel::parse)
    private fun rawEntity(id: String) = encryptedPayload("entities", id)?.let { JSONObject(cipher.decrypt(it).toString(Charsets.UTF_8)) }
    private fun replica(): String = rawEntity("sync_device")?.getString("replica") ?: UUID.randomUUID().toString().also {
        write("syncdevice", "sync_device", JSONObject().put("replica", it))
    }
    private fun saveSync(entry: SyncEntry) {
        SyncModel.validate(entry)
        val value = SyncModel.json(entry)
        require(value.toString().toByteArray(Charsets.UTF_8).size <= 24 * 1024 * 1024 - 28) { "Ez az adat túl nagy a helyi változatkövetéshez." }
        write("syncstate", "sync:${entry.key}", value)
    }
    private fun shared(kind: String, value: JSONObject) = if(kind == "settings") SyncModel.shared(JsonCodec.settings(value)) else value
    private fun track(kind: String, id: String, value: JSONObject?) {
        val previous = rawEntity(id)?.let { shared(kind, it) } ?: if(kind == "settings") SyncModel.shared(AppSettings()) else null
        val next = value?.let { shared(kind, it) }
        if (SyncModel.canonical(previous) == SyncModel.canonical(next)) return
        val old = rawEntity("sync:$kind:$id")?.let(SyncModel::parse)
        require(old?.conflict != true) { "Ezen az adaton szinkronütközés van. Előbb válassz változatot az Adatok → Helyi szinkronizálás oldalon." }
        val base = old ?: SyncModel.initial(kind, id, previous ?: requireNotNull(next))
        saveSync(SyncModel.edited(base, next, replica()))
    }
    private fun removeEntity(kind: String, id: String) { track(kind, id, null); db.delete("entities", "id=? AND kind=?", arrayOf(id, kind)) }
    private fun initializeSync() {
        val s = readSnapshot()
        fun init(kind: String, id: String, j: JSONObject) { if(rawEntity("sync:$kind:$id") == null) saveSync(SyncModel.initial(kind, id, j)) }
        init("settings", "app_settings", SyncModel.shared(s.settings))
        s.records.forEach { init("record", it.id, JsonCodec.record(it)) }
        s.members.forEach { init("member", it.id, JsonCodec.member(it)) }
        replica()
    }
    private fun <T> withoutTracking(block: () -> T): T { val before = tracking; tracking = false; return try { block() } finally { tracking = before } }
    private fun materialize(entries: List<SyncEntry>, local: Snapshot = readSnapshot()) {
        val projection = SyncModel.project(entries, local).snapshot
        withoutTracking {
            val removedNames = local.members.filter { old -> projection.members.none { it.id == old.id } }.map { it.name }
            local.activities.filter { activity -> removedNames.any { activity.text.contains(it, ignoreCase = true) } }
                .forEach { db.delete("entities", "id=? AND kind='activity'", arrayOf(it.id)) }
            db.delete("entities", "kind IN ('record','member','settings')", null)
            write("settings", "app_settings", JsonCodec.settings(projection.settings))
            projection.members.forEach { write("member", it.id, JsonCodec.member(it)) }
            projection.records.forEach { write("record", it.id, JsonCodec.record(it)) }
        }
    }
    private fun log(text: String, recordId: String = "") {
        val activity = ActivityEntry(text = text, recordId = recordId)
        write("activity", activity.id, JsonCodec.activity(activity))
        entities("activity").map(JsonCodec::activity).sortedByDescending { it.timestamp }.drop(100).forEach {
            db.delete("entities", "id=? AND kind='activity'", arrayOf(it.id))
        }
    }
    override suspend fun load() = io { transaction { initializeSync() }; refresh() }
    override suspend fun saveSettings(settings: AppSettings, categoryReassignments: Map<String, String>) = io {
        require(validateSettings(settings) == null) { validateSettings(settings) ?: "Hibás beállítás." }
        val before = state.value
        val available = settings.categories.map { it.id }.toSet()
        require(categoryReassignments.all { (source, target) ->
            before.settings.categories.any { it.id == source } && source !in available && target in available
        }) { "Érvénytelen kategória-átsorolás." }
        require(before.records.all { r -> r.categoryId in available || categoryReassignments[r.categoryId] in available }) {
            "A használt kategória törléséhez válassz új kategóriát az ügyeknek."
        }
        require(state.value.members.all { m -> m.roleId.isBlank() || settings.roles.any { it.id == m.roleId } }) { "Használt feladatkör nem törölhető." }
        val removed = before.settings.categories.filter { it.id !in available }
        val now = System.currentTimeMillis()
        transaction {
            before.records.forEach { record ->
                categoryReassignments[record.categoryId]?.let { target ->
                    val moved = record.copy(categoryKey = target,
                        category = Category.entries.firstOrNull { it.name == target } ?: Category.OTHER, updatedAt = now)
                    write("record", moved.id, JsonCodec.record(moved))
                }
            }
            write("settings", "app_settings", JsonCodec.settings(settings))
            removed.forEach { choice ->
                val count = before.records.count { it.categoryId == choice.id }
                val target = settings.categories.firstOrNull { it.id == categoryReassignments[choice.id] }
                log("Kategória törölve: ${choice.label}." + if (count > 0) " $count bejegyzés átsorolva: ${target!!.label}." else "")
            }
            log("Beállítások módosítva.")
        }
        refresh()
    }
    override suspend fun saveRecord(record: CaseRecord) = io {
        require(validateRecord(record) == null) { validateRecord(record) ?: "Hibás ügyadat." }
        require(record.memberIds.all { id -> state.value.members.any { it.id == id } }) { "A kiválasztott tag már nem található." }
        require(record.photoIds.all { readPhoto(it) != null }) { "Egy fénykép nem található. Csatold újra." }
        require(record.attachments.all { readDocument(it.id)?.size == it.size }) { "Egy dokumentum nem található. Csatold újra." }
        require(state.value.settings.categories.any { it.id == record.categoryId }) { "A kategória nem található." }
        val previous = state.value.records.find { it.id == record.id }
        val existing = previous != null
        val history = if (previous == null) listOf(CaseUpdate(text = "Bejegyzés létrehozva.", automatic = true)) else if (record.updates != previous.updates) emptyList() else
            listOf(CaseUpdate(text = if (previous.status != record.status) "Állapot: ${state.value.settings.status(previous.status)} → ${state.value.settings.status(record.status)}" else "Bejegyzés adatai módosítva.", automatic = true))
        val updated = record.copy(title = record.title.trim(), updatedAt = System.currentTimeMillis(), updates = record.updates + history)
        require(validateRecord(updated) == null) { validateRecord(updated) ?: "Hibás ügyadat." }
        transaction {
            write("record", updated.id, JsonCodec.record(updated))
            log((if (existing) "Módosítva: " else "Létrehozva: ") + updated.title, updated.id)
        }
        refresh(); cleanupPhotos()
    }
    override suspend fun saveMember(member: Member) = io {
        require(validateMember(member) == null) { validateMember(member) ?: "Hibás tagadat." }
        val updated = member.copy(name = member.name.trim(), email = member.email.trim(), phone = member.phone.trim(), updatedAt = System.currentTimeMillis())
        transaction {
            write("member", updated.id, JsonCodec.member(updated))
            log((if (state.value.members.any { it.id == member.id }) "Tag módosítva: " else "Új tag: ") + updated.name)
        }
        refresh()
    }
    override suspend fun deleteRecord(id: String) = io {
        val r = state.value.records.firstOrNull { it.id == id } ?: return@io
        transaction { removeEntity("record", id); log("Törölve: " + r.title) }
        refresh(); cleanupPhotos()
    }
    override suspend fun deleteMember(id: String) = io {
        val m = state.value.members.firstOrNull { it.id == id } ?: return@io
        transaction {
            state.value.records.filter { id in it.memberIds }.forEach { r ->
                val updated = r.copy(memberIds = r.memberIds - id, updatedAt = System.currentTimeMillis())
                write("record", r.id, JsonCodec.record(updated))
            }
            removeEntity("member", id)
            if (state.value.settings.currentMemberId == id) write("settings", "app_settings", JsonCodec.settings(state.value.settings.copy(currentMemberId = "")))
            // Remove historical log entries containing this member's name rather than retaining deleted personal data.
            state.value.activities.filter { it.text.contains(m.name, ignoreCase = true) }.forEach { db.delete("entities", "id=?", arrayOf(it.id)) }
            log("Egy tag törölve; a kapcsolódó ügyek megmaradtak.")
        }
        refresh()
    }
    private fun storePhoto(id: String, bytes: ByteArray) {
        require(JsonCodec.validId(id) && bytes.size in 1..MAX_PHOTO_BYTES) { "Túl nagy vagy hibás fénykép." }
        val values = ContentValues().apply { put("id", id); put("payload", cipher.encrypt(bytes)) }
        check(db.insertWithOnConflict("photos", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L) { "A fénykép nem menthető." }
    }
    override suspend fun addPhoto(bytes: ByteArray): String = io { val id = UUID.randomUUID().toString(); storePhoto(id, bytes); id }
    private fun readPhoto(id: String): ByteArray? = encryptedPayload("photos", id)?.let(cipher::decrypt)
    override suspend fun photo(id: String): ByteArray? = io { readPhoto(id) }
    private fun storeDocument(id: String, bytes: ByteArray) {
        require(JsonCodec.validId(id) && bytes.size in 1..Documents.MAX_BYTES) { "Hibás vagy 20 MB-nál nagyobb dokumentum." }
        db.delete("document_chunks", "id=?", arrayOf(id))
        var part = 0
        for (offset in bytes.indices step 262144) {
            val value = ContentValues().apply { put("id", id); put("part", part++); put("payload", cipher.encrypt(bytes.copyOfRange(offset, minOf(offset + 262144, bytes.size)))) }
            check(db.insertOrThrow("document_chunks", null, value) != -1L)
        }
    }
    private fun readDocument(id: String): ByteArray? = db.query("document_chunks", arrayOf("part", "payload"), "id=?", arrayOf(id), null, null, "part ASC").use { c ->
        if (c.count == 0) return@use null
        val output = ByteArrayOutputStream(); var expected = 0
        while (c.moveToNext()) { check(c.getInt(0) == expected++); output.write(cipher.decrypt(c.getBlob(1))); require(output.size() <= Documents.MAX_BYTES) }
        output.toByteArray()
    }
    override suspend fun addDocument(attachment: Attachment, bytes: ByteArray) = io {
        require(bytes.size == attachment.size && attachment.mime in Documents.MIME_TYPES)
        transaction { storeDocument(attachment.id, bytes) }
    }
    override suspend fun document(id: String): ByteArray? = io { readDocument(id) }
    private fun cleanupPhotos() {
        val allRecords = state.value.records + SyncModel.records(syncEntries())
        val referenced = allRecords.flatMap { it.photoIds }.toSet()
        val ids = db.query("photos", arrayOf("id"), null, null, null, null, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        ids.filterNot(referenced::contains).forEach { db.delete("photos", "id=?", arrayOf(it)) }
        val documents = allRecords.flatMap { it.attachments }.map { it.id }.toSet()
        val documentIds = db.rawQuery("SELECT DISTINCT id FROM document_chunks", null).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
        documentIds.filterNot(documents::contains).forEach { db.delete("document_chunks", "id=?", arrayOf(it)) }
    }
    override suspend fun cleanOrphanPhotos() = io { cleanupPhotos() }

    override suspend fun exportSync(file: File) = io { SyncArchive.write(file, syncEntries(), ::readPhoto, ::readDocument) }
    override suspend fun importSync(file: File): SyncResult = io {
        val result = ZipFile(file).use { zip ->
            val incoming = SyncArchive.validate(zip)
            val merged = SyncModel.merge(syncEntries(), incoming.entries)
            SyncModel.project(merged, state.value) // All validation before mutation.
            // Two individually valid packages can exceed the limit when combined. Reject
            // BEFORE committing so a large conflict cannot create an unreadable local blob.
            val manifest = SyncModel.manifest(merged)
            val blobInfo = JSONArray()
            var attachmentBytes = 0L
            fun includeBlob(path: String, size: Int) {
                attachmentBytes += size
                // A hash has a fixed encoded length; preflight does not need to hash local blobs twice.
                blobInfo.put(JSONObject().put("path", path).put("size", size).put("sha256", "0".repeat(64)))
            }
            val allRecords = SyncModel.records(merged)
            val incomingSizes = incoming.blobs.associate { it.path to it.size }
            allRecords.flatMap { it.photoIds }.distinct().forEach { id ->
                includeBlob("photos/$id.jpg", incomingSizes["photos/$id.jpg"] ?: requireNotNull(readPhoto(id)).size)
            }
            val documents = allRecords.flatMap { it.attachments }.groupBy { it.id }
            require(documents.values.all { group -> group.map { it.size }.distinct().size == 1 }) { "Eltérő dokumentumméret." }
            documents.forEach { (id, versions) -> includeBlob("documents/$id", versions.first().size) }
            val manifestBytes = manifest.put("blobs", blobInfo).toString().toByteArray(Charsets.UTF_8).size
            require(manifestBytes <= SyncModel.MAX_MANIFEST) { "Az összefésült szöveges nyilvántartás meghaladná a 20 MB-ot. Nem vettünk át adatot." }
            require(attachmentBytes + manifestBytes <= BackupCrypto.MAX_BYTES) { "Az összefésült nyilvántartás meghaladná az 500 MB-ot. Nem vettünk át adatot." }
            incoming.blobs.forEach { b ->
                val existing = if(b.photo) readPhoto(b.id) else readDocument(b.id)
                require(existing == null || SyncModel.hash(existing) == b.hash) { "Egy melléklet azonosítója eltérő tartalomhoz tartozik. Nem módosítottunk adatot." }
            }
            transaction {
                incoming.blobs.forEach { b -> if(b.photo) storePhoto(b.id, SyncArchive.read(zip, b)) else storeDocument(b.id, SyncArchive.read(zip, b)) }
                merged.forEach(::saveSync)
                materialize(merged)
                log("Helyi szinkronizálás: az adatok összefésülve.")
            }
            merged
        }
        refresh(); cleanupPhotos()
        SyncResult(state.value.records.size, state.value.members.size, conflicts.value.size, warnings.value.size)
    }
    override suspend fun resolveSync(key: String, fingerprint: String) = io {
        val entries = syncEntries(); val old = requireNotNull(entries.find { it.key == key })
        require(old.conflict) { "Ez az ütközés már rendezve van." }
        val choice = requireNotNull(old.versions.find { it.fingerprint == fingerprint }) { "A változatlista megváltozott. Nyisd meg újra." }
        val resolved = SyncModel.edited(old, choice.body?.let(::JSONObject), replica())
        val merged = entries.map { if(it.key == key) resolved else it }
        transaction { saveSync(resolved); materialize(merged); log("Egy szinkronütközés kézzel rendezve.") }
        refresh(); cleanupPhotos()
    }

    override suspend fun backup(output: OutputStream, password: CharArray) = io {
        val temporary = File.createTempFile("backup-", ".zip", context.cacheDir)
        try {
            require(state.value.records.size <= 10000 && state.value.members.size <= 10000) { "Egy mentésben legfeljebb 10 000 bejegyzés és 10 000 tag tárolható." }
            val allRecords = state.value.records + SyncModel.records(syncEntries())
            val manifest = JsonCodec.snapshot(state.value).put("schema", 3).put("sync", SyncModel.manifest(syncEntries())).toString().toByteArray(Charsets.UTF_8)
            require(manifest.size <= 20 * 1024 * 1024) { "A szöveges nyilvántartás túl nagy a mentéshez (20 MB)." }
            var photoBytes = manifest.size.toLong()
            ZipOutputStream(BufferedOutputStream(temporary.outputStream())).use { zip ->
                zip.putNextEntry(ZipEntry("data.json")); zip.write(manifest); zip.closeEntry()
                for (id in allRecords.flatMap { it.photoIds }.distinct()) {
                    val bytes = requireNotNull(readPhoto(id)) { "Hiányzó fénykép." }
                    photoBytes += bytes.size
                    require(photoBytes <= BackupCrypto.MAX_BYTES) { "A teljes mentés adattartalma meghaladja az 500 MB-ot." }
                    zip.putNextEntry(ZipEntry("photos/$id.jpg")); zip.write(bytes); zip.closeEntry()
                    require(temporary.length() <= BackupCrypto.MAX_BYTES) { "A mentés túl nagy." }
                }
                for (attachment in allRecords.flatMap { it.attachments }.distinctBy { it.id }) {
                    val bytes = requireNotNull(readDocument(attachment.id)) { "Hiányzó dokumentum." }
                    check(bytes.size == attachment.size) { "Sérült dokumentum." }
                    photoBytes += bytes.size; require(photoBytes <= BackupCrypto.MAX_BYTES) { "A teljes mentés adattartalma meghaladja az 500 MB-ot." }
                    zip.putNextEntry(ZipEntry("documents/${attachment.id}")); zip.write(bytes); zip.closeEntry()
                }
            }
            temporary.inputStream().use { BackupCrypto.encrypt(it, output, password) }
        } finally { temporary.delete(); password.fill('\u0000') }
    }

    override suspend fun restore(input: InputStream, password: CharArray) = io {
        val temporary = File.createTempFile("restore-", ".zip", context.cacheDir)
        try {
            temporary.outputStream().use { BackupCrypto.decrypt(input, it, password) }
            ZipFile(temporary).use { zip ->
                val entries = zip.entries().asSequence().toList()
                require(entries.size <= 180001 && entries.map { it.name }.distinct().size == entries.size) { "Hibás mentésstruktúra." }
                val data = requireNotNull(zip.getEntry("data.json")) { "Hiányzó adatjegyzék." }
                val manifest = JSONObject(zip.getInputStream(data).use { readLimited(it, 20 * 1024 * 1024) }.toString(Charsets.UTF_8))
                val restored = JsonCodec.snapshot(manifest)
                val metadata = manifest.optJSONObject("sync")?.let(SyncModel::parseManifest)
                if(metadata != null) {
                    val projected = SyncModel.project(metadata, restored).snapshot
                    require(projected.records.toSet() == restored.records.toSet() && projected.members.toSet() == restored.members.toSet() && projected.settings == restored.settings) { "A mentés változatkövetése eltér az adatoktól." }
                }
                val allRecords = restored.records + metadata?.let(SyncModel::records).orEmpty()
                val photoIds = allRecords.flatMap { it.photoIds }.toSet()
                val documents = allRecords.flatMap { it.attachments }.distinctBy { it.id }
                val expected = photoIds.map { "photos/$it.jpg" }.toSet() + documents.map { "documents/${it.id}" } + "data.json"
                require(entries.map { it.name }.toSet() == expected) { "Hiányzó vagy ismeretlen fájl a mentésben." }
                var expanded = data.size.coerceAtLeast(0)
                // Validate all content before starting the replacement transaction.
                for (id in photoIds) {
                    val image = zip.getInputStream(zip.getEntry("photos/$id.jpg")).use { readLimited(it, MAX_PHOTO_BYTES) }
                    require(isJpeg(image)) { "Sérült fénykép a mentésben." }
                    expanded += image.size; require(expanded <= BackupCrypto.MAX_BYTES) { "Túl nagy mentés." }
                }
                for (attachment in documents) {
                    val bytes = zip.getInputStream(zip.getEntry("documents/${attachment.id}")).use { readLimited(it, Documents.MAX_BYTES) }
                    require(bytes.size == attachment.size) { "Sérült dokumentum." }
                    expanded += bytes.size; require(expanded <= BackupCrypto.MAX_BYTES) { "Túl nagy mentés (500 MB)." }
                }
                transaction { withoutTracking {
                    db.delete("entities", null, null); db.delete("photos", null, null)
                    db.delete("document_chunks", null, null)
                    write("settings", "app_settings", JsonCodec.settings(restored.settings))
                    restored.members.forEach { write("member", it.id, JsonCodec.member(it)) }
                    restored.records.forEach { write("record", it.id, JsonCodec.record(it)) }
                    restored.activities.forEach { write("activity", it.id, JsonCodec.activity(it)) }
                    metadata?.forEach(::saveSync)
                    initializeSync() // A fresh replica ID; backups must never clone a writer identity.
                    photoIds.forEach { id -> storePhoto(id, zip.getInputStream(zip.getEntry("photos/$id.jpg")).use { readLimited(it, MAX_PHOTO_BYTES) }) }
                    documents.forEach { a -> storeDocument(a.id, zip.getInputStream(zip.getEntry("documents/${a.id}")).use { readLimited(it, Documents.MAX_BYTES) }) }
                    log("Biztonsági mentés visszaállítva.")
                } }
            }
            refresh()
        } finally { temporary.delete(); password.fill('\u0000') }
    }
    fun close() { helper.close() }
    companion object {
        const val MAX_PHOTO_BYTES = 6 * 1024 * 1024
        fun readLimited(input: InputStream, max: Int): ByteArray {
            val buffer = ByteArray(16384); val output = ByteArrayOutputStream(); var size = 0
            while (true) { val n = input.read(buffer); if (n == -1) break; size += n; require(size <= max) { "Túl nagy fájl." }; output.write(buffer, 0, n) }
            return output.toByteArray()
        }
        fun isJpeg(bytes: ByteArray) = bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte()
    }
}
