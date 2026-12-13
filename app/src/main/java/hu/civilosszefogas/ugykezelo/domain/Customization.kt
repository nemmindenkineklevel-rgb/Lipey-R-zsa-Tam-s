package hu.civilosszefogas.ugykezelo.domain

import java.util.UUID

data class Choice(val id: String, val label: String, val hidden: Boolean = false)
data class Attachment(val id: String = UUID.randomUUID().toString(), val name: String, val mime: String, val size: Int)
data class CaseUpdate(val id: String = UUID.randomUUID().toString(), val text: String,
    val timestamp: Long = System.currentTimeMillis(), val public: Boolean = false, val automatic: Boolean = false)
enum class ThemeMode(val label: String) { SYSTEM("Rendszer szerint"), LIGHT("Világos"), DARK("Sötét") }
data class AppSettings(
    val organization: String = "Civil Összefogás",
    val categories: List<Choice> = Category.entries.map { Choice(it.name, it.label) },
    val statuses: List<Choice> = Status.entries.map { Choice(it.name, it.label) },
    val priorities: List<Choice> = Priority.entries.map { Choice(it.name, it.label) },
    val kinds: List<Choice> = RecordKind.entries.map { Choice(it.name, it.label) },
    val roles: List<Choice> = listOf(Choice("coordinator", "Koordinátor"), Choice("volunteer", "Önkéntes"), Choice("organizer", "Szervező")),
    val closedStatuses: Set<String> = setOf(Status.CLOSED.name),
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val currentMemberId: String = "",
    val reminders: Boolean = false,
    val reminderHour: Int = 9,
    val reminderDays: Int = 1
) {
    fun category(r: CaseRecord) = categories.find { it.id == r.categoryId }?.label ?: r.category.label
    fun status(s: Status) = statuses.find { it.id == s.name }?.label ?: s.label
    fun priority(p: Priority) = priorities.find { it.id == p.name }?.label ?: p.label
    fun kind(k: RecordKind) = kinds.find { it.id == k.name }?.label ?: k.label
    fun role(m: Member) = roles.find { it.id == m.roleId }?.label ?: m.role
    fun isClosed(r: CaseRecord) = r.status.name in closedStatuses
    fun closingStatus() = Status.entries.first { it.name in closedStatuses }
    fun openingStatus() = listOf(Status.IN_PROGRESS, Status.OPEN, Status.WAITING, Status.CLOSED).first { it.name !in closedStatuses }
}
val CaseRecord.categoryId: String get() = categoryKey.ifBlank { category.name }
fun validateSettings(s: AppSettings): String? {
    if (s.organization.isBlank() || s.organization.length > 100) return "A közösség neve 1–100 karakter lehet."
    for (choices in listOf(s.categories, s.statuses, s.priorities, s.kinds, s.roles)) {
        if (choices.size > 100 || choices.map { it.id }.distinct().size != choices.size || choices.any { it.id.isBlank() || it.id.length > 80 || it.label.isBlank() || it.label.length > 80 }) return "Hibás vagy ismétlődő választási lehetőség."
        if (choices.map { normalized(it.label.trim()) }.distinct().size != choices.size) return "Egy listán belül minden elnevezés legyen különböző."
    }
    if (s.categories.none { !it.hidden }) return "Legalább egy kategória maradjon választható."
    if (s.statuses.map { it.id }.toSet() != Status.entries.map { it.name }.toSet() || s.priorities.map { it.id }.toSet() != Priority.entries.map { it.name }.toSet() || s.kinds.map { it.id }.toSet() != RecordKind.entries.map { it.name }.toSet()) return "Hiányzó alapérték."
    if (s.closedStatuses.isEmpty() || s.closedStatuses.size >= Status.entries.size || !s.statuses.map { it.id }.containsAll(s.closedStatuses)) return "Legalább egy lezárt és egy nyitott státusz szükséges."
    if (s.reminderHour !in 0..23 || s.reminderDays !in 0..14) return "Hibás emlékeztető-beállítás."
    return null
}
