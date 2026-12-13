package hu.civilosszefogas.ugykezelo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import hu.civilosszefogas.ugykezelo.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
import hu.civilosszefogas.ugykezelo.data.*
import hu.civilosszefogas.ugykezelo.domain.Member
import hu.civilosszefogas.ugykezelo.security.AesLocalCipher
import kotlinx.coroutines.runBlocking
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = UiTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SyncUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[CivilViewModel::class.java]
    @Test fun syncScreenRequiresConsentAndBackReturnsToData() {
        rule.waitUntil(15000) { !vm.loading }
        rule.runOnIdle { vm.screen = Screen.DATA }
        rule.onNodeWithText("Helyi szinkronizálás").performScrollTo().performClick()
        rule.onNodeWithTag("sync_list").performScrollToNode(hasText("Találkozó indítása – QR-kód"))
        rule.onNodeWithText("Találkozó indítása – QR-kód").assertIsNotEnabled()
        rule.onNodeWithTag("sync_list").performScrollToNode(hasText("QR-kód beolvasása"))
        rule.onNodeWithText("QR-kód beolvasása").assertIsNotEnabled()
        rule.onNodeWithTag("sync_list").performScrollToNode(hasText("Engedélyezem a teljes közös nyilvántartás", substring = true))
        rule.onNodeWithText("Engedélyezem a teljes közös nyilvántartás", substring = true).performClick()
        rule.onNodeWithTag("sync_list").performScrollToNode(hasText("QR-kód beolvasása"))
        rule.onNodeWithText("QR-kód beolvasása").assertIsEnabled()
        rule.onNodeWithContentDescription("Vissza").performClick()
        rule.waitUntil(15000) { !vm.busy && vm.screen == Screen.DATA }
        rule.runOnIdle { assertEquals(Screen.DATA, vm.screen); assertFalse(vm.localSync.state.value.active) }
    }
    @Test fun syncScreenRendersInLightAndDarkMode() {
        rule.waitUntil(15000) { !vm.loading }
        rule.runOnIdle { vm.screen = Screen.SYNC }
        rule.waitForIdle()
        screenshot("sync-light.png")
        rule.runOnIdle { vm.settingsDraft = vm.snapshot.value.settings.copy(theme = hu.civilosszefogas.ugykezelo.domain.ThemeMode.DARK) }
        rule.waitForIdle()
        screenshot("sync-dark.png")
        rule.runOnIdle { vm.settingsDraft = null }
    }
    private fun screenshot(name: String) {
        rule.waitForIdle()
        val dir = File("build/verification").apply { mkdirs() }
        rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File(dir, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    @Test fun conflictCanOnlyBeResolvedAfterReviewAndConfirmation() {
        rule.waitUntil(15000) { !vm.loading }
        val other = LocalRepository(rule.activity, AesLocalCipher { SecretKeySpec(ByteArray(32) { 20 }, "AES") }, "ui-sync-peer.db")
        val file = File.createTempFile("sync-ui-", ".zip", rule.activity.cacheDir)
        try {
            runBlocking {
                other.load(); vm.repository.saveMember(Member(name = "Ütköző tag"))
                vm.repository.exportSync(file); other.importSync(file)
                vm.repository.saveMember(vm.snapshot.value.members.single().copy(notes = "Első megjegyzés"))
                other.saveMember(other.snapshot.value.members.single().copy(notes = "Második megjegyzés"))
                other.exportSync(file); vm.repository.importSync(file)
            }
            val expected = JsonCodec.member(JSONObject(vm.repository.syncConflicts.value.single().entry.versions.first().body!!)).notes
            rule.runOnIdle { vm.screen = Screen.SYNC }
            rule.onNodeWithTag("sync_list").performScrollToNode(hasText("Változatok áttekintése"))
            rule.onNodeWithText("Változatok áttekintése").performClick()
            rule.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText("Ezt a változatot tartom meg"))
            rule.onAllNodesWithText("Ezt a változatot tartom meg").onFirst().performClick()
            assertEquals(1, vm.repository.syncConflicts.value.size)
            rule.onNodeWithText("Megerősítés").performClick()
            rule.waitUntil(15000) { vm.repository.syncConflicts.value.isEmpty() && !vm.busy }
            assertEquals(expected, vm.snapshot.value.members.single().notes)
        } finally { other.close(); rule.activity.deleteDatabase("ui-sync-peer.db"); file.delete() }
    }
}
