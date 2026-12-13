@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package hu.civilosszefogas.ugykezelo.ui

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import hu.civilosszefogas.ugykezelo.data.Documents
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.export.ReportOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable fun CameraButton(vm: CivilViewModel, enabled: Boolean) {
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), vm::cameraResult)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) runCatching { camera.launch(vm.cameraUri()) }.onFailure { vm.cameraResult(false); vm.message = "A kamera nem indítható. A fájlválasztóval is csatolhatsz képet." }
        else vm.message = "Kameraengedély nélkül a fájlválasztóból csatolhatsz képet."
    }
    OutlinedButton(onClick = { permission.launch(Manifest.permission.CAMERA) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Fotó készítése") }
}
@Composable fun LocationControls(vm: CivilViewModel, r: CaseRecord) {
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) vm.captureLocation() else vm.message = "Helyengedély nélkül a helyszín szövegesen rögzíthető."
    }
    OutlinedButton(onClick = { permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, modifier = Modifier.fillMaxWidth()) { Text("Jelenlegi GPS-helyszín rögzítése") }
    if (r.latitude != null) {
        LocationDisplay(r)
        TextButton(onClick = { vm.recordDraft = r.copy(latitude = null, longitude = null) }) { Text("GPS-koordináták törlése") }
    }
}
@Composable fun LocationDisplay(r: CaseRecord) {
    val context = LocalContext.current
    if (r.latitude == null || r.longitude == null) return
    val coordinates = String.format(Locale.US, "%.6f, %.6f", r.latitude, r.longitude)
    Text("GPS: $coordinates", style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${r.latitude},${r.longitude}?q=${r.latitude},${r.longitude}"))) } }) { Text("Megnyitás a telefon térképén") }
}
@Composable fun QuickEditor(vm: CivilViewModel, s: Snapshot, r: CaseRecord) {
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::attachPhoto) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Rögzítsd a lényeget a helyszínen. A részletek később is kiegészíthetők.")
        Field("Cím *", r.title, { vm.recordDraft = r.copy(title = it) }, limit = 160)
        SelectField("Kategória", r.categoryId, s.settings.categories.filter { !it.hidden || it.id == r.categoryId }.map { it.id to it.label }) { vm.recordDraft = r.copy(categoryKey = it) }
        Field("Helyszín / település", r.location, { vm.recordDraft = r.copy(location = it) }, limit = 300)
        Field("Belső megjegyzés", r.description, { vm.recordDraft = r.copy(description = it) }, multi = true)
        LocationControls(vm, r)
        Text("${r.photoIds.size} / 6 fénykép csatolva")
        CameraButton(vm, r.photoIds.size < 6)
        OutlinedButton(onClick = { photos.launch(arrayOf("image/*")) }, enabled = r.photoIds.size < 6, modifier = Modifier.fillMaxWidth()) { Text("Fénykép kiválasztása") }
        Button(onClick = vm::saveRecord, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Bejegyzés mentése") }
        TextButton(onClick = { vm.screen = Screen.RECORD_EDIT }, modifier = Modifier.fillMaxWidth()) { Text("Részletes űrlap megnyitása") }
    }
}
@Composable fun AttachmentEditor(vm: CivilViewModel, r: CaseRecord) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::attachDocument) }
    Section("Dokumentumok", "Legfeljebb 12 PDF, Word, ODT, szöveg vagy táblázat. Fájlonként legfeljebb 20 MB; helyben titkosítva tárolva.")
    r.attachments.forEach { attachment ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(attachment.name); Text(sizeLabel(attachment.size), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.recordDraft = r.copy(attachments = r.attachments.filterNot { it.id == attachment.id }) }) { Text("Eltávolítás a bejegyzésből") }
            }
        }
    }
    OutlinedButton(onClick = { picker.launch(Documents.MIME_TYPES.toTypedArray()) }, enabled = r.attachments.size < 12, modifier = Modifier.fillMaxWidth()) { Text("Dokumentum csatolása") }
}
private fun sizeLabel(size: Int) = if (size >= 1024 * 1024) String.format(Locale("hu"), "%.1f MB", size / 1048576.0) else "${maxOf(1, size / 1024)} KB"

@Composable fun DocumentList(vm: CivilViewModel, r: CaseRecord) {
    val context = LocalContext.current
    if (r.attachments.isEmpty()) return
    Section("Csatolt dokumentumok")
    r.attachments.forEach { attachment ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(attachment.name, style = MaterialTheme.typography.titleSmall)
                Text(sizeLabel(attachment.size), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.openDocument(attachment) }) { Text("Megnyitás") }
                    TextButton(onClick = { vm.confirmation = Confirmation("Dokumentum megosztása", "A teljes eredeti fájl kerül átadásra. Tartalmazhat személyes adatokat, aláírást vagy belső információt. Ellenőrizted a tartalmát?", "Megosztás") {
                        vm.action { PlatformActions.shareFile(context, PlatformActions.documentFile(context, attachment, vm.repository), attachment.mime) }
                    } }) { Text("Megosztás") }
                }
            }
        }
    }
}
@Composable fun Timeline(vm: CivilViewModel, r: CaseRecord) {
    var add by rememberSaveable { mutableStateOf(false) }
    var limit by remember(r.id) { mutableIntStateOf(20) }
    Section("Ügyelőzmények", "Fejlemények, intézkedések és válaszok időrendben. A belső bejegyzések nem kerülnek a nyilvános összefoglalóba.")
    OutlinedButton(onClick = { add = true }, modifier = Modifier.fillMaxWidth()) { Text("Új fejlemény rögzítése") }
    if (r.updates.isEmpty()) Text("Még nincs külön rögzített előzmény.")
    r.updates.sortedByDescending { it.timestamp }.take(limit).forEach { update ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(DateTimeFormatter.ofPattern("yyyy. MM. dd. HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(update.timestamp)), style = MaterialTheme.typography.labelSmall)
                Text(update.text)
                Text(if (update.automatic) "Automatikus napló" else if (update.public) "Nyilvános összefoglalóba bekerül" else "Belső bejegyzés", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (r.updates.size > limit) TextButton(onClick = { limit += 20 }) { Text("Korábbi előzmények") }
    if (add) {
        var text by remember { mutableStateOf("") }; var public by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { add = false }, title = { Text("Új ügyelőzmény") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Mi történt?", text, { text = it }, multi = true, limit = 10000)
                CheckRow("A nyilvános összefoglalóba is bekerülhet", public) { public = it }
                if (public) Text("Csak közzétehető szöveget írj. Megosztás előtt ellenőrizd az előnézetet.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { vm.addUpdate(r.id, text, public); add = false }, enabled = text.isNotBlank()) { Text("Rögzítés") } }, dismissButton = { TextButton(onClick = { add = false }) { Text("Mégse") } })
    }
}

@Composable fun ReportDialog(vm: CivilViewModel, s: Snapshot, ids: List<String>) {
    var selected by remember(ids) { mutableStateOf(ids.take(50).toSet()) }
    var title by remember { mutableStateOf("Közösségi beszámoló") }
    var internal by remember { mutableStateOf(false) }
    var assignees by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(false) }
    var approved by remember { mutableStateOf(false) }
    val records = s.records.filter { it.id in ids }
    val photoCount = records.filter { it.id in selected }.sumOf { it.photoIds.size }
    AlertDialog(onDismissRequest = { vm.reportIds = null }, title = { Text("PDF-beszámoló") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Beszámoló címe", title, { title = it }, limit = 120)
            Text("${selected.size} bejegyzés kiválasztva (legfeljebb 50).")
            if (records.size > 1) {
                Row { TextButton(onClick = { selected = ids.take(50).toSet() }) { Text("Első 50 / mind") }; TextButton(onClick = { selected = emptySet() }) { Text("Kijelölés törlése") } }
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    records.forEach { r -> CheckRow(r.title, r.id in selected) { checked -> if (!checked || selected.size < 50) selected = if (checked) selected + r.id else selected - r.id } }
                }
            }
            CheckRow("Fényképekkel ($photoCount kép)", photos) { photos = it; approved = false }
            CheckRow("Belső leírás és előzmények", internal) { internal = it; approved = false }
            CheckRow("Felelősök és elérhetőségeik", assignees) { assignees = it; approved = false }
            Text("A belső adatok és a felelősök adatai egymástól függetlenül választhatók. A nyilvánosnak jelölt fejlemények mindig bekerülnek.", style = MaterialTheme.typography.bodySmall)
            if (internal || assignees) Text("A PDF nem titkosított dokumentum.", style = MaterialTheme.typography.bodySmall)
            if (photos || internal || assignees) CheckRow(if (internal || assignees) "Jóváhagyom a kiválasztott adatok exportját; a képek tartalmát is ellenőrzöm." else "Jóváhagyom a képek felhasználását; a rajtuk látható személyeket és adatokat ellenőrzöm.", approved) { approved = it }
            if (photos && photoCount > 30) Text("Legfeljebb 30 kép kerülhet egy PDF-be.", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = { vm.createReport(ReportOptions(title = title.trim(), internal = internal, photos = photos, assignees = assignees), selected) }, enabled = title.isNotBlank() && selected.isNotEmpty() && (!photos || photoCount <= 30) && (!(photos || internal || assignees) || approved)) { Text("Előnézet készítése") } }, dismissButton = { TextButton(onClick = { vm.reportIds = null }) { Text("Mégse") } })
}

@Composable fun PdfPreview(vm: CivilViewModel, file: File) {
    val context = LocalContext.current
    var page by remember(file.path) { mutableIntStateOf(0) }; var count by remember(file.path) { mutableIntStateOf(0) }
    var bitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }; var error by remember(file.path) { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf"), vm::saveFile)
    fun export(action: String) {
        if (action == "save") { vm.pendingSaveFile = file; save.launch(file.name) }
        else runCatching { PlatformActions.shareFile(context, file, "application/pdf") }.onFailure { vm.message = "A megosztó nem indítható." }
    }
    LaunchedEffect(file.path, page) {
        error = null; bitmap = null
        runCatching { withContext(Dispatchers.IO) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val total = renderer.pageCount
                    renderer.openPage(page.coerceIn(0, total - 1)).use { p ->
                        require(p.width > 0 && p.height > 0)
                        val scale = minOf(1400f / p.width, 2000f / p.height)
                        val image = Bitmap.createBitmap(maxOf(1, (p.width * scale).toInt()), maxOf(1, (p.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                        image.eraseColor(android.graphics.Color.WHITE)
                        p.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        total to image
                    }
                }
            }
        } }.onSuccess { count = it.first; bitmap = it.second }.onFailure { error = "A PDF előnézete nem nyitható meg (például jelszóval védett vagy sérült fájl). A fájl továbbra is menthető és megosztható." }
    }
    Dialog(onDismissRequest = { vm.previewFile = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("PDF-előnézet", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { vm.previewFile = null }) { Text("Bezárás") }
                }
                Text(file.name, style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (vm.previewInternal) confirm = "share" else export("share") }) { Text("PDF megosztása") }
                    OutlinedButton(onClick = { if (vm.previewInternal) confirm = "save" else export("save") }) { Text("PDF mentése") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { page-- }, enabled = page > 0) { Text("Előző") }
                    Text(if (count > 0) "${page + 1} / $count oldal" else "Betöltés")
                    TextButton(onClick = { page++ }, enabled = page + 1 < count) { Text("Következő") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    bitmap?.let { Image(it.asImageBitmap(), "PDF ${page + 1}. oldal", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) }
                    if (error != null) Text(error!!) else if (bitmap == null) CircularProgressIndicator()
                }
            }
        }
        confirm?.let { action -> AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Teljes dokumentum átadása") }, text = { Text("Ez a dokumentum személyes vagy belső adatokat is tartalmazhat. Ellenőrizted a tartalmát, és jóváhagyod a ${if (action == "save") "mentését" else "megosztását"}?") }, confirmButton = { TextButton(onClick = { confirm = null; export(action) }) { Text("Jóváhagyom") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("Mégse") } }) }
    }
}
