package hu.civilosszefogas.ugykezelo.export

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import hu.civilosszefogas.ugykezelo.data.Repository
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

data class ReportOptions(
    val title: String = "Közösségi beszámoló",
    val internal: Boolean = false,
    val photos: Boolean = false,
    val assignees: Boolean = false
) {
    val containsPrivateData: Boolean get() = internal || assignees
    val notice: String get() = when {
        internal && assignees -> "BELSŐ BESZÁMOLÓ - személyes adatokat is tartalmazhat."
        internal -> "BELSŐ BESZÁMOLÓ - felelősök és elérhetőségeik nélkül."
        assignees -> "BESZÁMOLÓ FELELŐSÖKKEL - belső leírás és belső előzmények nélkül."
        else -> "NYILVÁNOS BESZÁMOLÓ - belső jegyzetek és tagelérhetőségek nélkül."
    }
}

object PdfReport {
    private fun reportText(value: String, s: Snapshot, options: ReportOptions): String =
        if (options.internal && options.assignees) value else PublicExport.redact(value, s.members)

    fun textFor(r: CaseRecord, s: Snapshot, options: ReportOptions): String {
        val body = if (!options.internal) PublicExport.summary(r, s.members, s.settings) else reportText(buildString {
            appendLine(s.settings.organization + " • " + s.settings.kind(r.kind)); appendLine(r.title); appendLine()
            appendLine("Kategória: ${s.settings.category(r)}"); appendLine("Dátum: ${displayDate(r.date)}")
            appendLine("Helyszín: ${r.location.ifBlank { "Nincs megadva" }}")
            if (r.latitude != null) appendLine("GPS: ${r.latitude}, ${r.longitude}")
            appendLine("Állapot: ${s.settings.status(r.status)} • Prioritás: ${s.settings.priority(r.priority)}")
            if (r.deadline.isNotBlank()) appendLine("Határidő: ${displayDate(r.deadline)}")
            if (r.publicSummary.isNotBlank()) { appendLine(); appendLine(r.publicSummary) }
            if (r.description.isNotBlank()) { appendLine(); appendLine("BELSŐ LEÍRÁS"); appendLine(r.description) }
            if (r.attachments.isNotEmpty()) { appendLine(); appendLine("DOKUMENTUMOK"); r.attachments.forEach { appendLine(it.name) } }
            if (r.updates.isNotEmpty()) { appendLine(); appendLine("ÜGYELŐZMÉNYEK") }
            r.updates.sortedBy { it.timestamp }.forEach { appendLine(DateTimeFormatter.ofPattern("yyyy. MM. dd. HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it.timestamp)) + " • " + it.text) }
        }.trim(), s, options)
        return buildString {
            append(body)
            if (options.assignees) {
                val members = s.members.filter { it.id in r.memberIds }
                if (members.isNotEmpty()) {
                    appendLine(); appendLine(); appendLine("FELELŐSÖK")
                    members.forEach { appendLine(listOf(it.name, it.phone, it.email).filter(String::isNotBlank).joinToString(" • ")) }
                }
            }
        }.trim()
    }
    suspend fun create(context: Context, snapshot: Snapshot, records: List<CaseRecord>, options: ReportOptions, repository: Repository): File = withContext(Dispatchers.IO) {
        require(records.size in 1..50) { "Egy beszámolóba 1–50 bejegyzés választható." }
        require(!options.photos || records.sumOf { it.photoIds.size } <= 30) { "Egy PDF-be legfeljebb 30 kép kerülhet. Válassz kevesebb ügyet, vagy készíts PDF-et képek nélkül." }
        val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "beszamolo_${LocalDate.now()}_${UUID.randomUUID().toString().take(8)}.pdf")
        try {
            val document = PdfDocument()
            val label = when {
                options.internal -> "BELSŐ HASZNÁLAT"
                options.assignees -> "FELELŐSÖK ADATAIVAL"
                else -> "KÖZÖSSÉGI BESZÁMOLÓ"
            }
            val writer = Pages(document, reportText(snapshot.settings.organization, snapshot, options), label)
            try {
                writer.paragraph(reportText(options.title, snapshot, options), 24f, true)
                writer.paragraph("Készült: ${displayDate(LocalDate.now().toString())} • ${records.size} bejegyzés", 10f)
                writer.paragraph(options.notice, 9f)
                records.forEachIndexed { index, record ->
                    writer.rule()
                    writer.paragraph("${index + 1}. " + reportText(record.title, snapshot, options), 17f, true)
                    writer.paragraph(textFor(record, snapshot, options).lineSequence().drop(2).joinToString("\n").trimStart(), 11f)
                    if (options.photos) record.photoIds.forEachIndexed { photoIndex, id ->
                        val bytes = requireNotNull(repository.photo(id)) { "Egy fénykép nem található." }
                        val source = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Egy fénykép sérült." }
                        val longest = maxOf(source.width, source.height)
                        val bitmap = if (longest > 1000) Bitmap.createScaledBitmap(source, maxOf(1, source.width * 1000 / longest), maxOf(1, source.height * 1000 / longest), true) else source
                        try { writer.image(bitmap, "${photoIndex + 1}. fénykép") }
                        finally { if (bitmap !== source) bitmap.recycle(); source.recycle() }
                    }
                }
                writer.finish()
                file.outputStream().use(document::writeTo)
            } finally { writer.finish(); document.close() }
            file
        } catch (e: Exception) { file.delete(); throw e }
    }
    private class Pages(val document: PdfDocument, val organization: String, val label: String) {
        private val ink = Color.rgb(32, 56, 47)
        private val green = Color.rgb(21, 92, 79)
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private var page: PdfDocument.Page? = null
        private var number = 0
        private var y = 100f
        private val width = 499
        private fun start() {
            page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create()); y = 104f
            val c = page!!.canvas
            c.drawColor(Color.WHITE)
            paint.color = green; c.drawRect(0f, 0f, 595f, 8f, paint)
            paint.textSize = 12f; paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            val heading = StaticLayout.Builder.obtain(organization, 0, organization.length, paint, width).setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            c.save(); c.translate(48f, 30f); heading.draw(c); c.restore()
            paint.textSize = 9f; paint.typeface = Typeface.DEFAULT; paint.color = Color.DKGRAY
            c.drawText(label, 48f, 82f, paint)
        }
        private fun end() {
            page?.let { p ->
                paint.color = Color.LTGRAY; p.canvas.drawLine(48f, 790f, 547f, 790f, paint)
                paint.color = Color.DKGRAY; paint.textSize = 9f; paint.typeface = Typeface.DEFAULT
                p.canvas.drawText("${number}. oldal", 48f, 809f, paint)
                p.canvas.drawText("Ügykezelő • offline beszámoló", 393f, 809f, paint)
                document.finishPage(p); page = null
            }
        }
        private fun ensure(height: Float) { if (page == null) start(); if (y + height > 770) { end(); start() } }
        fun paragraph(value: String, size: Float, bold: Boolean = false) {
            val text = value.replace('\t', ' ')
            val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = ink; typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL) }
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, style, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            for (line in 0 until layout.lineCount) {
                val height = (layout.getLineBottom(line) - layout.getLineTop(line)).toFloat() + 4f
                ensure(height)
                val canvas = page!!.canvas
                canvas.save(); canvas.clipRect(48f, y, 547f, y + height - 4f)
                canvas.translate(48f, y - layout.getLineTop(line)); layout.draw(canvas); canvas.restore()
                y += height
            }
            y += 10
        }
        fun rule() { ensure(24f); paint.color = Color.rgb(216, 230, 222); page!!.canvas.drawLine(48f, y, 547f, y, paint); y += 20 }
        fun image(bitmap: Bitmap, label: String) {
            val scale = minOf(width.toFloat() / bitmap.width, 260f / bitmap.height)
            val w = bitmap.width * scale; val h = bitmap.height * scale
            ensure(h + 42)
            page!!.canvas.drawBitmap(bitmap, null, RectF(48f, y, 48f + w, y + h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            y += h + 6; paragraph(label, 9f)
        }
        fun finish() { end() }
    }
}
