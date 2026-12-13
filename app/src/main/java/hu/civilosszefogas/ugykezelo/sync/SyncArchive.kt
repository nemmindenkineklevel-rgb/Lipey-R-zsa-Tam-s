package hu.civilosszefogas.ugykezelo.sync

import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.security.BackupCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.*

/** Private, temporary archive; only authenticated encrypted bytes travel over the socket. */
object SyncArchive {
    data class Blob(val path: String, val size: Int, val hash: String) {
        val photo get() = path.startsWith("photos/")
        val id get() = path.substringAfter('/').removeSuffix(".jpg")
    }
    data class Opened(val entries: List<SyncEntry>, val blobs: List<Blob>)
    fun write(file: File, entries: List<SyncEntry>, photo: (String) -> ByteArray?, document: (String) -> ByteArray?) {
        val records = SyncModel.records(entries)
        val blobs = mutableListOf<Blob>(); var total = 0L
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun add(path: String, bytes: ByteArray) {
                total += bytes.size; require(total <= BackupCrypto.MAX_BYTES) { "A szinkroncsomag legfeljebb 500 MB lehet." }
                blobs += Blob(path, bytes.size, SyncModel.hash(bytes))
                zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry()
            }
            records.flatMap { it.photoIds }.distinct().sorted().forEach { id -> add("photos/$id.jpg", requireNotNull(photo(id)) { "Hiányzó fénykép." }) }
            records.flatMap { it.attachments }.distinctBy { it.id }.sortedBy { it.id }.forEach { a ->
                val bytes = requireNotNull(document(a.id)) { "Hiányzó dokumentum." }; require(bytes.size == a.size)
                add("documents/${a.id}", bytes)
            }
            val manifest = SyncModel.manifest(entries).put("blobs", JSONArray(blobs.map { JSONObject().put("path", it.path).put("size", it.size).put("sha256", it.hash) }))
                .toString().toByteArray(Charsets.UTF_8)
            require(manifest.size <= SyncModel.MAX_MANIFEST && total + manifest.size <= BackupCrypto.MAX_BYTES) { "Túl nagy szinkronjegyzék." }
            zip.putNextEntry(ZipEntry("sync.json")); zip.write(manifest); zip.closeEntry()
        }
        require(file.length() <= BackupCrypto.MAX_BYTES) { "Túl nagy szinkroncsomag." }
    }
    fun validate(zip: ZipFile): Opened {
        val files = zip.entries().asSequence().toList()
        require(files.size <= 180001 && files.none { it.isDirectory } && files.map { it.name }.distinct().size == files.size) { "Hibás szinkroncsomag." }
        val manifest = requireNotNull(zip.getEntry("sync.json"))
        val bytes = zip.getInputStream(manifest).use { LocalRepository.readLimited(it, SyncModel.MAX_MANIFEST) }
        val json = JSONObject(bytes.toString(Charsets.UTF_8)); val entries = SyncModel.parseManifest(json)
        val a = json.getJSONArray("blobs"); require(a.length() <= 180000)
        val blobs = (0 until a.length()).map { a.getJSONObject(it).let { j -> Blob(j.getString("path"), j.getInt("size"), j.getString("sha256")) } }
        val records = SyncModel.records(entries)
        val photos = records.flatMap { it.photoIds }.toSet()
        val docs = records.flatMap { it.attachments }
        require(docs.groupBy { it.id }.values.all { group -> group.map { it.size }.distinct().size == 1 }) { "Eltérő dokumentumméret." }
        val sizes = docs.associate { "documents/${it.id}" to it.size }
        val expected = photos.map { "photos/$it.jpg" }.toSet() + sizes.keys
        require(blobs.map { it.path }.toSet() == expected && blobs.size == expected.size && files.map { it.name }.toSet() == expected + "sync.json") { "Hiányzó vagy ismeretlen melléklet." }
        val memberIds = entries.filter { it.kind == "member" }.map { it.id }.toSet()
        require(records.all { r -> r.memberIds.all(memberIds::contains) }) { "Hiányzó taghivatkozás." }
        var total = bytes.size.toLong()
        blobs.forEach { b ->
            require(b.hash.matches(Regex("[a-f0-9]{64}")) && b.size in 1..if(b.photo) LocalRepository.MAX_PHOTO_BYTES else Documents.MAX_BYTES)
            val content = read(zip, b)
            require(content.size == b.size && SyncModel.hash(content) == b.hash) { "Sérült melléklet." }
            require(if(b.photo) LocalRepository.isJpeg(content) else sizes[b.path] == b.size) { "Hibás fénykép vagy dokumentum." }
            total += content.size; require(total <= BackupCrypto.MAX_BYTES) { "Túl nagy szinkroncsomag." }
        }
        return Opened(entries, blobs)
    }
    fun read(zip: ZipFile, blob: Blob): ByteArray = zip.getInputStream(requireNotNull(zip.getEntry(blob.path))).use { LocalRepository.readLimited(it, blob.size) }
}
