package hu.civilosszefogas.ugykezelo

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.ui.PlatformActions
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val repo get() = (rule.activity.application as CivilApp).repository
    @Before fun setup() {
        runBlocking {
            repo.load()
            repo.snapshot.value.records.toList().forEach { repo.deleteRecord(it.id) }
            repo.snapshot.value.members.toList().forEach { repo.deleteMember(it.id) }
        }
        Intents.init()
        intending(hasAction(Intent.ACTION_CHOOSER)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
        intending(hasAction(Intent.ACTION_DIAL)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
        intending(hasAction(Intent.ACTION_SENDTO)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
        rule.waitForIdle()
    }
    @After fun teardown() { Intents.release() }
    private fun back() {
        rule.waitUntil(60000) { rule.onAllNodesWithText("Dolgozom az adatokkal…").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("Vissza").performClick()
        rule.waitForIdle()
    }

    // Software-only emulators can show a System UI ANR above the tested app.
    // Dismiss only that system dialog; never hide an ANR of our application.
    private fun dismissSystemUiAnr() {
        val automation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        val root = automation.rootInActiveWindow ?: return
        if (root.findAccessibilityNodeInfosByText("System UI isn't responding").isNotEmpty()) {
            root.findAccessibilityNodeInfosByText("Wait").firstOrNull()
                ?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
            automation.waitForIdle(500, 5000)
        }
    }

    @Test fun createMemberAssignCaseShareCloseAndFind() {
        rule.onNodeWithText("Tagok").performClick()
        rule.onNodeWithTag("new_item").performClick()
        rule.onNodeWithText("Teljes név *").performTextInput("Próba Szervező")
        rule.onNodeWithText("Telefonszám").performTextInput("+36301112233")
        rule.onNodeWithText("E-mail-cím").performTextInput("proba@example.org")
        rule.onNodeWithText("Tag mentése").performScrollTo().performClick()
        rule.waitUntil(60000) { repo.snapshot.value.members.size == 1 }
        rule.waitForIdle()
        rule.onNodeWithText("Hívás").performClick()
        assertTrue(Intents.getIntents().any { it.action == Intent.ACTION_DIAL && it.data.toString().contains("36301112233") })
        rule.onNodeWithText("E-mail").performClick()
        assertTrue(Intents.getIntents().any { it.action == Intent.ACTION_SENDTO })
        back()
        rule.onNodeWithText("Ügyek").performClick()
        rule.onNodeWithTag("new_item").performClick()
        rule.onNodeWithText("Cím *").performTextInput("HÉV átjáró ellenőrzése")
        rule.onNodeWithText("Belső leírás").performScrollTo().performTextInput("BELSŐ BIZALMAS INFORMÁCIÓ")
        rule.onNodeWithText("Nyilvános összefoglaló (nem kötelező)").performScrollTo().performTextInput("Közös bejárást szervezünk.")
        rule.onNodeWithText("Tagok hozzárendelése (0)").performScrollTo()
        rule.onNodeWithText("Tagok hozzárendelése (0)").performClick()
        rule.onNodeWithText("Próba Szervező").performClick()
        rule.onNodeWithText("Kész").performClick()
        rule.onNodeWithText("Bejegyzés mentése").performScrollTo().performClick()
        rule.waitUntil(60000) { repo.snapshot.value.records.size == 1 }
        rule.waitForIdle()
        assertEquals(repo.snapshot.value.members.single().id, repo.snapshot.value.records.single().memberIds.single())
        rule.onNodeWithText("Megosztás", substring = false).performScrollTo().performClick()
        val chooser = Intents.getIntents().last { it.action == Intent.ACTION_CHOOSER }
        val sent = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val text = sent.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text.contains("Közös bejárást szervezünk.")); assertFalse(text.contains("BELSŐ")); assertFalse(text.contains("Próba Szervező")); assertFalse(text.contains("proba@example.org"))
        dismissSystemUiAnr()
        rule.onNodeWithText("Ügy lezárása").performScrollTo().performClick()
        rule.waitUntil(60000) { repo.snapshot.value.records.single().status == Status.CLOSED }
        back()
        rule.onNodeWithText("Keresés az ügyekben").performTextInput("hev atjaro")
        rule.onNodeWithText("1 találat").assertIsDisplayed()
        rule.onNodeWithText("HÉV átjáró ellenőrzése").assertIsDisplayed()
    }

    @Test fun personalCsvAndBackupRequireExplicitConsent() {
        rule.onNodeWithText("Adatok").performClick()
        rule.onNodeWithText("Tagok – személyes adatok").performScrollTo().performClick()
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Mégse").performClick()
        rule.onNodeWithText("Titkosított mentés készítése").performScrollTo().performClick()
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Jelszó (legalább 8 karakter)").performTextInput("biztos-jelszo-123")
        rule.onNodeWithText("Jelszó ismétlése").performTextInput("biztos-jelszo-123")
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Jóváhagyom a személyes adatok titkosított mentését, és megőrzöm a jelszót.").performScrollTo().performClick()
        rule.onNodeWithText("Exportálás").assertIsEnabled()
        rule.onNodeWithText("Mégse").performClick()
    }

    @Test fun unsavedFormSurvivesActivityRecreation() {
        rule.onNodeWithText("Új ügy rögzítése").performClick()
        rule.onNodeWithText("Cím *").performTextInput("Forgatáskor megmarad")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        rule.onNodeWithText("Forgatáskor megmarad").assertExists()
    }
}
