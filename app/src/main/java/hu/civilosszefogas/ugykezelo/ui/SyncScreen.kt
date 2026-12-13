package hu.civilosszefogas.ugykezelo.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import hu.civilosszefogas.ugykezelo.data.JsonCodec
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.sync.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable fun SyncScreen(vm: CivilViewModel, data: Snapshot) {
    val state by vm.localSync.state.collectAsStateWithLifecycle()
    val conflicts by vm.repository.syncConflicts.collectAsStateWithLifecycle()
    val warnings by vm.repository.syncWarnings.collectAsStateWithLifecycle()
    var addresses by remember { mutableStateOf(runCatching { LocalSync.addresses() }.getOrDefault(emptyList())) }
    var address by remember { mutableStateOf(addresses.firstOrNull().orEmpty()) }
    var accepted by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { raw ->
            runCatching { Pairing.parse(raw) }.onSuccess { pairing = raw }.onFailure { vm.message = it.localizedMessage ?: "Hibás párosítókód." }
        }
    }
    val context = LocalContext.current
    DisposableEffect(state.active) {
        val window = (context as? Activity)?.window
        if(state.active) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(Unit) { onDispose { vm.localSync.stop() } }
    LazyColumn(Modifier.fillMaxSize().imePadding().testTag("sync_list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Találkozáskor, internet nélkül", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("Csatlakozzatok ugyanahhoz a Wi-Fi-hez, vagy egyikőtök kapcsolja be a hotspotját, a többiek pedig csatlakozzanak hozzá. Mindkét telefonon maradjon nyitva ez az oldal.")
        }
        if(state.message.isNotBlank()) item {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if(state.active && state.pairing == null && !state.approval) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(state.message, modifier = Modifier.testTag("sync_status"))
                state.code?.let { Text("Ellenőrzőkód: $it", style = MaterialTheme.typography.headlineSmall) }
            } }
        }
        state.pairing?.let { code -> item {
            val bitmap = remember(code) { BarcodeEncoder().encodeBitmap(code, BarcodeFormat.QR_CODE, 640, 640).asImageBitmap() }
            Image(bitmap, "Egyszer használható titkos párosító QR-kód", Modifier.fillMaxWidth().heightIn(max = 340.dp).aspectRatio(1f))
            Text("Csak a jogosult résztvevőnek mutasd meg. A QR-kód hozzáférési titkot tartalmaz.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { manual = !manual }) { Text("Szöveges párosítókód megjelenítése") }
            if(manual) SelectionContainer { Text(code, style = MaterialTheme.typography.bodySmall) }
        } }
        if(state.approval) item {
            Button(onClick = { vm.localSync.approve(true) }, modifier = Modifier.fillMaxWidth().testTag("approve_sync")) { Text("A kód egyezik – adatcsere engedélyezése") }
            OutlinedButton(onClick = { vm.localSync.approve(false) }, modifier = Modifier.fillMaxWidth()) { Text("Elutasítás") }
        }
        if(state.active) item {
            OutlinedButton(onClick = vm.localSync::stop, modifier = Modifier.fillMaxWidth()) { Text("Kapcsolat leállítása") }
        } else {
            item {
                CheckRow("Engedélyezem a teljes közös nyilvántartás kétirányú átadását a másik jogosult telefonnak. A tagok személyes adatai, a belső leírások és mellékletek is átkerülnek.", accepted, { accepted = it })
                Text("A téma, a saját tagprofil, az értesítések és a készülékzár ezen a telefonon maradnak. Első alkalommal készítsetek külön biztonsági mentést mindkét készüléken.", style = MaterialTheme.typography.bodySmall)
            }
            item {
                Text("1. A találkozó egyik telefonján", style = MaterialTheme.typography.titleMedium)
                if(addresses.size > 1) SelectField("Helyi hálózati cím", address, addresses.map { it to it }) { address = it }
                else Text(if(address.isBlank()) "Még nincs helyi hálózati cím." else "Helyi cím: $address", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { pairing = ""; manual = false; vm.localSync.host(address) }, enabled = accepted && address.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Találkozó indítása – QR-kód") }
                TextButton(onClick = { addresses = runCatching { LocalSync.addresses() }.getOrDefault(emptyList()); address = addresses.firstOrNull().orEmpty() }) { Text("Hálózati címek frissítése") }
            }
            item {
                Text("2. A másik telefonon", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Olvasd be a találkozó indítójának QR-kódját").setBeepEnabled(false).setOrientationLocked(false).setCaptureActivity(PairingScannerActivity::class.java)) }, enabled = accepted, modifier = Modifier.fillMaxWidth()) { Text("QR-kód beolvasása") }
                TextButton(onClick = { manual = !manual }) { Text("Párosítókód beillesztése kézzel") }
                if(manual) OutlinedTextField(pairing, { if(it.length <= 128) pairing = it }, label = { Text("SZU1|… párosítókód") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                if(pairing.isNotBlank()) {
                    Text("Párosítókód beolvasva. Indítsd el az adatcserét, majd hasonlítsátok össze az ellenőrzőkódot.")
                    Button(onClick = { val code = pairing; pairing = ""; vm.localSync.join(code) }, enabled = accepted, modifier = Modifier.fillMaxWidth().testTag("start_sync")) { Text("Szinkronizálás") }
                }
            }
        }
        item {
            Text("Három vagy több telefon", style = MaterialTheme.typography.titleMedium)
            Text("Válasszatok egy központi telefont. Először mindenki szinkronizáljon vele, egymás után. Az ütközések rendezése után a többiek még egyszer csatlakozzanak hozzá, hogy mindenki megkapja az összes változást. Minden kapcsolathoz új QR-kód kell.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text("Ha nem kapcsolódik: ellenőrizzétek a közös hálózatot; a vendég-Wi-Fi eszközelkülönítése blokkolhatja az adatcserét. Ilyenkor saját hotspotot használjatok. Az átvitel minden mellékletet elküld, ezért nagy nyilvántartásnál percekig tarthat.", style = MaterialTheme.typography.bodySmall)
        }
        item { HorizontalDivider(); Text("Rendezendő ütközések: ${conflicts.size}", style = MaterialTheme.typography.titleMedium) }
        if(conflicts.isNotEmpty()) item { Text("Ugyanazt az adatot több telefon külön módosította. Minden változat megmaradt; nem az eltérő telefonórák alapján választunk. Rendezés után szinkronizáljatok újra.") }
        items(conflicts, key = { it.entry.key }) { conflict ->
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                Text(conflict.title)
                Text("${conflict.entry.versions.size} megőrzött változat", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { viewing = conflict.entry.key }, enabled = !state.active && !vm.busy) { Text("Változatok áttekintése") }
            } }
        }
        items(warnings) { Text(it, color = MaterialTheme.colorScheme.error) }
        item { Spacer(Modifier.height(24.dp)) }
    }
    conflicts.firstOrNull { it.entry.key == viewing }?.let { conflict ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.padding(20.dp)) {
                    Text(conflict.title, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { viewing = null }) { Text("Vissza") }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item { Text("A kiválasztott teljes változat marad meg; a többi változatot ezzel elveted. Ha több változat részleteit is megőriznéd, előbb készíts mentést, majd választás után szerkeszd össze őket.") }
                        items(conflict.entry.versions, key = { it.fingerprint }) { version ->
                            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Változat: ${version.fingerprint.take(8)}", style = MaterialTheme.typography.titleMedium)
                                SyncVariant(vm, data, conflict.entry.kind, version)
                                Button(onClick = {
                                    viewing = null
                                    vm.confirmation = Confirmation("Ezt a változatot tartod meg?", "A többi ütköző változat el lesz vetve. A döntés a következő szinkronizáláskor a többi telefonra is átkerül.", "Megerősítés") {
                                        vm.action("Ütközés rendezve. Szinkronizáljatok újra.") { vm.repository.resolveSync(conflict.entry.key, version.fingerprint) }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if(version.body == null) "A törlést választom" else "Ezt a változatot tartom meg") }
                            } }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun SyncVariant(vm: CivilViewModel, data: Snapshot, kind: String, version: SyncVersion) {
    if(version.body == null) { Text("TÖRLÉS – ezen a telefonon törölték az adatot."); return }
    val j = remember(version.body) { JSONObject(version.body) }
    fun date(time: Long) = DateTimeFormatter.ofPattern("yyyy.MM.dd. HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(time))
    when(kind) {
        "member" -> {
            val m = JsonCodec.member(j)
            SelectionContainer { Text("${m.name}\nTelefon: ${m.phone}\nE-mail: ${m.email}\nLakóhely: ${m.residence}\nFeladatkör: ${m.role} (${m.roleId})\nAktív: ${if(m.active) "igen" else "nem"}\nMegjegyzés: ${m.notes}\nLétrehozva: ${date(m.createdAt)}\nMódosítva: ${date(m.updatedAt)}") }
        }
        "record" -> {
            val r = JsonCodec.record(j); val settings = data.settings
            SelectionContainer { Text("${r.title}\nTípus: ${settings.kind(r.kind)}\nKategória: ${settings.category(r)}\nÁllapot: ${settings.status(r.status)}\nFontosság: ${settings.priority(r.priority)}\nDátum: ${r.date}\nHatáridő: ${r.deadline}\nHelyszín: ${r.location}\nGPS: ${r.latitude ?: "–"}, ${r.longitude ?: "–"}\nFelelősök: ${r.memberIds.joinToString { id -> data.members.find { it.id == id }?.name ?: "Törölt tag ($id)" }}\nBelső leírás: ${r.description}\nNyilvános összefoglaló: ${r.publicSummary}\nLétrehozva: ${date(r.createdAt)}\nMódosítva: ${date(r.updatedAt)}") }
            r.photoIds.forEach { Photo(vm, it, Modifier.fillMaxWidth().height(200.dp)) }
            DocumentList(vm, r)
            r.updates.forEach { Text("${date(it.timestamp)} · ${if(it.public) "nyilvános" else "belső"}\n${it.text}", style = MaterialTheme.typography.bodySmall) }
        }
        else -> {
            val s = SyncModel.settings(version.body, AppSettings())
            SelectionContainer { Text(buildString {
                append("Szervezet: ${s.organization}\n")
                listOf("Kategóriák" to s.categories, "Állapotok" to s.statuses, "Fontosságok" to s.priorities, "Típusok" to s.kinds, "Feladatkörök" to s.roles).forEach { (title, choices) ->
                    append("\n$title:\n"); choices.forEach { append("${it.label}${if(it.hidden) " (rejtett)" else ""} [${it.id}]\n") }
                }
                append("\nLezárt állapotok: ${s.closedStatuses.joinToString()}")
            }) }
        }
    }
}
