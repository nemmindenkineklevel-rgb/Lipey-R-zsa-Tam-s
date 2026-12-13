package hu.civilosszefogas.ugykezelo.domain

/** Allowlist-based public projection. Internal text, assignments and member data are never selected. */
object PublicExport {
    fun redact(text: String, members: List<Member>): String {
        var result = text
        val secrets = members.flatMap { listOf(it.name, it.email) }.filter { it.length >= 3 }.distinct().sortedByDescending { it.length }
        for (secret in secrets) result = result.replace(Regex(Regex.escape(secret), RegexOption.IGNORE_CASE), "[személyes adat]")
        for (member in members) {
            val digits = member.phone.filter(Char::isDigit)
            if (digits.length >= 6) {
                // Match formatting variations, including +36 / 06 and separators.
                val suffix = if (digits.startsWith("36") || digits.startsWith("06")) digits.drop(2) else digits
                val pattern = suffix.map { Regex.escape(it.toString()) }.joinToString("[\\s()./-]*")
                result = result.replace(Regex("(?:\\+?36[\\s()./-]*|06[\\s()./-]*)?" + pattern), "[telefonszám]")
            }
        }
        return result.replace(Regex("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[e-mail-cím]")
    }

    fun summary(r: CaseRecord, members: List<Member>, settings: AppSettings = AppSettings()): String = redact(buildString {
        appendLine(settings.organization + " • " + settings.kind(r.kind))
        appendLine(r.title.trim())
        appendLine()
        if (r.publicSummary.isNotBlank()) { appendLine(r.publicSummary.trim()); appendLine() }
        appendLine("Kategória: " + settings.category(r))
        appendLine("Dátum: " + displayDate(r.date))
        if (r.location.isNotBlank()) appendLine("Helyszín: " + r.location)
        appendLine("Állapot: " + settings.status(r.status))
        appendLine("Prioritás: " + settings.priority(r.priority))
        if (r.deadline.isNotBlank()) appendLine("Határidő: " + displayDate(r.deadline))
        r.updates.filter { it.public && !it.automatic }.sortedBy { it.timestamp }.forEach {
            appendLine(); appendLine(java.time.Instant.ofEpochMilli(it.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() + ": " + it.text)
        }
    }.trim(), members)

    // Spreadsheet formula injection prevention, followed by RFC 4180-style quoting (HU delimiter: semicolon).
    fun csvCell(value: String): String {
        val dangerous = value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || value.startsWith('\t') || value.startsWith('\r')
        val safe = (if (dangerous) "'" else "") + value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    private fun csv(rows: List<List<String>>) = "\uFEFF" + rows.joinToString("\r\n") { row -> row.joinToString(";") { csvCell(it) } } + "\r\n"

    fun recordsCsv(snapshot: Snapshot): String = csv(listOf(listOf("Azonosító", "Típus", "Cím", "Kategória", "Dátum", "Helyszín", "Határidő", "Prioritás", "Státusz", "Nyilvános összefoglaló")) +
        snapshot.records.map { r -> listOf(r.id, snapshot.settings.kind(r.kind), r.title, snapshot.settings.category(r), r.date, r.location, r.deadline, snapshot.settings.priority(r.priority), snapshot.settings.status(r.status), r.publicSummary).map { redact(it, snapshot.members) } })

    /** Called only after a dedicated personal-data export confirmation. */
    fun membersCsv(members: List<Member>, settings: AppSettings = AppSettings()): String = csv(listOf(listOf("Azonosító", "Teljes név", "Telefonszám", "E-mail-cím", "Lakóhely", "Feladatkör", "Megjegyzések", "Státusz")) +
        members.map { listOf(it.id, it.name, it.phone, it.email, it.residence, settings.role(it), it.notes, if (it.active) "Aktív" else "Inaktív") })
}
