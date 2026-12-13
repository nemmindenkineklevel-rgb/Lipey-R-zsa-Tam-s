package hu.civilosszefogas.ugykezelo.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import hu.civilosszefogas.ugykezelo.R
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.notifications.Reminders
import java.util.UUID

@Composable fun SettingsScreen(vm: CivilViewModel, data: Snapshot, s: AppSettings) {
    val context = LocalContext.current
    var section by remember { mutableStateOf("categories") }
    var editing by remember { mutableStateOf<Choice?>(null) }
    var newChoice by remember { mutableStateOf(false) }
    var deletingCategory by remember { mutableStateOf<Choice?>(null) }
    var notifyAfterGrant by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.settingsDraft = vm.settingsDraft?.copy(reminders = granted)
        if (granted && notifyAfterGrant) Reminders.notify(context, data, true)
        if (!granted) vm.message = "Az értesítési engedély nincs megadva. A telefon beállításaiban engedélyezheted."
        notifyAfterGrant = false
    }
    fun choices(): List<Choice> = when(section) { "categories" -> s.categories; "statuses" -> s.statuses; "priorities" -> s.priorities; "kinds" -> s.kinds; else -> s.roles }
    fun change(values: List<Choice>) { vm.settingsDraft = when(section) {
        "categories" -> s.copy(categories = values); "statuses" -> s.copy(statuses = values)
        "priorities" -> s.copy(priorities = values); "kinds" -> s.copy(kinds = values); else -> s.copy(roles = values)
    } }
    val configurable = section in listOf("categories", "roles")
    LazyColumn(Modifier.fillMaxSize().imePadding().testTag("settings_list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Section("Saját közösséged", "A név az alkalmazásban, a megosztásokban és a PDF-eken jelenik meg.") }
        item { Field("Összefogás / szervezet neve", s.organization, { vm.settingsDraft = s.copy(organization = it) }, limit = 100) }
        item { SelectField("Megjelenés", s.theme, ThemeMode.entries.map { it to it.label }) { vm.settingsDraft = s.copy(theme = it) } }
        item { SelectField("Saját tagprofil a feladatokhoz", s.currentMemberId, listOf("" to "Mindenki feladatai") + data.members.map { it.id to it.name }) { vm.settingsDraft = s.copy(currentMemberId = it) } }
        item { Section("Legördülő menük", "Az átnevezés a meglévő ügyek kapcsolatait megőrzi. A rejtett kategória a régi ügyekben továbbra is látható.") }
        item { SelectField("Szerkesztendő lista", section, listOf("categories" to "Kategóriák", "statuses" to "Státuszok", "priorities" to "Prioritások", "kinds" to "Bejegyzéstípusok", "roles" to "Feladatkörök")) { section = it } }
        itemsIndexed(choices(), key = { _, c -> section + c.id }) { index, choice ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(choice.label, style = MaterialTheme.typography.titleMedium)
                    if (choice.hidden) Text("Új bejegyzésnél elrejtve", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { editing = choice; newChoice = false }) { Text("Átnevezés") }
                        TextButton(onClick = { val list = choices().toMutableList(); val previous = list[index - 1]; list[index - 1] = choice; list[index] = previous; change(list) }, enabled = index > 0) { Text("Fel") }
                        TextButton(onClick = { val list = choices().toMutableList(); val next = list[index + 1]; list[index + 1] = choice; list[index] = next; change(list) }, enabled = index < choices().lastIndex) { Text("Le") }
                    }
                    if (configurable) CheckRow("Választható új bejegyzésnél", !choice.hidden) { visible -> change(choices().map { if (it.id == choice.id) it.copy(hidden = !visible) else it }) }
                    if (section == "statuses") CheckRow("Lezárt ügynek számít", choice.id in s.closedStatuses) { closed -> vm.settingsDraft = s.copy(closedStatuses = if (closed) s.closedStatuses + choice.id else s.closedStatuses - choice.id) }
                    if (section == "categories") {
                        val canDelete = s.categories.any { it.id != choice.id && !it.hidden }
                        TextButton(onClick = { deletingCategory = choice }, enabled = canDelete,
                            modifier = Modifier.semantics { contentDescription = "Kategória törlése: ${choice.label}" },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Kategória törlése") }
                        if (!canDelete) Text("Az utolsó választható kategória nem törölhető.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (configurable) item { OutlinedButton(onClick = { editing = Choice(UUID.randomUUID().toString(), ""); newChoice = true }, modifier = Modifier.fillMaxWidth(), enabled = choices().size < 100) { Text(if (section == "roles") "Új feladatkör" else "Új kategória") } }
        if (section == "priorities") item { Text("A sorrend a menü megjelenését változtatja. A négy sürgősségi szint jelentése megmarad.", style = MaterialTheme.typography.bodySmall) }
        item { Section("Határidős emlékeztetők", "Napi helyi értesítés a lejárt és közelgő feladatokról. A saját tagprofil kiválasztásával csak a hozzád rendelt ügyekről kapsz jelzést.") }
        item { CheckRow("Emlékeztetők bekapcsolása", s.reminders) { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.settingsDraft = s.copy(reminders = enabled)
        } }
        item { SelectField("Napi értesítés legkorábbi időpontja", s.reminderHour, (0..23).map { it to "%02d:00".format(it) }) { vm.settingsDraft = s.copy(reminderHour = it) } }
        item { SelectField("Mennyivel előtte jelezzen?", s.reminderDays, (0..14).map { it to if (it == 0) "Aznap és lejárat után" else "$it nappal előtte és lejárat után" }) { vm.settingsDraft = s.copy(reminderDays = it) } }
        item { Text("Az Android akkukímélő működése késleltetheti az értesítést. Az alkalmazás kényszerített leállítása után nyisd meg újra. Az engedély önmagában nem menti a beállításokat.", style = MaterialTheme.typography.bodySmall) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33) { notifyAfterGrant = true; notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                else Reminders.notify(context, data, true)
            }, modifier = Modifier.weight(1f)) { Text("Próbaértesítés") }
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }, modifier = Modifier.weight(1f)) { Text("Telefon beállításai") }
        } }
        item { Text("A beállítások a teljes mentés részei. A telefon kezdőképernyőjén az alkalmazás neve: " + stringResource(R.string.app_name) + ".", style = MaterialTheme.typography.bodySmall) }
        item { Button(onClick = vm::saveSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Beállítások mentése") } }
        item { TextButton(onClick = vm::back, modifier = Modifier.fillMaxWidth()) { Text("Mégse") } }
    }
    editing?.let { choice ->
        var label by remember(choice.id) { mutableStateOf(choice.label) }
        val duplicate = choices().any { it.id != choice.id && normalized(it.label.trim()) == normalized(label.trim()) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(if (newChoice) "Új lehetőség" else "Elnevezés módosítása") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("Megjelenő szöveg", label, { label = it }, limit = 80)
                if (duplicate) Text("Ez az elnevezés már szerepel a listában.", color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { TextButton(onClick = { val updated = choice.copy(label = label.trim()); change(if (newChoice) choices() + updated else choices().map { if(it.id == choice.id) updated else it }); editing = null }, enabled = label.isNotBlank() && !duplicate) { Text("Rendben") } }, dismissButton = { TextButton(onClick = { editing = null }) { Text("Mégse") } })
    }
    deletingCategory?.let { choice ->
        var replacementId by remember(choice.id) { mutableStateOf<String?>(null) }
        val count = vm.categoryUseCount(choice.id)
        val targets = s.categories.filter { it.id != choice.id && !it.hidden }
        AlertDialog(onDismissRequest = { deletingCategory = null }, title = { Text("Kategória törlése") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Törlendő kategória: ${choice.label}")
                if (count > 0) {
                    Text("$count bejegyzés tartozik ide. Válaszd ki, melyik kategóriába kerüljenek.")
                    SelectField("Ügyek új kategóriája", replacementId, targets.map { it.id as String? to it.label }) { replacementId = it }
                    Text("A bejegyzések és mellékleteik megmaradnak.", style = MaterialTheme.typography.bodySmall)
                } else Text("Ehhez a kategóriához nem tartozik bejegyzés.")
                Text("A törlés a Beállítások mentése gombbal válik véglegessé.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { vm.removeCategory(choice.id, replacementId); deletingCategory = null },
            enabled = targets.isNotEmpty() && (count == 0 || targets.any { it.id == replacementId })) { Text("Törlés") } },
            dismissButton = { TextButton(onClick = { deletingCategory = null }) { Text("Mégse") } })
    }
}
