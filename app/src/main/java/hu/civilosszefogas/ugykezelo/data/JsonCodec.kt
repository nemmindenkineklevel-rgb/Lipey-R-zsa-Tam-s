package hu.civilosszefogas.ugykezelo.data

import hu.civilosszefogas.ugykezelo.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object JsonCodec {
    private fun strings(values: List<String>) = JSONArray(values)
    private fun JSONObject.strings(key: String): List<String> = getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
    fun record(r: CaseRecord): JSONObject = JSONObject().apply {
        put("id", r.id); put("kind", r.kind.name); put("title", r.title); put("description", r.description)
        put("publicSummary", r.publicSummary); put("category", r.category.name); put("date", r.date)
        put("location", r.location); put("memberIds", strings(r.memberIds)); put("deadline", r.deadline)
        put("priority", r.priority.name); put("status", r.status.name); put("photoIds", strings(r.photoIds))
        put("createdAt", r.createdAt); put("updatedAt", r.updatedAt); put("categoryKey", r.categoryKey)
        put("attachments", JSONArray(r.attachments.map(::attachment))); put("updates", JSONArray(r.updates.map(::update)))
        r.latitude?.let { put("latitude", it) }; r.longitude?.let { put("longitude", it) }
    }
    fun record(j: JSONObject) = CaseRecord(j.getString("id"), RecordKind.valueOf(j.getString("kind")), j.getString("title"),
        j.getString("description"), j.getString("publicSummary"), Category.valueOf(j.getString("category")), j.getString("date"),
        j.getString("location"), j.strings("memberIds"), j.getString("deadline"), Priority.valueOf(j.getString("priority")),
        Status.valueOf(j.getString("status")), j.strings("photoIds"), j.getLong("createdAt"), j.getLong("updatedAt"),
        j.optString("categoryKey", ""), j.objects("attachments").map(::attachment), j.objects("updates").map(::update),
        if (j.has("latitude")) j.getDouble("latitude") else null, if (j.has("longitude")) j.getDouble("longitude") else null)

    fun member(m: Member): JSONObject = JSONObject().apply {
        put("id", m.id); put("name", m.name); put("phone", m.phone); put("email", m.email); put("residence", m.residence)
        put("role", m.role); put("notes", m.notes); put("active", m.active); put("createdAt", m.createdAt); put("updatedAt", m.updatedAt); put("roleId", m.roleId)
    }
    fun member(j: JSONObject) = Member(j.getString("id"), j.getString("name"), j.getString("phone"), j.getString("email"),
        j.getString("residence"), j.getString("role"), j.getString("notes"), j.getBoolean("active"), j.getLong("createdAt"), j.getLong("updatedAt"), j.optString("roleId", ""))

    private fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key)?.let { a -> (0 until a.length()).map(a::getJSONObject) } ?: emptyList()
    fun attachment(a: Attachment) = JSONObject().apply { put("id", a.id); put("name", a.name); put("mime", a.mime); put("size", a.size) }
    fun attachment(j: JSONObject) = Attachment(j.getString("id"), j.getString("name"), j.getString("mime"), j.getInt("size"))
    fun update(u: CaseUpdate) = JSONObject().apply { put("id", u.id); put("text", u.text); put("timestamp", u.timestamp); put("public", u.public); put("automatic", u.automatic) }
    fun update(j: JSONObject) = CaseUpdate(j.getString("id"), j.getString("text"), j.getLong("timestamp"), j.getBoolean("public"), j.optBoolean("automatic", false))
    private fun choices(values: List<Choice>) = JSONArray(values.map { JSONObject().put("id", it.id).put("label", it.label).put("hidden", it.hidden) })
    fun settings(s: AppSettings) = JSONObject().apply {
        put("organization", s.organization); put("categories", choices(s.categories)); put("statuses", choices(s.statuses))
        put("priorities", choices(s.priorities)); put("kinds", choices(s.kinds)); put("roles", choices(s.roles))
        put("closedStatuses", JSONArray(s.closedStatuses.toList())); put("theme", s.theme.name); put("currentMemberId", s.currentMemberId)
        put("reminders", s.reminders); put("reminderHour", s.reminderHour); put("reminderDays", s.reminderDays)
    }
    fun settings(j: JSONObject): AppSettings {
        fun c(key: String) = j.objects(key).map { Choice(it.getString("id"), it.getString("label"), it.optBoolean("hidden", false)) }
        return AppSettings(j.getString("organization"), c("categories"), c("statuses"), c("priorities"), c("kinds"), c("roles"),
            j.strings("closedStatuses").toSet(), ThemeMode.valueOf(j.getString("theme")), j.optString("currentMemberId", ""),
            j.optBoolean("reminders", false), j.optInt("reminderHour", 9), j.optInt("reminderDays", 1))
    }

    fun activity(a: ActivityEntry): JSONObject = JSONObject().apply {
        put("id", a.id); put("text", a.text); put("timestamp", a.timestamp); put("recordId", a.recordId)
    }
    fun activity(j: JSONObject) = ActivityEntry(j.getString("id"), j.getString("text"), j.getLong("timestamp"), j.getString("recordId"))

    fun snapshot(s: Snapshot): JSONObject = JSONObject().apply {
        put("schema", 2); put("application", "Szervezeti Ügykezelő"); put("exportedAt", System.currentTimeMillis()); put("settings", settings(s.settings))
        put("records", JSONArray(s.records.map(::record))); put("members", JSONArray(s.members.map(::member)))
        put("activities", JSONArray(s.activities.map(::activity)))
    }
    fun snapshot(j: JSONObject): Snapshot {
        require(j.getInt("schema") in 1..3) { "Nem támogatott mentési verzió." }
        fun <T> read(key: String, max: Int, mapper: (JSONObject) -> T): List<T> {
            val a = j.getJSONArray(key); require(a.length() <= max) { "Túl sok bejegyzés a mentésben." }
            return (0 until a.length()).map { mapper(a.getJSONObject(it)) }
        }
        val s = Snapshot(read("records", 10000, ::record), read("members", 10000, ::member), read("activities", 100, ::activity),
            j.optJSONObject("settings")?.let(::settings) ?: AppSettings())
        validate(s)
        return s
    }
    fun validate(s: Snapshot) {
        require(validateSettings(s.settings) == null) { validateSettings(s.settings) ?: "Hibás beállítás." }
        val ids = s.records.map { it.id } + s.members.map { it.id } + s.activities.map { it.id }
        require(ids.distinct().size == ids.size && ids.all(::validId)) { "Hibás vagy ismétlődő azonosító." }
        val memberIds = s.members.map { it.id }.toSet()
        s.members.forEach { require(validateMember(it) == null) { "Hibás tagadat a mentésben." } }
        s.records.forEach {
            require(validateRecord(it) == null) { "Hibás ügyadat a mentésben." }
            require(it.memberIds.all(memberIds::contains) && it.memberIds.distinct().size == it.memberIds.size) { "Hiányzó vagy ismétlődő felelős." }
            require(it.photoIds.all(::validId) && it.photoIds.distinct().size == it.photoIds.size) { "Hibás fényképhivatkozás." }
            require(s.settings.categories.any { choice -> choice.id == it.categoryId }) { "Hiányzó kategória." }
            require(it.attachments.map { a -> a.id }.distinct().size == it.attachments.size && it.attachments.all { a -> validId(a.id) && a.name.isNotBlank() && a.name.length <= 180 && a.size in 1..Documents.MAX_BYTES && a.mime in Documents.MIME_TYPES }) { "Hibás dokumentum." }
            require(it.updates.map { u -> u.id }.distinct().size == it.updates.size && it.updates.all { u -> validId(u.id) }) { "Hibás ügyelőzmény." }
        }
        require(s.activities.all { it.text.length <= 1000 && it.timestamp >= 0 }) { "Hibás tevékenységnapló." }
    }
    fun validId(value: String) = runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
}
