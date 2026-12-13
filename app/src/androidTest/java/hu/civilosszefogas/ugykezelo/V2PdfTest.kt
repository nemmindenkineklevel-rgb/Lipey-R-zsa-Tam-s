package hu.civilosszefogas.ugykezelo

import android.app.Application
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.content.Intent
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.export.*
import hu.civilosszefogas.ugykezelo.ui.PlatformActions
import hu.civilosszefogas.ugykezelo.security.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.ByteArrayOutputStream
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class V2PdfTest {
    @Test fun independentOptionsGenerateFourReadablePdfFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = LocalRepository(context, AesLocalCipher { SecretKeySpec(ByteArray(32) { 9 }, "AES") }, "pdf-options-test.db")
        try {
            repo.load()
            val member = Member(name = "Próba Felelős", phone = "+36301112233", email = "felelos@example.org")
            val record = CaseRecord(title = "Gyalogosátjáró rendbetétele", location = "Közösségi tér",
                description = "BIZALMAS LEÍRÁS. Kapcsolat: ${member.name}, ${member.phone}, ${member.email}",
                publicSummary = "NYILVÁNOS ÖSSZEFOGLALÓ. A közösség helyszíni szemlét tartott.", memberIds = listOf(member.id),
                updates = listOf(CaseUpdate(text = "BELSŐ FEJLEMÉNY"), CaseUpdate(text = "NYILVÁNOS FEJLEMÉNY", public = true)))
            val snapshot = Snapshot(records = listOf(record), members = listOf(member), settings = AppSettings(organization = "Településekért Civil Közösség"))
            val destination = File(context.getExternalFilesDir(null), "pdf-options").apply { mkdirs() }
            for (internal in listOf(false, true)) for (assignees in listOf(false, true)) {
                val file = PdfReport.create(context, snapshot, listOf(record), ReportOptions(internal = internal, assignees = assignees), repo)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { pdf ->
                        assertTrue(pdf.pageCount > 0)
                        for (index in 0 until pdf.pageCount) pdf.openPage(index).use { p ->
                            val image = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
                            p.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); image.recycle()
                        }
                    }
                }
                file.copyTo(File(destination, "internal-${internal}_assignees-${assignees}.pdf"), overwrite = true)
            }
            Unit
        } finally { repo.close(); context.deleteDatabase("pdf-options-test.db") }
    }
    @Test fun actualMultipageReportRendersAndSharesWithReadGrant() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = LocalRepository(context, AesLocalCipher { SecretKeySpec(ByteArray(32) { 8 }, "AES") }, "pdf-test.db")
        try {
            repo.load()
            val bitmap = Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); canvas.drawColor(Color.rgb(208,226,213))
            val paint = Paint().apply { color = Color.rgb(21,92,79); textSize = 32f }
            canvas.drawText("Helyszíni szemle - tesztkép", 24f,180f,paint)
            val photo = repo.addPhoto(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG,90,it) }.toByteArray()); bitmap.recycle()
            val member = Member(name = "Teszt Szervező", phone = "+36301112233"); repo.saveMember(member)
            repo.saveSettings(AppSettings(organization = "Településekért Civil Közösség"))
            val r = CaseRecord(title = "Gyalogosátjáró rendbetétele", location = "Közösségi tér, főbejárat", photoIds = listOf(photo), memberIds = listOf(member.id),
                description = "BELSŐ INFORMÁCIÓ", publicSummary = "A közösség önkéntesei helyszíni bejárást tartottak. Az ő és ű betűket is helyesen kell megjeleníteni.",
                updates = (1..24).map { CaseUpdate(text = "${it}. fejlemény: egyeztetés a közösségi tér állapotáról. A következő lépés a javítások előkészítése és a felelősök kijelölése.", public = true) })
            repo.saveRecord(r)
            val file = PdfReport.create(context, repo.snapshot.value, repo.snapshot.value.records, ReportOptions(photos = true), repo)
            assertTrue(file.length() > 5000)
            ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    assertTrue(pdf.pageCount >= 2)
                    for (index in 0 until pdf.pageCount) pdf.openPage(index).use { p ->
                        val image = Bitmap.createBitmap(p.width,p.height,Bitmap.Config.ARGB_8888)
                        p.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); image.recycle()
                    }
                }
            }
            val share = PlatformActions.shareFileIntent(context,file,"application/pdf")
            assertEquals("application/pdf", share.type); assertEquals(Intent.ACTION_SEND,share.action)
            assertTrue(share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals("content",share.clipData!!.getItemAt(0).uri.scheme)
            val destination = File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
            file.copyTo(File(destination,"Pelda_beszamolo.pdf"),overwrite = true)
            Unit
        } finally { repo.close(); context.deleteDatabase("pdf-test.db") }
    }
}
