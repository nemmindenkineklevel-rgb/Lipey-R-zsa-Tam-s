package hu.civilosszefogas.ugykezelo.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

enum class Category(val label: String) {
    SECURITY("Közbiztonság"), DEVELOPMENT("Városfejlesztés"), ENVIRONMENT("Környezetvédelem"),
    TRANSPORT("Közlekedés és HÉV"), COMMUNITY("Közösségi programok"), MUNICIPAL("Önkormányzati ügyek"), OTHER("Egyéb")
}
enum class RecordKind(val label: String) { CASE("Ügy"), REPORT("Beszámoló"), EVENT("Program") }
enum class Status(val label: String) { OPEN("Új"), IN_PROGRESS("Folyamatban"), WAITING("Várakozik"), CLOSED("Lezárt") }
enum class Priority(val label: String) { LOW("Alacsony"), NORMAL("Normál"), HIGH("Magas"), URGENT("Sürgős") }

data class CaseRecord(
    val id: String = UUID.randomUUID().toString(),
    val kind: RecordKind = RecordKind.CASE,
    val title: String = "",
    val description: String = "",
    val publicSummary: String = "",
    val category: Category = Category.OTHER,
    val date: String = LocalDate.now().toString(),
    val location: String = "",
    val memberIds: List<String> = emptyList(),
    val deadline: String = "",
    val priority: Priority = Priority.NORMAL,
    val status: Status = Status.OPEN,
    val photoIds: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val categoryKey: String = "",
    val attachments: List<Attachment> = emptyList(),
    val updates: List<CaseUpdate> = emptyList(),
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class Member(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "", val phone: String = "", val email: String = "",
    val residence: String = "", val role: String = "", val notes: String = "",
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(), val updatedAt: Long = createdAt,
    val roleId: String = ""
)

data class ActivityEntry(val id: String = UUID.randomUUID().toString(), val text: String,
    val timestamp: Long = System.currentTimeMillis(), val recordId: String = "")

data class Snapshot(val records: List<CaseRecord> = emptyList(), val members: List<Member> = emptyList(),
    val activities: List<ActivityEntry> = emptyList(), val settings: AppSettings = AppSettings())

data class RecordFilter(
    val query: String = "", val kind: RecordKind? = null, val category: Category? = null,
    val status: Status? = null, val priority: Priority? = null, val memberId: String? = null,
    val overdueOnly: Boolean = false, val sortByDeadline: Boolean = false,
    val categoryKey: String? = null, val closedOnly: Boolean? = null, val dueToday: Boolean = false
)

fun normalized(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)

fun filterRecords(records: List<CaseRecord>, f: RecordFilter, today: String = LocalDate.now().toString(), settings: AppSettings = AppSettings()): List<CaseRecord> {
    val words = normalized(f.query).split(Regex("\\s+")).filter(String::isNotEmpty)
    val result = records.filter { r ->
        val haystack = normalized(listOf(r.title, r.description, r.publicSummary, r.location, settings.category(r), r.updates.joinToString(" ") { it.text }).joinToString(" "))
        words.all { it in haystack } && (f.kind == null || f.kind == r.kind) &&
            (f.category == null || f.category == r.category) && (f.status == null || f.status == r.status) &&
            (f.priority == null || f.priority == r.priority) && (f.memberId == null || f.memberId in r.memberIds) &&
            (f.categoryKey == null || f.categoryKey == r.categoryId) &&
            (f.closedOnly == null || f.closedOnly == settings.isClosed(r)) &&
            (!f.dueToday || (!settings.isClosed(r) && r.deadline == today)) &&
            (!f.overdueOnly || (!settings.isClosed(r) && r.deadline.isNotBlank() && r.deadline < today))
    }
    return if (f.sortByDeadline) result.sortedWith(compareBy<CaseRecord> { it.deadline.ifBlank { "9999-12-31" } }.thenByDescending { it.updatedAt })
        else result.sortedByDescending { it.updatedAt }
}

fun displayDate(value: String): String = if (value.isBlank()) "Nincs megadva" else
    runCatching { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("yyyy. MM. dd.")) }.getOrDefault(value)

fun validateRecord(r: CaseRecord): String? = when {
    r.title.isBlank() -> "Adj címet a bejegyzésnek."
    r.title.length > 160 -> "A cím legfeljebb 160 karakter lehet."
    r.description.length > 20000 || r.publicSummary.length > 10000 -> "Túl hosszú a leírás."
    r.location.length > 300 -> "A helyszín legfeljebb 300 karakter lehet."
    !validDate(r.date) -> "A dátum érvénytelen."
    r.deadline.isNotBlank() && !validDate(r.deadline) -> "A határidő érvénytelen."
    r.photoIds.size > 6 -> "Legfeljebb 6 fénykép csatolható."
    r.attachments.size > 12 -> "Legfeljebb 12 dokumentum csatolható."
    r.updates.size > 1000 || r.updates.any { it.text.isBlank() || it.text.length > 10000 || it.timestamp < 0 } -> "Túl sok vagy hibás ügyelőzmény."
    (r.latitude == null) != (r.longitude == null) || r.latitude?.let { !it.isFinite() || it !in -90.0..90.0 } == true || r.longitude?.let { !it.isFinite() || it !in -180.0..180.0 } == true -> "Érvénytelen helykoordináta."
    else -> null
}
fun validDate(value: String): Boolean = value.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) &&
    runCatching { LocalDate.parse(value).year in 1900..2200 }.getOrDefault(false)

fun validateMember(m: Member): String? = when {
    m.name.isBlank() -> "A teljes név megadása kötelező."
    m.name.length > 150 -> "A név legfeljebb 150 karakter lehet."
    m.email.isNotBlank() && !m.email.matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) -> "Az e-mail-cím formátuma hibás."
    m.email.length > 254 || m.phone.length > 50 || m.residence.length > 300 || m.role.length > 200 || m.notes.length > 10000 -> "Valamelyik mező túl hosszú."
    m.phone.isNotBlank() && (!m.phone.matches(Regex("[+0-9() /.-]+")) || m.phone.count(Char::isDigit) !in 6..15) -> "Ellenőrizd a telefonszámot (6–15 számjegy)."
    else -> null
}
