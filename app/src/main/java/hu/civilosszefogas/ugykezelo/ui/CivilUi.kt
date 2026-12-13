@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package hu.civilosszefogas.ugykezelo.ui

import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.civilosszefogas.ugykezelo.BuildConfig
import hu.civilosszefogas.ugykezelo.R
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Green: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Paper: Color @Composable get() = MaterialTheme.colorScheme.background
private val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val Gold = Color(0xFFE5C77F)
private val Red: Color @Composable get() = MaterialTheme.colorScheme.error

@Composable fun CivilTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && androidx.compose.foundation.isSystemInDarkTheme())
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFFA0DCC0), onPrimary = Color(0xFF003829),
        primaryContainer = Color(0xFF214D3E), onPrimaryContainer = Color(0xFFD6F7E3),
        background = Color(0xFF101914), surface = Color(0xFF1B2821), onSurface = Color(0xFFE0EEE5), onBackground = Color(0xFFE0EEE5),
        onSurfaceVariant = Color(0xFFB8C9BE), surfaceVariant = Color(0xFF293C31), outline = Color(0xFF849A8C), error = Color(0xFFFFB4A9))
    else lightColorScheme(primary = Color(0xFF155C4F), onPrimary = Color.White,
        primaryContainer = Color(0xFFDDEDE5), onPrimaryContainer = Color(0xFF20382F),
        secondary = Color(0xFF765B20), secondaryContainer = Color(0xFFF7EBCB),
        background = Color(0xFFF5F7F3), surface = Color.White, onSurface = Color(0xFF20382F), onBackground = Color(0xFF20382F),
        onSurfaceVariant = Color(0xFF5C6E65), outline = Color(0xFF80938A), surfaceVariant = Color(0xFFEAF0E9), error = Color(0xFFA73932)),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)), content = content)
}

@Composable fun LockScreen(unlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Paper) {
        Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = Green)
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("A nyilvántartás zárolva van.", color = Muted)
            Spacer(Modifier.height(24.dp))
            Button(onClick = unlock, modifier = Modifier.fillMaxWidth()) { Text("Feloldás") }
        }
    }
}

@Composable fun CivilRoot(vm: CivilViewModel) {
    val data by vm.snapshot.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var snackHeight by remember { mutableIntStateOf(0) }
    val notificationInset = if (snack.currentSnackbarData != null) maxOf(80.dp, with(LocalDensity.current) { snackHeight.toDp() }) else 0.dp
    val baseScreen = vm.screen in listOf(Screen.DASHBOARD, Screen.RECORDS, Screen.MEMBERS, Screen.DATA)
    val selectedTab = when (vm.screen) {
        Screen.RECORDS, Screen.RECORD_DETAIL, Screen.RECORD_EDIT, Screen.QUICK -> Screen.RECORDS
        Screen.MEMBERS, Screen.MEMBER_DETAIL, Screen.MEMBER_EDIT -> Screen.MEMBERS
        Screen.DATA, Screen.SETTINGS, Screen.SYNC -> Screen.DATA
        else -> Screen.DASHBOARD
    }
    val title = when (vm.screen) {
        Screen.DASHBOARD -> data.settings.organization
        Screen.RECORDS -> "Ügyek és programok"
        Screen.MEMBERS -> "Tagnyilvántartás"
        Screen.DATA -> "Adatok és védelem"
        Screen.SETTINGS -> "Beállítások"
        Screen.SYNC -> "Helyi szinkronizálás"
        Screen.QUICK -> "Gyors helyszíni rögzítés"
        Screen.RECORD_DETAIL -> "Bejegyzés részletei"
        Screen.RECORD_EDIT -> if (data.records.any { it.id == vm.recordDraft?.id }) "Bejegyzés szerkesztése" else "Új bejegyzés"
        Screen.MEMBER_DETAIL -> "Tag adatai"
        Screen.MEMBER_EDIT -> if (data.members.any { it.id == vm.memberDraft?.id }) "Tag szerkesztése" else "Új tag"
    }
    // A previous screen's notification must not cover controls on a new form.
    LaunchedEffect(vm.screen) { snack.currentSnackbarData?.dismiss() }
    LaunchedEffect(vm.message) { vm.message?.let { val message = it; snack.showSnackbar(message); if (vm.message == message) vm.message = null } }
    BackHandler(enabled = vm.screen != Screen.DASHBOARD && !vm.busy) { vm.back() }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snack, modifier = Modifier.onSizeChanged { snackHeight = it.height }) }, topBar = {
        TopAppBar(title = { Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 2)
            if (vm.screen == Screen.DASHBOARD) Text("ÜGYKEZELŐ · HELYI NYILVÁNTARTÁS", style = MaterialTheme.typography.labelSmall, color = Muted)
        } }, actions = { if (baseScreen) IconButton(onClick = vm::editSettings) { Icon(Icons.Default.Settings, "Testreszabás") } }, navigationIcon = { if (!baseScreen) IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Vissza") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper))
    }, bottomBar = {
        if (baseScreen) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            listOf(Triple(Screen.DASHBOARD, "Áttekintés", Icons.Default.Home), Triple(Screen.RECORDS, "Ügyek", Icons.AutoMirrored.Filled.List),
                Triple(Screen.MEMBERS, "Tagok", Icons.Default.Person), Triple(Screen.DATA, "Adatok", Icons.Default.Settings)).forEach { (screen, label, icon) ->
                NavigationBarItem(selected = selectedTab == screen, onClick = { vm.screen = screen }, icon = { Icon(icon, null) }, label = { Text(label) })
            }
        }
    }, floatingActionButton = {
        if (!vm.loading && vm.loadError == null && vm.screen in listOf(Screen.RECORDS, Screen.MEMBERS)) {
            ExtendedFloatingActionButton(onClick = { if (vm.screen == Screen.MEMBERS) vm.editMember() else vm.editRecord(kind = vm.filter.kind ?: RecordKind.CASE) },
                modifier = Modifier.testTag("new_item").semantics { contentDescription = if (vm.screen == Screen.MEMBERS) "Új tag" else "Új bejegyzés" },
                icon = { Icon(Icons.Default.Add, null) }, text = { Text(if (vm.screen == Screen.MEMBERS) "Új tag" else "Új bejegyzés") }, containerColor = Green, contentColor = MaterialTheme.colorScheme.onPrimary)
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(bottom = notificationInset)) {
            when {
                vm.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                vm.loadError != null -> Column(Modifier.padding(24.dp)) {
                    Text(vm.loadError!!); Spacer(Modifier.height(16.dp)); Button(onClick = vm::reload) { Text("Újrapróbálás") }
                }
                else -> when (vm.screen) {
                    Screen.DASHBOARD -> Dashboard(vm, data)
                    Screen.RECORDS -> RecordList(vm, data)
                    Screen.MEMBERS -> MemberList(vm, data)
                    Screen.DATA -> DataScreen(vm, data)
                    Screen.SETTINGS -> vm.settingsDraft?.let { SettingsScreen(vm, data, it) }
                    Screen.SYNC -> SyncScreen(vm, data)
                    Screen.QUICK -> vm.recordDraft?.let { QuickEditor(vm, data, it) }
                    Screen.RECORD_DETAIL -> data.records.find { it.id == vm.selectedId }?.let { RecordDetail(vm, data, it) }
                    Screen.RECORD_EDIT -> vm.recordDraft?.let { RecordEditor(vm, data, it) }
                    Screen.MEMBER_DETAIL -> data.members.find { it.id == vm.selectedId }?.let { MemberDetail(vm, data, it) }
                    Screen.MEMBER_EDIT -> vm.memberDraft?.let { MemberEditor(vm, it) }
                }
            }
        }
    }
    vm.reportIds?.let { ReportDialog(vm, data, it) }
    vm.previewFile?.let { PdfPreview(vm, it) }
    vm.confirmation?.let { c -> AlertDialog(onDismissRequest = { vm.confirmation = null }, title = { Text(c.title) }, text = { Text(c.text) },
        confirmButton = { TextButton(onClick = { vm.confirmation = null; c.action() }) { Text(c.button) } },
        dismissButton = { TextButton(onClick = { vm.confirmation = null }) { Text("Mégse") } }) }
    if (vm.busy) Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(shape = RoundedCornerShape(24.dp)) { Row(Modifier.padding(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            CircularProgressIndicator(Modifier.size(28.dp)); Text("Dolgozom az adatokkal…")
        } }
    }
}

@Composable internal fun Section(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 4.dp))
    }
}
@Composable private fun Tag(text: String, color: Color = MaterialTheme.colorScheme.onPrimaryContainer, background: Color = MaterialTheme.colorScheme.primaryContainer) {
    Surface(color = background, shape = RoundedCornerShape(8.dp)) { Text(text, color = color, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) }
}
@Composable private fun EmptyState(title: String, text: String) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.List, null, tint = Green, modifier = Modifier.size(32.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(text, color = Muted)
        }
    }
}
@Composable private fun Metric(value: Int, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) { Text(value.toString(), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Green); Text(title, style = MaterialTheme.typography.bodyMedium, color = Muted) }
    }
}

@Composable private fun Dashboard(vm: CivilViewModel, s: Snapshot) {
    val syncConflicts by vm.repository.syncConflicts.collectAsStateWithLifecycle()
    val cases = s.records.filter { it.kind == RecordKind.CASE }
    val today = LocalDate.now().toString()
    val due = s.records.filter { !s.settings.isClosed(it) && it.deadline.isNotBlank() && it.deadline <= LocalDate.now().plusDays(14).toString() }.sortedBy { it.deadline }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if(syncConflicts.isNotEmpty()) item {
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                Text("${syncConflicts.size} szinkronütközés vár döntésre.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { vm.screen = Screen.SYNC }) { Text("Ütközések rendezése") }
            } }
        }
        item {
            Surface(color = Color(0xFF155C4F), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("KÖZÖS ÜGYEINK", color = Gold, style = MaterialTheme.typography.labelMedium)
                    Text(displayDate(today) + "  ·  Offline működés", color = Color(0xFFD6E7DD), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { vm.editRecord() }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF20382F))) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Új ügy rögzítése") }
                    OutlinedButton(onClick = vm::quickRecord, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text("Gyors helyszíni rögzítés") }
                }
            }
        }
        item { DailyTasks(vm, s) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(cases.size, "Összes ügy", Modifier.weight(1f)) { vm.filter = RecordFilter(kind = RecordKind.CASE); vm.screen = Screen.RECORDS }
                Metric(cases.count { !s.settings.isClosed(it) }, "Nyitott ügy", Modifier.weight(1f)) { vm.filter = RecordFilter(kind = RecordKind.CASE, closedOnly = false); vm.screen = Screen.RECORDS }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(cases.count { s.settings.isClosed(it) }, "Lezárt ügy", Modifier.weight(1f)) { vm.filter = RecordFilter(kind = RecordKind.CASE, closedOnly = true); vm.screen = Screen.RECORDS }
                Metric(s.members.count { it.active }, "Aktív tag", Modifier.weight(1f)) { vm.memberActive = true; vm.memberQuery = ""; vm.screen = Screen.MEMBERS }
            }
        }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.editRecord(kind = RecordKind.EVENT) }, modifier = Modifier.weight(1f)) { Text("Új program") }
            OutlinedButton(onClick = { vm.editRecord(kind = RecordKind.REPORT) }, modifier = Modifier.weight(1f)) { Text("Új beszámoló") }
        } }
        item { Section("Határidők", "A következő 14 nap és a lejárt határidejű, nyitott bejegyzések") }
        if (due.isEmpty()) item { EmptyState("Minden határidő rendben", "Jelenleg nincs lejárt vagy 14 napon belül esedékes határidő.") }
        else {
            items(due.take(8), key = { "due-" + it.id }) { r ->
                Card(onClick = { vm.record(r.id) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(r.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text((if (r.deadline < today) "Lejárt · " else "Határidő · ") + displayDate(r.deadline), color = if (r.deadline < today) Red else Green, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (due.size > 8) item { TextButton(onClick = { vm.filter = RecordFilter(sortByDeadline = true); vm.screen = Screen.RECORDS }) { Text("Minden határidő megtekintése") } }
        }
        item { Section("Legutóbbi tevékenységek", "A legutóbbi 100 változás helyben tárolt naplójából") }
        if (s.activities.isEmpty()) item { EmptyState("Itt kezdődik a közös munka", "Rögzíts egy ügyet vagy vedd fel az első tagot. A változások itt követhetők.") }
        items(s.activities.take(8), key = { it.id }) { activity ->
            Row(Modifier.fillMaxWidth().clickable(enabled = s.records.any { it.id == activity.recordId }) { vm.record(activity.recordId) }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.CheckCircle, null, tint = Green, modifier = Modifier.size(20.dp))
                Column { Text(activity.text, style = MaterialTheme.typography.bodyMedium); Text(DateTimeFormatter.ofPattern("MM. dd. HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(activity.timestamp)), color = Muted, style = MaterialTheme.typography.labelSmall) }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable private fun RecordCard(vm: CivilViewModel, s: Snapshot, r: CaseRecord) {
    val context = LocalContext.current
    Card(onClick = { vm.record(r.id) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Tag(s.settings.kind(r.kind)); Tag(s.settings.category(r), Muted, Paper)
                if (r.priority >= Priority.HIGH) Tag(s.settings.priority(r.priority), MaterialTheme.colorScheme.onErrorContainer, MaterialTheme.colorScheme.errorContainer)
            }
            Text(r.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (r.location.isNotBlank()) Text(r.location, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.settings.status(r.status) + " · " + displayDate(r.date), style = MaterialTheme.typography.labelMedium, color = if (s.settings.isClosed(r)) Green else Muted)
                    if (r.deadline.isNotBlank()) Text("Határidő: " + displayDate(r.deadline), style = MaterialTheme.typography.labelSmall, color = if (!s.settings.isClosed(r) && r.deadline < LocalDate.now().toString()) Red else Muted)
                }
                IconButton(onClick = { runCatching { PlatformActions.share(context, r, s.members, s.settings) }.onFailure { vm.message = "A rendszermegosztó nem indítható." } }) { Icon(Icons.Default.Share, "Megosztás: " + r.title, tint = Green) }
            }
        }
    }
}
@Composable private fun RecordList(vm: CivilViewModel, s: Snapshot) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val records = remember(s, vm.filter) { filterRecords(s.records, vm.filter, settings = s.settings) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OutlinedTextField(value = vm.filter.query, onValueChange = { vm.filter = vm.filter.copy(query = it) }, modifier = Modifier.fillMaxWidth(), label = { Text("Keresés az ügyekben") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true) }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = vm.filter.kind == null, onClick = { vm.filter = vm.filter.copy(kind = null) }, label = { Text("Mind") })
            s.settings.kinds.forEach { choice -> val kind = RecordKind.valueOf(choice.id); FilterChip(selected = vm.filter.kind == kind, onClick = { vm.filter = vm.filter.copy(kind = kind) }, label = { Text(choice.label) }) }
        } }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(records.size.toString() + " találat", color = Muted)
            TextButton(onClick = { showFilters = true }) { Icon(Icons.Default.Settings, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Szűrés / rendezés") }
        } }
        if (records.isNotEmpty()) item { OutlinedButton(onClick = { vm.reportIds = records.map { it.id } }, modifier = Modifier.fillMaxWidth()) { Text("PDF-beszámoló a találatokból") } }
        if (vm.filter != RecordFilter() && vm.filter != RecordFilter(query = vm.filter.query, kind = vm.filter.kind)) item {
            TextButton(onClick = { vm.filter = RecordFilter(query = vm.filter.query, kind = vm.filter.kind) }) { Text("További szűrők törlése") }
        }
        if (records.isEmpty()) item { EmptyState(if (s.records.isEmpty()) "Még nincs bejegyzés" else "Nincs találat", if (s.records.isEmpty()) "Az Új bejegyzés gombbal ügyet, beszámolót vagy programot is rögzíthetsz." else "Próbálj más kifejezést, vagy töröld a szűrőket.") }
        items(records, key = { it.id }) { RecordCard(vm, s, it) }
        item { Spacer(Modifier.height(88.dp)) }
    }
    if (showFilters) AlertDialog(onDismissRequest = { showFilters = false }, title = { Text("Szűrés és rendezés") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SelectField("Kategória", vm.filter.categoryKey, listOf(null to "Minden kategória") + s.settings.categories.map { it.id to it.label }) { vm.filter = vm.filter.copy(category = null, categoryKey = it) }
            SelectField("Státusz", vm.filter.status, listOf(null to "Minden státusz") + s.settings.statuses.map { Status.valueOf(it.id) to it.label }) { vm.filter = vm.filter.copy(status = it) }
            SelectField("Prioritás", vm.filter.priority, listOf(null to "Minden prioritás") + s.settings.priorities.map { Priority.valueOf(it.id) to it.label }) { vm.filter = vm.filter.copy(priority = it) }
            SelectField("Felelős", vm.filter.memberId, listOf(null to "Minden felelős") + s.members.map { it.id to it.name }) { vm.filter = vm.filter.copy(memberId = it) }
            CheckRow("Csak lejárt, nyitott ügyek", vm.filter.overdueOnly) { vm.filter = vm.filter.copy(overdueOnly = it) }
            CheckRow("Rendezés határidő szerint", vm.filter.sortByDeadline) { vm.filter = vm.filter.copy(sortByDeadline = it) }
        }
    }, confirmButton = { TextButton(onClick = { showFilters = false }) { Text("Kész") } }, dismissButton = { TextButton(onClick = { vm.filter = RecordFilter(); showFilters = false }) { Text("Alaphelyzet") } })
}

@Composable private fun MemberList(vm: CivilViewModel, s: Snapshot) {
    val members = s.members.filter { m -> (vm.memberActive == null || m.active == vm.memberActive) && normalized(listOf(m.name, m.phone, m.email, s.settings.role(m), m.residence).joinToString(" ")).contains(normalized(vm.memberQuery)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OutlinedTextField(value = vm.memberQuery, onValueChange = { vm.memberQuery = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Név, telefon, e-mail vagy feladatkör") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Mindenki", true to "Aktív", false to "Inaktív").forEach { (value, label) -> FilterChip(selected = vm.memberActive == value, onClick = { vm.memberActive = value }, label = { Text(label) }) }
        } }
        item { Text(members.size.toString() + " tag", color = Muted) }
        if (members.isEmpty()) item { EmptyState(if (s.members.isEmpty()) "Még nincs rögzített tag" else "Nincs találat", "Az Új tag gombbal névjegyet és feladatkört rögzíthetsz.") }
        items(members, key = { it.id }) { m ->
            Card(onClick = { vm.member(m.id) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().padding(17.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(46.dp)) { Box(contentAlignment = Alignment.Center) { Text(m.name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold) } }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(m.name, fontWeight = FontWeight.Bold)
                        Text(s.settings.role(m).ifBlank { "Feladatkör nincs megadva" }, color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (m.phone.isNotBlank()) Text(m.phone, style = MaterialTheme.typography.bodySmall)
                    }
                    Tag(if (m.active) "Aktív" else "Inaktív", if (m.active) Green else Muted)
                }
            }
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

@Composable internal fun <T> SelectField(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column { Text(label, style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(bottom = 5.dp))
        Box { OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(14.dp)) {
            Text(options.find { it.first == value }?.second ?: "Válassz", modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            options.forEach { (item, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; onChange(item) }) }
        } }
    }
}
@Composable internal fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
@Composable internal fun Field(label: String, value: String, onChange: (String) -> Unit, multi: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, limit: Int = 20000) {
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(limit)) }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        singleLine = !multi, minLines = if (multi) 3 else 1, maxLines = if (multi) 8 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), shape = RoundedCornerShape(12.dp))
}

@Composable private fun DateField(label: String, value: String, optional: Boolean = false, onChange: (String) -> Unit) {
    val context = LocalContext.current
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                val date = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
                DatePickerDialog(context, { _, year, month, day -> onChange(LocalDate.of(year, month + 1, day).toString()) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Default.DateRange, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text(if (value.isBlank()) "Dátum választása" else displayDate(value))
            }
            if (optional && value.isNotBlank()) IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, "Határidő törlése") }
        }
    }
}

@Composable fun Photo(vm: CivilViewModel, id: String, modifier: Modifier = Modifier) {
    var bitmap by remember(id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var imageLoaded by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        bitmap = runCatching { vm.repository.photo(id)?.let { bytes -> withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } } }.getOrNull()
        imageLoaded = true
    }
    var full by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFFE4ECE6)).clickable(enabled = bitmap != null) { full = true }, contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, "Csatolt fénykép", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text(if (imageLoaded) "A kép nem olvasható" else "Kép betöltése…", color = Muted)
    }
    if (full && bitmap != null) Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF10271F)) {
            Box { Image(bitmap!!, "Fénykép teljes nézetben", Modifier.fillMaxSize().padding(20.dp), contentScale = ContentScale.Fit)
                IconButton(onClick = { full = false }, modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 12.dp)) { Icon(Icons.Default.Close, "Kép bezárása", tint = Color.White) }
            }
        }
    }
}

@Composable private fun RecordEditor(vm: CivilViewModel, s: Snapshot, r: CaseRecord) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var assign by rememberSaveable { mutableStateOf(false) }
    var memberSearch by rememberSaveable { mutableStateOf("") }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::attachPhoto) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Field("Cím *", r.title, { vm.recordDraft = r.copy(title = it) }, limit = 160)
        SelectField("Bejegyzés típusa", r.kind, s.settings.kinds.map { RecordKind.valueOf(it.id) to it.label }) { vm.recordDraft = r.copy(kind = it) }
        SelectField("Kategória", r.categoryId, s.settings.categories.filter { !it.hidden || it.id == r.categoryId }.map { it.id to it.label }) { vm.recordDraft = r.copy(categoryKey = it) }
        Field("Belső leírás", r.description, { vm.recordDraft = r.copy(description = it) }, multi = true)
        Text("A belső leírás és a felelősök adatai nem kerülnek a nyilvános megosztásba.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Field("Nyilvános összefoglaló (nem kötelező)", r.publicSummary, { vm.recordDraft = r.copy(publicSummary = it) }, multi = true, limit = 10000)
        Text("A megosztás a címből, a nyilvános összefoglalóból és az ügy fő adataiból készül. Ide csak közzétehető szöveget írj.", color = Muted, style = MaterialTheme.typography.bodySmall)
        DateField("Ügy / program dátuma *", r.date) { vm.recordDraft = r.copy(date = it) }
        Field("Helyszín / település", r.location, { vm.recordDraft = r.copy(location = it) }, limit = 300)
        LocationControls(vm, r)
        DateField("Határidő", r.deadline, optional = true) { vm.recordDraft = r.copy(deadline = it) }
        SelectField("Prioritás", r.priority, s.settings.priorities.map { Priority.valueOf(it.id) to it.label }) { vm.recordDraft = r.copy(priority = it) }
        SelectField("Státusz", r.status, s.settings.statuses.map { Status.valueOf(it.id) to it.label }) { vm.recordDraft = r.copy(status = it) }
        Section("Felelősök", "Több tag is hozzárendelhető egy bejegyzéshez.")
        if (r.memberIds.isNotEmpty()) Text(s.members.filter { it.id in r.memberIds }.joinToString(", ") { it.name })
        OutlinedButton(onClick = { focus.clearFocus(); keyboard?.hide(); assign = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Person, null); Spacer(Modifier.width(8.dp)); Text("Tagok hozzárendelése (" + r.memberIds.size + ")") }
        Section("Fényképek", "Legfeljebb 6 kép. A képek helyadatait és egyéb EXIF-adatait eltávolítjuk.")
        r.photoIds.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { id -> key(id) { Column(Modifier.weight(1f)) {
                Photo(vm, id, Modifier.fillMaxWidth().height(150.dp))
                TextButton(onClick = { vm.recordDraft = r.copy(photoIds = r.photoIds - id) }) { Icon(Icons.Default.Close, null, Modifier.size(16.dp)); Text("Eltávolítás") }
            } } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        } }
        OutlinedButton(onClick = { pickPhoto.launch(arrayOf("image/*")) }, enabled = r.photoIds.size < 6, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Text("Fénykép csatolása") }
        CameraButton(vm, r.photoIds.size < 6)
        AttachmentEditor(vm, r)
        Button(onClick = vm::saveRecord, enabled = !vm.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Icon(Icons.Default.Check, null); Spacer(Modifier.width(8.dp)); Text("Bejegyzés mentése") }
        TextButton(onClick = vm::back, modifier = Modifier.fillMaxWidth()) { Text("Mégse") }
        Spacer(Modifier.height(24.dp))
    }
    if (assign) AlertDialog(onDismissRequest = { assign = false }, title = { Text("Felelősök kiválasztása") }, text = {
        Column {
            OutlinedTextField(value = memberSearch, onValueChange = { memberSearch = it }, label = { Text("Tag keresése") }, singleLine = true)
            if (s.members.isEmpty()) Text("Előbb vegyél fel tagokat a Tagok menüpontban.", modifier = Modifier.padding(vertical = 16.dp))
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                items(s.members.filter { normalized(it.name).contains(normalized(memberSearch)) }, key = { it.id }) { member ->
                    CheckRow(member.name + if (!member.active) " (inaktív)" else "", member.id in (vm.recordDraft?.memberIds ?: emptyList())) { checked ->
                        val draft = vm.recordDraft ?: return@CheckRow
                        vm.recordDraft = draft.copy(memberIds = if (checked) (draft.memberIds + member.id).distinct() else draft.memberIds - member.id)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { assign = false }) { Text("Kész") } })
}

@Composable private fun RecordDetail(vm: CivilViewModel, s: Snapshot, r: CaseRecord) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Tag(s.settings.kind(r.kind)); Tag(s.settings.category(r)); Tag(s.settings.status(r.status)) }
        Text(r.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { runCatching { PlatformActions.share(context, r, s.members, s.settings) }.onFailure { vm.message = "A rendszermegosztó nem indítható." } }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("Megosztás")
            }
            OutlinedButton(onClick = { vm.editRecord(r) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Szerkesztés") }
        }
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) { Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoLine("Dátum", displayDate(r.date)); InfoLine("Helyszín", r.location.ifBlank { "Nincs megadva" })
            InfoLine("Határidő", displayDate(r.deadline)); InfoLine("Prioritás", s.settings.priority(r.priority))
            InfoLine("Felelősök", s.members.filter { it.id in r.memberIds }.joinToString(", ") { it.name }.ifBlank { "Nincs hozzárendelt tag" })
        } }
        if (r.description.isNotBlank()) {
            Section("Belső leírás", "Nem kerül a megosztott szövegbe")
            Text(r.description, style = MaterialTheme.typography.bodyLarge)
        }
        LocationDisplay(r)
        DocumentList(vm, r)
        Timeline(vm, r)
        OutlinedButton(onClick = { vm.reportIds = listOf(r.id) }, modifier = Modifier.fillMaxWidth()) { Text("PDF-beszámoló készítése") }
        if (r.photoIds.isNotEmpty()) {
            Section("Csatolt fényképek")
            r.photoIds.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { Photo(vm, it, Modifier.weight(1f).height(180.dp)) }; if (row.size == 1) Spacer(Modifier.weight(1f))
            } }
            OutlinedButton(onClick = { vm.confirmation = Confirmation("Megosztás fényképekkel", "A képeken arcok, rendszámok vagy más személyes adatok szerepelhetnek. Ellenőrizted, hogy a kiválasztott " + r.photoIds.size + " kép közzétehető?", "Képek megosztása") {
                vm.action { PlatformActions.sharePhotos(context, r, s.members, vm.repository) }
            } }, modifier = Modifier.fillMaxWidth()) { Text("Megosztás képekkel") }
        }
        Section("Ez kerül a megosztásba", "A tagnyilvántartás adatai és a belső leírás kimaradnak. A címet és a nyilvános szöveget is ellenőrizd.")
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(PublicExport.summary(r, s.members, s.settings), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { PlatformActions.copy(context, r, s.members, s.settings); vm.message = "Nyilvános összefoglaló a vágólapra másolva." }) { Text("Másolás vágólapra") }
            }
        }
        Text("Egyes alkalmazások (például a Facebook) a szöveget nem veszik át automatikusan. Ilyenkor használd a Másolás vágólapra gombot.", style = MaterialTheme.typography.bodySmall, color = Muted)
        OutlinedButton(onClick = { vm.closeRecord(r) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.CheckCircle, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(if (s.settings.isClosed(r)) "Ügy újranyitása" else "Ügy lezárása") }
        TextButton(onClick = { vm.deleteRecord(r) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = Red)) { Icon(Icons.Default.Delete, null); Text("Bejegyzés törlése") }
        Spacer(Modifier.height(20.dp))
    }
}
@Composable private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(label, color = Muted, style = MaterialTheme.typography.labelSmall); Text(value, style = MaterialTheme.typography.bodyLarge) }
}

@Composable private fun MemberEditor(vm: CivilViewModel, m: Member) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("A tag adatai belső használatra szolgálnak. A nyilvános ügymegosztás nem tartalmazza őket.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        Field("Teljes név *", m.name, { vm.memberDraft = m.copy(name = it) }, limit = 150)
        Field("Telefonszám", m.phone, { vm.memberDraft = m.copy(phone = it) }, keyboard = KeyboardType.Phone, limit = 50)
        Field("E-mail-cím", m.email, { vm.memberDraft = m.copy(email = it) }, keyboard = KeyboardType.Email, limit = 254)
        Field("Lakóhely (nem kötelező)", m.residence, { vm.memberDraft = m.copy(residence = it) }, limit = 300)
        val settings = vm.snapshot.collectAsStateWithLifecycle().value.settings
        SelectField("Feladatkör", m.roleId, listOf("" to "Egyedi szöveg / nincs megadva") + settings.roles.filter { !it.hidden || it.id == m.roleId }.map { it.id to it.label }) {
            vm.memberDraft = m.copy(roleId = it, role = settings.roles.find { role -> role.id == it }?.label ?: m.role)
        }
        if (m.roleId.isBlank()) Field("Egyedi feladatkör", m.role, { vm.memberDraft = m.copy(role = it) }, limit = 200)
        Field("Megjegyzések", m.notes, { vm.memberDraft = m.copy(notes = it) }, multi = true, limit = 10000)
        CheckRow("Aktív tag", m.active) { vm.memberDraft = m.copy(active = it) }
        Button(onClick = vm::saveMember, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Icon(Icons.Default.Check, null); Spacer(Modifier.width(8.dp)); Text("Tag mentése") }
        TextButton(onClick = vm::back, modifier = Modifier.fillMaxWidth()) { Text("Mégse") }
        Spacer(Modifier.height(24.dp))
    }
}
@Composable private fun MemberDetail(vm: CivilViewModel, s: Snapshot, m: Member) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Tag(if (m.active) "Aktív tag" else "Inaktív tag")
        Text(m.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (s.settings.role(m).isNotBlank()) Text(s.settings.role(m), color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { runCatching { PlatformActions.dial(context, m.phone) }.onFailure { vm.message = "Nincs híváskezelő alkalmazás a készüléken." } }, enabled = m.phone.isNotBlank(), modifier = Modifier.weight(1f)) { Icon(Icons.Default.Phone, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Hívás") }
            OutlinedButton(onClick = { runCatching { PlatformActions.email(context, m.email) }.onFailure { vm.message = "Nincs beállított levelezőalkalmazás." } }, enabled = m.email.isNotBlank(), modifier = Modifier.weight(1f)) { Icon(Icons.Default.Email, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("E-mail") }
        }
        Surface(shape = RoundedCornerShape(18.dp)) { Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            InfoLine("Telefonszám", m.phone.ifBlank { "Nincs megadva" }); InfoLine("E-mail-cím", m.email.ifBlank { "Nincs megadva" })
            InfoLine("Lakóhely", m.residence.ifBlank { "Nincs megadva" }); InfoLine("Feladatkör", s.settings.role(m).ifBlank { "Nincs megadva" })
            if (m.notes.isNotBlank()) InfoLine("Megjegyzések", m.notes)
        } }
        Button(onClick = { vm.editMember(m) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("Tag szerkesztése") }
        Section("Hozzárendelt ügyek")
        val records = s.records.filter { m.id in it.memberIds }
        if (records.isEmpty()) Text("Még nincs ehhez a taghoz rendelt bejegyzés.", color = Muted)
        records.forEach { RecordCard(vm, s, it) }
        TextButton(onClick = { vm.deleteMember(m) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = Red)) { Icon(Icons.Default.Delete, null); Text("Tag törlése") }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable private fun DataScreen(vm: CivilViewModel, s: Snapshot) {
    val context = LocalContext.current
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), vm::export)
    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), vm::export)
    val selectBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { vm.restoreUri = uri; vm.dataAction = "restore" } }
    val prefs = remember { context.getSharedPreferences("security", Context.MODE_PRIVATE) }
    var lock by remember { mutableStateOf(prefs.getBoolean("lock", true)) }
    val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF155C4F)) { Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Lock, null, tint = Gold)
            Text("A közösség adatai nálad maradnak.", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
            Text("Helyi, titkosított tárolás. Nincs felhő vagy előfizetés. Adatcsere csak kézzel indított helyi kapcsolaton.", color = Color(0xFFD6E7DD))
        } }
        Text(s.records.size.toString() + " bejegyzés · " + s.members.size + " tag · " + s.records.sumOf { it.photoIds.size } + " fénykép", color = Muted)
        Button(onClick = vm::editSettings, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Settings, null); Spacer(Modifier.width(8.dp)); Text("Beállítások és testreszabás") }
        Button(onClick = { vm.screen = Screen.SYNC }, modifier = Modifier.fillMaxWidth()) { Text("Helyi szinkronizálás") }
        Section("Biztonsági mentés", "Minden bejegyzés, tag, fénykép, dokumentum, ügyelőzmény és beállítás egy jelszóval titkosított .cof fájlba kerül. Legfeljebb 500 MB adattartalom.")
        Button(onClick = { vm.dataAction = "backup" }, modifier = Modifier.fillMaxWidth()) { Text("Titkosított mentés készítése") }
        OutlinedButton(onClick = { selectBackup.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Visszaállítás mentésből") }
        Text("A jelszó nem állítható helyre. Ments rendszeresen a készüléken kívülre is. Az alkalmazás eltávolítása törli a helyi nyilvántartást; az Android automatikus mentése ki van kapcsolva.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Section("CSV-export", "Excelben és más táblázatkezelőkben megnyitható, magyar fejlécű fájlok.")
        OutlinedButton(onClick = { vm.prepareExport("records"); createCsv.launch("civil_ugyek_" + LocalDate.now() + ".csv") }, modifier = Modifier.fillMaxWidth()) { Text("Ügyek – nyilvános adatok") }
        OutlinedButton(onClick = { vm.dataAction = "members" }, modifier = Modifier.fillMaxWidth()) { Text("Tagok – személyes adatok") }
        Text("Az ügyexport a belső leírást és a felelősök adatait nem tartalmazza. A CSV nem teljes mentés, és nem importálható vissza.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Section("Hozzáférés")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { Text("Készülékzár kérése", fontWeight = FontWeight.SemiBold); Text("Indításkor és legalább 1 perc háttérben töltött idő után.", style = MaterialTheme.typography.bodySmall, color = Muted) }
            Switch(checked = lock, onCheckedChange = { lock = it; prefs.edit().putBoolean("lock", it).apply() })
        }
        if (!secure) {
            Text("A készüléken nincs beállítva képernyőzár. A feloldás kérése csak beállított PIN, jelszó vagy minta esetén működik.", color = Red, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) { Text("Készülékzár beállítása") }
        }
        Section("Használati tudnivalók")
        Text("• A Megosztás gomb az Android rendszermegosztóját nyitja meg.\n• Fotó megosztásához külön jóváhagyás szükséges.\n• A helyi szinkronizálás a teljes közös nyilvántartást, a tagadatokat és mellékleteket is átadja a jóváhagyott telefonnak.\n• A rendszeres mentés továbbra is szükséges.\n• Nincs automatikus háttérszinkronizálás; találkozáskor kézzel indítsátok.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider()
        Text(stringResource(R.string.app_name) + "\nVerzió: " + BuildConfig.VERSION_NAME + "\nSzervezetek és közösségek ügyeihez.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(20.dp))
    }
    vm.dataAction?.let { action ->
        DataActionDialog(action, onDismiss = { vm.dataAction = null; vm.restoreUri = null }, onConfirm = { password ->
            vm.dataAction = null
            when (action) {
                "members" -> { vm.prepareExport("members"); createCsv.launch("civil_tagok_" + LocalDate.now() + ".csv") }
                "backup" -> { vm.prepareExport("backup", password); createBackup.launch("civil_mentes_" + LocalDate.now() + ".cof") }
                "restore" -> vm.restore(password)
            }
        })
    }
}

@Composable private fun DataActionDialog(action: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var accepted by remember { mutableStateOf(false) }
    val needsPassword = action != "members"
    val valid = accepted && (!needsPassword || (password.length >= 8 && (action != "backup" || password == repeat)))
    AlertDialog(onDismissRequest = onDismiss, title = { Text(when (action) { "backup" -> "Titkosított teljes mentés"; "restore" -> "Adatok visszaállítása"; else -> "Személyes adatok exportja" }) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(when (action) {
                "backup" -> "A mentés minden tag nevét, telefonszámát, e-mail-címét és egyéb belső adatát is tartalmazza. Válassz legalább 8 karakteres, egyedi jelszót."
                "restore" -> "A kiválasztott mentés a jelenlegi teljes nyilvántartás helyére kerül. A mostani állapotot előbb mentsd el, ha meg szeretnéd tartani."
                else -> "A CSV minden tag nevét, telefonszámát, e-mail-címét, lakóhelyét, feladatkörét, megjegyzését és státuszát tartalmazza. A fájl nem titkosított."
            })
            if (needsPassword) {
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text(if (action == "restore") "A mentés jelszava" else "Jelszó (legalább 8 karakter)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (action == "backup") OutlinedTextField(value = repeat, onValueChange = { repeat = it }, label = { Text("Jelszó ismétlése") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(), isError = repeat.isNotBlank() && repeat != password)
            }
            CheckRow(when (action) {
                "restore" -> "Jóváhagyom a jelenlegi adatok lecserélését."
                "backup" -> "Jóváhagyom a személyes adatok titkosított mentését, és megőrzöm a jelszót."
                else -> "Jóváhagyom a személyes adatok exportálását, és gondoskodom a fájl védelméről."
            }, accepted) { accepted = it }
        }
    }, confirmButton = { TextButton(onClick = { onConfirm(password); password = ""; repeat = "" }, enabled = valid) { Text(if (action == "restore") "Visszaállítás" else "Exportálás") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } })
}
