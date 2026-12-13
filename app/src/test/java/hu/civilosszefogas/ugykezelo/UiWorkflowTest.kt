package hu.civilosszefogas.ugykezelo

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.graphics.asAndroidBitmap
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.ui.PlatformActions
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = UiTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiWorkflowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val repo get() = androidx.lifecycle.ViewModelProvider(rule.activity)[hu.civilosszefogas.ugykezelo.ui.CivilViewModel::class.java].repository
    @Before fun setup() {
        runBlocking {
            repo.load()
            repo.snapshot.value.records.toList().forEach { repo.deleteRecord(it.id) }
            repo.snapshot.value.members.toList().forEach { repo.deleteMember(it.id) }
            repo.saveSettings(AppSettings())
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
        rule.onNodeWithContentDescription("Vissza").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.waitForIdle()
    }

    @Test fun dashboardAndEditorControlsAreVisible() {
        rule.onNodeWithText("Új ügy rögzítése").assertIsDisplayed().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Cím *").assertIsDisplayed()
        rule.onNodeWithText("Bejegyzés mentése").performScrollTo().assertIsDisplayed()
    }
    @Test fun createMemberAssignCaseShareCloseAndFind() {
        rule.onNodeWithText("Tagok").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithTag("new_item").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Teljes név *").performTextInput("Próba Szervező")
        rule.onNodeWithText("Telefonszám").performTextInput("+36301112233")
        rule.onNodeWithText("E-mail-cím").performTextInput("proba@example.org")
        rule.onNodeWithText("Tag mentése").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.waitUntil(60000) { repo.snapshot.value.members.size == 1 }
        rule.waitForIdle()
        rule.onNodeWithText("Hívás").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        assertTrue(Intents.getIntents().any { it.action == Intent.ACTION_DIAL && it.data.toString().contains("36301112233") })
        rule.onNodeWithText("E-mail").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        assertTrue(Intents.getIntents().any { it.action == Intent.ACTION_SENDTO })
        back()
        rule.onNodeWithText("Ügyek").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithTag("new_item").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Cím *").performTextInput("HÉV átjáró ellenőrzése")
        rule.onNodeWithText("Belső leírás").performScrollTo().performTextInput("BELSŐ BIZALMAS INFORMÁCIÓ")
        rule.onNodeWithText("Nyilvános összefoglaló (nem kötelező)").performScrollTo().performTextInput("Közös bejárást szervezünk.")
        rule.onNodeWithText("Tagok hozzárendelése (0)").performScrollTo().performClick()
        assertEquals("Próba Szervező", repo.snapshot.value.members.single().name)
        rule.onNodeWithText("Próba Szervező").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Kész").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Bejegyzés mentése").performScrollTo().performClick()
        rule.waitUntil(60000) { repo.snapshot.value.records.size == 1 }
        rule.waitForIdle()
        assertEquals(repo.snapshot.value.members.single().id, repo.snapshot.value.records.single().memberIds.single())
        rule.onNodeWithText("Megosztás", substring = false).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        val chooser = Intents.getIntents().last { it.action == Intent.ACTION_CHOOSER }
        val sent = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val text = sent.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text.contains("Közös bejárást szervezünk.")); assertFalse(text.contains("BELSŐ")); assertFalse(text.contains("Próba Szervező")); assertFalse(text.contains("proba@example.org"))
        rule.onNodeWithText("Ügy lezárása").performScrollTo().performClick()
        rule.waitUntil(60000) { repo.snapshot.value.records.single().status == Status.CLOSED }
        back()
        rule.onNodeWithText("Keresés az ügyekben").performTextInput("hev atjaro")
        rule.onNodeWithText("1 találat").assertIsDisplayed()
        rule.onNodeWithText("HÉV átjáró ellenőrzése").assertIsDisplayed()
    }

    @Test fun personalCsvAndBackupRequireExplicitConsent() {
        rule.onNodeWithText("Adatok").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Tagok – személyes adatok").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Mégse").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Titkosított mentés készítése").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Jelszó (legalább 8 karakter)").performTextInput("biztos-jelszo-123")
        rule.onNodeWithText("Jelszó ismétlése").performTextInput("biztos-jelszo-123")
        rule.onNodeWithText("Exportálás").assertIsNotEnabled()
        rule.onNodeWithText("Jóváhagyom a személyes adatok titkosított mentését, és megőrzöm a jelszót.").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Exportálás").assertIsEnabled()
        rule.onNodeWithText("Mégse").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
    }

    @Test fun unsavedFormSurvivesActivityRecreation() {
        rule.onNodeWithText("Új ügy rögzítése").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        rule.onNodeWithText("Cím *").performTextInput("Forgatáskor megmarad")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        rule.onNodeWithText("Forgatáskor megmarad").assertExists()
    }
}

/** UI tests use the real SQLite repository with an in-memory software AES key.
 * Hardware-backed key access is separately covered by DeviceStorageTest. */
class UiTestApp : CivilApp() {
    override val repository: hu.civilosszefogas.ugykezelo.data.Repository by lazy {
        hu.civilosszefogas.ugykezelo.data.LocalRepository(this,
            hu.civilosszefogas.ugykezelo.security.AesLocalCipher { javax.crypto.spec.SecretKeySpec(ByteArray(32) { 25 }, "AES") }, "ui-test.db")
    }
}
