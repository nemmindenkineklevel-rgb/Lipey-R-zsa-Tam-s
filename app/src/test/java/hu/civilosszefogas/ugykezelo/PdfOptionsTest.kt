package hu.civilosszefogas.ugykezelo

import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.export.*
import org.junit.Assert.*
import org.junit.Test

class PdfOptionsTest {
    @Test fun internalContentAndAssigneesAreIndependentInEveryCombination() {
        val member = Member(name = "Próba Felelős", phone = "+36301112233", email = "felelos@example.org")
        val unassigned = Member(name = "Másik Tag", phone = "+36704445566", email = "masik@example.org")
        val record = CaseRecord(
            title = "Helyszíni szemle – ${member.name}", location = "Közösségi tér",
            description = "BIZALMAS LEÍRÁS: ${member.name}, 06 30 111 22 33, ${member.email}",
            publicSummary = "NYILVÁNOS ÖSSZEFOGLALÓ: ${member.name}, ${unassigned.name}",
            memberIds = listOf(member.id),
            updates = listOf(
                CaseUpdate(text = "NYILVÁNOS FEJLEMÉNY", public = true),
                CaseUpdate(text = "BELSŐ FEJLEMÉNY: ${member.email}"),
                CaseUpdate(text = "AUTOMATIKUS NAPLÓ", automatic = true)
            ),
            attachments = listOf(Attachment(name = "BELSŐ DOKUMENTUM.pdf", mime = "application/pdf", size = 10))
        )
        val snapshot = Snapshot(records = listOf(record), members = listOf(member, unassigned))
        for (internal in listOf(false, true)) for (assignees in listOf(false, true)) {
            val options = ReportOptions(internal = internal, assignees = assignees)
            val text = PdfReport.textFor(record, snapshot, options)
            val combination = "internal=$internal, assignees=$assignees"
            listOf("NYILVÁNOS ÖSSZEFOGLALÓ", "NYILVÁNOS FEJLEMÉNY").forEach { assertTrue(combination, text.contains(it)) }
            listOf("BIZALMAS LEÍRÁS", "BELSŐ FEJLEMÉNY", "AUTOMATIKUS NAPLÓ", "BELSŐ DOKUMENTUM.pdf").forEach {
                assertEquals("$combination: $it", internal, text.contains(it))
            }
            listOf("FELELŐSÖK", member.name, member.phone, member.email).forEach {
                assertEquals("$combination: $it", assignees, text.contains(it))
            }
            if (!assignees) assertFalse(combination, text.contains("06 30 111 22 33"))
            if (!internal) assertFalse(combination, text.contains(unassigned.name))
            assertFalse(combination, text.contains(unassigned.phone))
            assertFalse(combination, text.contains(unassigned.email))
            assertEquals(combination, internal || assignees, options.containsPrivateData)
            assertEquals(combination, !internal && !assignees, options.notice.startsWith("NYILVÁNOS"))
        }
    }
    @Test fun assigneesAreOptInEvenWhenInternalNotesAreRequested() {
        assertFalse(ReportOptions().assignees)
        assertFalse(ReportOptions(internal = true).assignees)
    }
}
