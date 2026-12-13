package hu.civilosszefogas.ugykezelo.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import hu.civilosszefogas.ugykezelo.CivilApp
import hu.civilosszefogas.ugykezelo.data.Photos
import hu.civilosszefogas.ugykezelo.data.Documents
import hu.civilosszefogas.ugykezelo.data.LocationCapture
import hu.civilosszefogas.ugykezelo.notifications.Reminders
import hu.civilosszefogas.ugykezelo.export.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.sync.LocalSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { DASHBOARD, RECORDS, MEMBERS, DATA, SETTINGS, SYNC, QUICK, RECORD_DETAIL, RECORD_EDIT, MEMBER_DETAIL, MEMBER_EDIT }
data class Confirmation(val title: String, val text: String, val button: String, val action: () -> Unit)

class CivilViewModel(app: Application) : AndroidViewModel(app) {
    val repository = (app as CivilApp).repository
    val snapshot = repository.snapshot
    val localSync = LocalSync(repository, app.cacheDir, viewModelScope)
    var screen by mutableStateOf(Screen.DASHBOARD)
    var selectedId by mutableStateOf("")
    var filter by mutableStateOf(RecordFilter())
    var memberQuery by mutableStateOf("")
    var memberActive by mutableStateOf<Boolean?>(null)
    var recordDraft by mutableStateOf<CaseRecord?>(null)
    var memberDraft by mutableStateOf<Member?>(null)
    var busy by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var loadError by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var confirmation by mutableStateOf<Confirmation?>(null)
    var settingsDraft by mutableStateOf<AppSettings?>(null)
    var categoryReassignments by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var reportIds by mutableStateOf<List<String>?>(null)
    var previewFile by mutableStateOf<File?>(null)
    var previewMime by mutableStateOf("application/pdf")
    var previewInternal by mutableStateOf(false)
    var pendingSaveFile: File? = null
    var cameraFile: File? = null
    var dataAction by mutableStateOf<String?>(null)
    var restoreUri: Uri? = null
    var pendingExport = ""
    private var backupPassword: CharArray? = null

    init { reload(); viewModelScope.launch { localSync.state.collect { if(it.success) Reminders.schedule(getApplication(), snapshot.value.settings) } } }
    fun reload() { viewModelScope.launch {
        loading = true; loadError = null
        try { repository.load(); if (recordDraft == null) repository.cleanOrphanPhotos(); Reminders.schedule(getApplication(), snapshot.value.settings) } catch (e: Exception) { loadError = "A helyi adatok nem olvashatók. Nem töröltünk semmit. " + (e.localizedMessage ?: "") }
        finally { loading = false }
    } }
    fun action(success: String? = null, block: suspend () -> Unit) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            try { block(); Reminders.schedule(getApplication(), snapshot.value.settings); if (success != null) message = success }
            catch (e: Exception) { message = "A művelet nem sikerült. " + (e.localizedMessage ?: "Próbáld újra.") }
            finally { busy = false }
        }
    }
    fun record(id: String) { selectedId = id; screen = Screen.RECORD_DETAIL }
    fun member(id: String) { selectedId = id; screen = Screen.MEMBER_DETAIL }
    fun editRecord(r: CaseRecord? = null, kind: RecordKind = RecordKind.CASE) {
        val settings = snapshot.value.settings
        val category = if (kind == RecordKind.EVENT) Category.COMMUNITY else Category.OTHER
        val categoryKey = settings.categories.firstOrNull { it.id == category.name && !it.hidden }?.id ?: settings.categories.first { !it.hidden }.id
        recordDraft = r ?: CaseRecord(kind = kind, category = category, categoryKey = categoryKey, status = if (Status.OPEN.name !in settings.closedStatuses) Status.OPEN else settings.openingStatus(), memberIds = listOf(settings.currentMemberId).filter { id -> snapshot.value.members.any { it.id == id } })
        screen = Screen.RECORD_EDIT
    }
    fun quickRecord() { editRecord(); screen = Screen.QUICK }
    fun editSettings() { settingsDraft = snapshot.value.settings; categoryReassignments = emptyMap(); screen = Screen.SETTINGS }
    fun categoryUseCount(id: String): Int = snapshot.value.records.count { (categoryReassignments[it.categoryId] ?: it.categoryId) == id }
    fun removeCategory(id: String, replacementId: String? = null) {
        val settings = settingsDraft ?: return
        if (settings.categories.none { it.id == id }) return
        val remaining = settings.categories.filterNot { it.id == id }
        if (remaining.none { !it.hidden }) { message = "Legalább egy kategória maradjon választható."; return }
        if (categoryUseCount(id) > 0 && remaining.none { it.id == replacementId && !it.hidden }) {
            message = "Válassz új kategóriát az érintett ügyeknek."; return
        }
        if (replacementId != null) {
            categoryReassignments = categoryReassignments.mapValues { (_, target) -> if (target == id) replacementId else target }
            if (snapshot.value.records.any { it.categoryId == id }) categoryReassignments = categoryReassignments + (id to replacementId)
        }
        settingsDraft = settings.copy(categories = remaining)
    }
    fun saveSettings() {
        val settings = settingsDraft ?: return
        validateSettings(settings)?.let { message = it; return }
        val reassignments = categoryReassignments
        action("Beállítások mentve.") {
            repository.saveSettings(settings, reassignments)
            if (filter.categoryKey != null && settings.categories.none { it.id == filter.categoryKey })
                filter = filter.copy(categoryKey = reassignments[filter.categoryKey])
            if (filter.category != null && settings.categories.none { it.id == filter.category?.name })
                filter = filter.copy(category = null)
            settingsDraft = null; categoryReassignments = emptyMap(); screen = Screen.DATA
        }
    }
    fun editMember(m: Member? = null) { memberDraft = m ?: Member(); screen = Screen.MEMBER_EDIT }
    fun saveRecord() {
        val r = recordDraft ?: return
        validateRecord(r)?.let { message = it; return }
        action("Bejegyzés mentve.") { repository.saveRecord(r); recordDraft = null; record(r.id) }
    }
    fun saveMember() {
        val m = memberDraft ?: return
        validateMember(m)?.let { message = it; return }
        action("Tag mentve.") { repository.saveMember(m); memberDraft = null; member(m.id) }
    }
    fun back() {
        when (screen) {
            Screen.SYNC -> action { localSync.stopAndWait(); screen = Screen.DATA }
            Screen.RECORD_EDIT, Screen.QUICK, Screen.MEMBER_EDIT -> confirmation = Confirmation("Kilépsz a szerkesztésből?", "A még nem mentett módosítások elvesznek.", "Elvetés") {
                val recordEditing = screen != Screen.MEMBER_EDIT
                val id = if (recordEditing) recordDraft?.id else memberDraft?.id
                recordDraft = null; memberDraft = null
                action {
                    repository.cleanOrphanPhotos()
                    if (recordEditing && snapshot.value.records.any { it.id == id }) record(id!!)
                    else if (!recordEditing && snapshot.value.members.any { it.id == id }) member(id!!)
                    else screen = if (recordEditing) Screen.RECORDS else Screen.MEMBERS
                }
            }
            Screen.RECORD_DETAIL -> screen = Screen.RECORDS
            Screen.MEMBER_DETAIL -> screen = Screen.MEMBERS
            Screen.SETTINGS -> if (settingsDraft == snapshot.value.settings) { settingsDraft = null; categoryReassignments = emptyMap(); screen = Screen.DATA } else confirmation = Confirmation("Elveted a beállításokat?", "A még nem mentett változtatások elvesznek.", "Elvetés") { settingsDraft = null; categoryReassignments = emptyMap(); screen = Screen.DATA }
            else -> screen = Screen.DASHBOARD
        }
    }
    fun attachPhoto(uri: Uri) {
        val draftId = recordDraft?.id ?: return
        if ((recordDraft?.photoIds?.size ?: 0) >= 6) { message = "Legfeljebb 6 kép csatolható."; return }
        action("Fénykép csatolva.") {
            val bytes = withContext(Dispatchers.IO) { Photos.import(getApplication(), uri) }
            val id = repository.addPhoto(bytes)
            if (recordDraft?.id == draftId) recordDraft = recordDraft?.copy(photoIds = recordDraft!!.photoIds + id)
        }
    }
    fun closeRecord(r: CaseRecord) { action("Állapot frissítve.") { val s = snapshot.value.settings; repository.saveRecord(r.copy(status = if (s.isClosed(r)) s.openingStatus() else s.closingStatus())) } }
    fun attachDocument(uri: Uri) {
        val draftId = recordDraft?.id ?: return
        if ((recordDraft?.attachments?.size ?: 0) >= 12) { message = "Legfeljebb 12 dokumentum csatolható."; return }
        action("Dokumentum csatolva.") {
            val (attachment, bytes) = withContext(Dispatchers.IO) { Documents.import(getApplication(), uri) }
            repository.addDocument(attachment, bytes)
            if (recordDraft?.id == draftId) recordDraft = recordDraft?.copy(attachments = recordDraft!!.attachments + attachment)
        }
    }
    fun addUpdate(recordId: String, text: String, public: Boolean) {
        if (text.isBlank()) return
        action("Ügyelőzmény rögzítve.") {
            val r = snapshot.value.records.first { it.id == recordId }
            repository.saveRecord(r.copy(updates = r.updates + CaseUpdate(text = text.trim(), public = public)))
        }
    }
    fun captureLocation() {
        val draftId = recordDraft?.id ?: return
        action {
            try {
                val location = LocationCapture.current(getApplication())
                if (recordDraft?.id == draftId) recordDraft = recordDraft?.copy(latitude = location.latitude, longitude = location.longitude)
                message = "Helyszín rögzítve (pontosság kb. ${location.accuracy.toInt()} m)."
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) { message = "25 másodpercen belül nem érkezett helyadat. Szabad ég alatt próbáld újra, vagy írd be a helyszínt." }
        }
    }
    fun cameraUri(): Uri {
        cameraFile?.delete()
        cameraFile = File.createTempFile("camera-", ".jpg", File(getApplication<Application>().cacheDir, "shared").apply { mkdirs() })
        return PlatformActions.fileUri(getApplication(), cameraFile!!)
    }
    fun cameraResult(ok: Boolean) {
        val file = cameraFile ?: return; cameraFile = null
        if (!ok) { file.delete(); return }
        val draftId = recordDraft?.id ?: run { file.delete(); return }
        action("Fénykép csatolva.") {
            try {
                require(recordDraft!!.photoIds.size < 6)
                val bytes = withContext(Dispatchers.IO) { Photos.import(getApplication(), Uri.fromFile(file)) }
                val id = repository.addPhoto(bytes)
                if (recordDraft?.id == draftId) recordDraft = recordDraft?.copy(photoIds = recordDraft!!.photoIds + id)
            } finally { file.delete() }
        }
    }
    fun createReport(options: ReportOptions, selected: Set<String>) {
        val s = snapshot.value
        val records = s.records.filter { it.id in selected }
        reportIds = null
        action { previewFile = PdfReport.create(getApplication(), s, records, options, repository); previewMime = "application/pdf"; previewInternal = options.containsPrivateData }
    }
    fun openDocument(attachment: Attachment) {
        action {
            val file = PlatformActions.documentFile(getApplication(), attachment, repository)
            if (attachment.mime == "application/pdf") { previewFile = file; previewMime = attachment.mime; previewInternal = true }
            else PlatformActions.viewFile(getApplication(), file, attachment.mime)
        }
    }
    fun saveFile(uri: Uri?) {
        val file = pendingSaveFile; pendingSaveFile = null
        if (uri == null || file == null) return
        action("Dokumentum mentve.") { withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openOutputStream(uri, "wt").use { output -> file.inputStream().use { it.copyTo(requireNotNull(output)) } } } }
    }
    fun deleteRecord(r: CaseRecord) { confirmation = Confirmation("Bejegyzés törlése", "A bejegyzés és a hozzá tartozó képek törlődnek. Ez nem vonható vissza.", "Törlés") {
        action("Bejegyzés törölve.") { repository.deleteRecord(r.id); screen = Screen.RECORDS }
    } }
    fun deleteMember(m: Member) { confirmation = Confirmation("Tag törlése", "A tag adatai és ügyhozzárendelései törlődnek. Az ügyek megmaradnak. A korábban exportált fájlokat ez nem módosítja.", "Törlés") {
        action("Tag törölve.") { repository.deleteMember(m.id); screen = Screen.MEMBERS }
    } }
    fun prepareExport(kind: String, password: String = "") { pendingExport = kind; backupPassword?.fill('\u0000'); backupPassword = password.toCharArray() }
    fun export(uri: Uri?) {
        if (uri == null) { backupPassword?.fill('\u0000'); backupPassword = null; pendingExport = ""; return }
        val kind = pendingExport; val password = backupPassword; backupPassword = null; pendingExport = ""
        action("A fájl mentése elkészült.") {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt").use { stream ->
                        requireNotNull(stream) { "A célfájl nem írható." }
                        when (kind) {
                            "backup" -> repository.backup(stream, requireNotNull(password))
                            "members" -> stream.write(PublicExport.membersCsv(snapshot.value.members, snapshot.value.settings).toByteArray(Charsets.UTF_8))
                            "records" -> stream.write(PublicExport.recordsCsv(snapshot.value).toByteArray(Charsets.UTF_8))
                            else -> error("Az exportálást indítsd újra.")
                        }
                    }
                }
            } catch (e: Exception) {
                runCatching { android.provider.DocumentsContract.deleteDocument(getApplication<Application>().contentResolver, uri) }
                throw e
            } finally { password?.fill('\u0000') }
        }
    }
    fun restore(password: String) {
        val uri = restoreUri ?: return; restoreUri = null
        action {
            try {
                withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openInputStream(uri).use { repository.restore(requireNotNull(it), password.toCharArray()) } }
                filter = RecordFilter(); memberQuery = ""; screen = Screen.DASHBOARD; message = "Az adatok, dokumentumok és beállítások visszaállítva."
            } catch (e: Exception) { message = "A visszaállítás nem sikerült: hibás jelszó, sérült vagy nem támogatott mentés. A korábbi adatok megmaradtak." }
        }
    }
    override fun onCleared() { localSync.stop(); backupPassword?.fill('\u0000'); super.onCleared() }
}
