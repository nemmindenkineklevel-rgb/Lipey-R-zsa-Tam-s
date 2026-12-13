package hu.civilosszefogas.ugykezelo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hu.civilosszefogas.ugykezelo.domain.*
import java.time.LocalDate

@Composable fun DailyTasks(vm: CivilViewModel, s: Snapshot) {
    val today = LocalDate.now().toString()
    val member = s.settings.currentMemberId.takeIf { id -> s.members.any { it.id == id } }
    val active = s.records.filter { !s.settings.isClosed(it) && (member == null || member in it.memberIds) }
    val due = active.filter { it.deadline == today }
    val overdue = active.filter { it.deadline.isNotBlank() && it.deadline < today }
    val waiting = active.filter { it.status == Status.WAITING }
    val program = s.records.filter { it.kind == RecordKind.EVENT && !s.settings.isClosed(it) && it.date >= today }.minByOrNull { it.date }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(if (member == null) "Napi teendők" else "Saját feladataim", if (member == null) "A Beállításokban kiválaszthatod a saját tagprofilodat." else s.members.first { it.id == member }.name)
        fun open(filter: RecordFilter) { vm.filter = filter.copy(memberId = member); vm.screen = Screen.RECORDS }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { open(RecordFilter(dueToday = true)) }, modifier = Modifier.weight(1f)) { Text("Ma: ${due.size}") }
            OutlinedButton(onClick = { open(RecordFilter(overdueOnly = true)) }, modifier = Modifier.weight(1f)) { Text("Lejárt: ${overdue.size}") }
        }
        OutlinedButton(onClick = { open(RecordFilter(status = Status.WAITING, closedOnly = false)) }, modifier = Modifier.fillMaxWidth()) { Text("${s.settings.status(Status.WAITING)}: ${waiting.size}") }
        due.take(3).forEach { r -> TextButton(onClick = { vm.record(r.id) }) { Text(r.title) } }
        if (program != null) OutlinedCard(onClick = { vm.record(program.id) }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Következő ${s.settings.kind(RecordKind.EVENT).lowercase()}", style = MaterialTheme.typography.labelSmall)
                Text(program.title, style = MaterialTheme.typography.titleMedium)
                Text(displayDate(program.date) + if (program.location.isNotBlank()) " • ${program.location}" else "", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
