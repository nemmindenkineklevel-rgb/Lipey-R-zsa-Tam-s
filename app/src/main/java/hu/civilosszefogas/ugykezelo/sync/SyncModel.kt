package hu.civilosszefogas.ugykezelo.sync

import hu.civilosszefogas.ugykezelo.data.JsonCodec
import hu.civilosszefogas.ugykezelo.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** A multi-value register per entity. Wall clocks never decide which edit wins.
 * Concurrent values remain until an explicit resolution observes ALL their clocks.
 * Deterministic content-based roots allow identical pre-sync databases to share a base.
 */
data class SyncVersion(val clock: Map<String, Long>, val body: String?) {
    val fingerprint: String get() = SyncModel.hash(SyncModel.canonical(JSONObject(clock)) + "\n" + body)
}
data class SyncEntry(val kind: String, val id: String, val versions: List<SyncVersion>) {
    val key: String get() = "$kind:$id"
    val selected: SyncVersion get() = versions.sortedWith(compareBy<SyncVersion> { it.body == null }.thenBy { it.fingerprint }).first()
    val conflict: Boolean get() = versions.size > 1
}
data class SyncConflict(val entry: SyncEntry, val title: String)
data class SyncProjection(val snapshot: Snapshot, val warnings: List<String>)
data class SyncResult(val records: Int, val members: Int, val conflicts: Int, val warnings: Int)

object SyncModel {
    const val MAX_MANIFEST = 20 * 1024 * 1024
    private val localFields = listOf("theme", "currentMemberId", "reminders", "reminderHour", "reminderDays")
    fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun hash(text: String): String = hash(text.toByteArray(Charsets.UTF_8))
    fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(value.get(it)) }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
        is String -> JSONObject.quote(value)
        else -> value.toString()
    }
    fun shared(s: AppSettings): JSONObject = JsonCodec.settings(s).apply { localFields.forEach(::remove) }
    fun settings(body: String, local: AppSettings): AppSettings {
        val j = JSONObject(body); val own = JsonCodec.settings(local)
        localFields.forEach { j.put(it, own.get(it)) }
        return JsonCodec.settings(j)
    }
    fun initial(kind: String, id: String, body: JSONObject): SyncEntry {
        val text = canonical(body)
        val roots = linkedMapOf<String, Long>()
        // A pristine new phone's defaults must not conflict with an upgraded organization's settings.
        if(kind == "settings") roots["base:" + hash(canonical(shared(AppSettings())))] = 1L
        roots["base:" + hash(text)] = 1L
        return SyncEntry(kind, id, listOf(SyncVersion(roots, text)))
    }
    fun edited(entry: SyncEntry, body: JSONObject?, replica: String): SyncEntry {
        val clock = join(entry.versions.map { it.clock }).toMutableMap()
        clock[replica] = Math.addExact(clock[replica] ?: 0L, 1L)
        return entry.copy(versions = listOf(SyncVersion(clock, body?.let(::canonical))))
    }
    private fun join(clocks: List<Map<String, Long>>): Map<String, Long> = buildMap {
        clocks.forEach { clock -> clock.forEach { (actor, count) -> put(actor, maxOf(get(actor) ?: 0, count)) } }
    }
    private fun dominates(a: Map<String, Long>, b: Map<String, Long>): Boolean = b.all { (k,v) -> (a[k] ?: 0) >= v }
    fun merge(a: SyncEntry, b: SyncEntry): SyncEntry {
        require(a.kind == b.kind && a.id == b.id) { "Eltérő szinkronazonosító." }
        val all = (a.versions + b.versions).distinct()
        all.groupBy { it.clock }.values.forEach { require(it.map { v -> v.body }.distinct().size == 1) { "Ellentmondó változatazonosító." } }
        val maximal = all.filter { v -> all.none { w -> w != v && dominates(w.clock, v.clock) } }
        val coalesced = maximal.groupBy { it.body }.map { (body, same) -> SyncVersion(join(same.map { it.clock }), body) }
        val result = a.copy(versions = coalesced.sortedBy { it.fingerprint })
        validate(result)
        return result
    }
    fun merge(a: List<SyncEntry>, b: List<SyncEntry>): List<SyncEntry> {
        val result = a.associateBy { it.key }.toMutableMap()
        b.forEach { result[it.key] = result[it.key]?.let { old -> merge(old, it) } ?: it }
        require(result.size <= 100000) { "Túl sok szinkronizált adat vagy törlési jelölés." }
        val entityIds = result.values.filter { it.kind != "settings" }.map { it.id }
        require(entityIds.distinct().size == entityIds.size) { "Ütköző tag- és ügyazonosító." }
        return result.values.sortedBy { it.key }
    }
    fun json(e: SyncEntry): JSONObject = JSONObject().put("kind", e.kind).put("id", e.id).put("versions", JSONArray(e.versions.map { v ->
        JSONObject().put("clock", JSONObject(v.clock)).put("body", v.body?.let(::JSONObject) ?: JSONObject.NULL)
    }))
    fun parse(j: JSONObject): SyncEntry {
        val a = j.getJSONArray("versions"); require(a.length() in 1..16) { "Túl sok ütköző változat." }
        val entry = SyncEntry(j.getString("kind"), j.getString("id"), (0 until a.length()).map { i ->
            val v = a.getJSONObject(i); val clock = v.getJSONObject("clock")
            SyncVersion(clock.keys().asSequence().associateWith { clock.getLong(it) }, if (v.isNull("body")) null else canonical(v.getJSONObject("body")))
        })
        validate(entry)
        // Reject non-normalized registers instead of trusting duplicated/dominated heads.
        require(merge(entry, entry).versions.toSet() == entry.versions.toSet() && entry.versions.distinct().size == entry.versions.size) { "Hibás változatlista." }
        return entry
    }
    fun manifest(entries: List<SyncEntry>) = JSONObject().put("protocol", 1).put("entries", JSONArray(entries.sortedBy { it.key }.map(::json)))
    fun parseManifest(j: JSONObject): List<SyncEntry> {
        require(j.getInt("protocol") == 1) { "Eltérő szinkronverzió. Frissítsétek mindkét telefont." }
        val a = j.getJSONArray("entries"); require(a.length() in 1..100000)
        val entries = (0 until a.length()).map { parse(a.getJSONObject(it)) }
        require(entries.map { it.key }.distinct().size == entries.size)
        require(entries.count { it.kind == "settings" } == 1)
        require(entries.filter { it.kind != "settings" }.map { it.id }.distinct().size == entries.count { it.kind != "settings" })
        return entries
    }
    fun validate(e: SyncEntry) {
        require(e.kind in setOf("record", "member", "settings"))
        require(if(e.kind == "settings") e.id == "app_settings" else JsonCodec.validId(e.id))
        require(e.versions.size in 1..16)
        e.versions.forEach { v ->
            require(v.clock.size in 1..256 && v.clock.all { (k,n) -> (JsonCodec.validId(k) || k.matches(Regex("base:[a-f0-9]{64}"))) && n in 1..Long.MAX_VALUE-1 }) { "Hibás változatkövetés." }
            require(e.kind != "settings" || v.body != null)
            v.body?.let { body ->
                val j = JSONObject(body)
                when(e.kind) {
                    "settings" -> { require(localFields.none(j::has)); require(validateSettings(settings(body, AppSettings())) == null) }
                    "member" -> { val m = JsonCodec.member(j); require(m.id == e.id && validateMember(m) == null && m.createdAt >= 0 && m.updatedAt >= 0) }
                    "record" -> {
                        val r = JsonCodec.record(j); require(r.id == e.id && r.createdAt >= 0 && r.updatedAt >= 0)
                        val categories = AppSettings().categories.let { if(it.any { c -> c.id == r.categoryId }) it else it + Choice(r.categoryId, "Szinkronkategória") }
                        JsonCodec.validate(Snapshot(records = listOf(r), members = r.memberIds.distinct().map { Member(id = it, name = "Tag") }, settings = AppSettings(categories = categories)))
                    }
                }
            }
        }
    }
    fun records(entries: List<SyncEntry>): List<CaseRecord> = entries.filter { it.kind == "record" }.flatMap { e -> e.versions.mapNotNull { it.body?.let { b -> JsonCodec.record(JSONObject(b)) } } }
    fun project(entries: List<SyncEntry>, local: Snapshot): SyncProjection {
        val selected = entries.mapNotNull { e -> e.selected.body?.let { e.kind to JSONObject(it) } }
        val members = selected.filter { it.first == "member" }.map { JsonCodec.member(it.second) }.sortedBy { normalized(it.name) }
        val ids = members.map { it.id }.toSet()
        var settings = settings(selected.single { it.first == "settings" }.second.toString(), local.settings)
        val warnings = mutableListOf<String>()
        val records = selected.filter { it.first == "record" }.map { JsonCodec.record(it.second) }.map { r ->
            if (r.memberIds.any { it !in ids }) warnings += "${r.title}: törölt tagra hivatkozott. Ellenőrizd a felelősöket az ügy szerkesztésében."
            r.copy(memberIds = r.memberIds.filter(ids::contains))
        }.sortedByDescending { it.updatedAt }
        val missing = records.map { it.categoryId }.distinct().filter { id -> settings.categories.none { it.id == id } }
        if (missing.isNotEmpty()) {
            settings = settings.copy(categories = settings.categories + missing.map { Choice(it, "Szinkron: " + it.take(60), hidden = true) })
            warnings += "${missing.size} törölt kategóriára új ügy hivatkozik. A rejtett »Szinkron: …« kategóriákat a Beállításokban nevezd át vagy sorold át és töröld."
        }
        if (settings.currentMemberId !in ids) settings = settings.copy(currentMemberId = "")
        val snapshot = Snapshot(records, members, local.activities, settings)
        require(records.size <= 10000 && members.size <= 10000)
        JsonCodec.validate(snapshot)
        return SyncProjection(snapshot, warnings)
    }
    fun conflicts(entries: List<SyncEntry>): List<SyncConflict> = entries.filter { it.conflict }.map { e ->
        val j = e.selected.body?.let(::JSONObject)
        SyncConflict(e, when(e.kind) { "member" -> "Tag: " + j?.optString("name"); "record" -> "Ügy: " + j?.optString("title"); else -> "Közös szervezeti beállítások" })
    }
}
