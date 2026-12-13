package hu.civilosszefogas.ugykezelo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = UiTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2UiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = androidx.lifecycle.ViewModelProvider(rule.activity)[hu.civilosszefogas.ugykezelo.ui.CivilViewModel::class.java]
    private val repo get() = vm.repository
    @Before fun resetState() {
        runBlocking {
            repo.load()
            repo.snapshot.value.records.toList().forEach { repo.deleteRecord(it.id) }
            repo.snapshot.value.members.toList().forEach { repo.deleteMember(it.id) }
            repo.saveSettings(AppSettings())
        }
        rule.waitForIdle()
    }
    private fun click(text: String) {
        if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()) rule.onNodeWithTag("settings_list").performScrollToNode(hasText(text))
        val node = rule.onNodeWithText(text)
        try { node.assertIsDisplayed() } catch (_: AssertionError) { node.performScrollTo() }
        node.performClick()
    }
    private fun screenshot(name: String) {
        rule.waitForIdle(); val dir = File("build/verification").apply { mkdirs() }
        rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File(dir,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }
    @Test fun renameOrganizationAndAddCustomCategoryThroughSettings() {
        rule.onNodeWithContentDescription("Testreszabás").performClick()
        rule.onNodeWithText("Összefogás / szervezet neve").performTextReplacement("Országos Tesztközösség")
        click("Új kategória")
        rule.onNodeWithText("Megjelenő szöveg").performTextInput("Szociális segítség")
        click("Rendben")
        click("Beállítások mentése")
        rule.waitUntil(60000) { repo.snapshot.value.settings.organization == "Országos Tesztközösség" }
        assertTrue(repo.snapshot.value.settings.categories.any { it.label == "Szociális segítség" })
    }
    @Test fun quickRecordTimelineAndPublicReportConsentWork() {
        click("Gyors helyszíni rögzítés")
        rule.onNodeWithText("Cím *").performTextInput("Új gyors ügy")
        click("Bejegyzés mentése")
        try { rule.waitUntil(15000) { repo.snapshot.value.records.any { it.title == "Új gyors ügy" } } }
        catch (e: Throwable) {
            val vm = androidx.lifecycle.ViewModelProvider(rule.activity)[hu.civilosszefogas.ugykezelo.ui.CivilViewModel::class.java]
            println("QUICK_DIAGNOSTIC: screen=${vm.screen}; busy=${vm.busy}; message=${vm.message}; draft=${vm.recordDraft}")
            println(rule.onRoot().printToString()); throw e
        }
        click("Új fejlemény rögzítése")
        rule.onNodeWithText("Mi történt?").performTextInput("Helyszíni szemle megtörtént.")
        click("Rögzítés")
        rule.waitUntil(60000) { repo.snapshot.value.records.any { r -> r.updates.any { it.text == "Helyszíni szemle megtörtént." } } }
        click("PDF-beszámoló készítése")
        click("Belső leírás és előzmények")
        rule.onNodeWithText("Előnézet készítése").assertIsNotEnabled()
        click("Jóváhagyom a kiválasztott adatok exportját; a képek tartalmát is ellenőrzöm.")
        rule.onNodeWithText("Előnézet készítése").assertIsEnabled()
        click("Felelősök és elérhetőségeik")
        rule.onNodeWithText("Előnézet készítése").assertIsNotEnabled()
        click("Belső leírás és előzmények")
        rule.onNodeWithText("Előnézet készítése").assertIsNotEnabled()
        click("Jóváhagyom a kiválasztott adatok exportját; a képek tartalmát is ellenőrzöm.")
        rule.onNodeWithText("Előnézet készítése").assertIsEnabled()
    }
    @Test fun darkModeAndSmallDashboardRender() {
        runBlocking { repo.saveSettings(AppSettings(theme = ThemeMode.DARK)) }
        rule.waitForIdle(); screenshot("dashboard-dark.png")
        rule.onNodeWithContentDescription("Testreszabás").performClick()
        screenshot("settings-dark.png")
        rule.onNodeWithText("Összefogás / szervezet neve").assertIsDisplayed()
    }
}
