package hu.civilosszefogas.ugykezelo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import hu.civilosszefogas.ugykezelo.domain.*
import hu.civilosszefogas.ugykezelo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = UiTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CategoryDeletionUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[CivilViewModel::class.java]
    private val repo get() = vm.repository
    @Before fun setup() {
        runBlocking {
            repo.load(); repo.snapshot.value.records.forEach { repo.deleteRecord(it.id) }
            repo.snapshot.value.members.forEach { repo.deleteMember(it.id) }
            repo.saveSettings(AppSettings())
            repo.saveRecord(CaseRecord(title = "Kategóriába sorolt ügy", category = Category.SECURITY))
        }
        rule.waitUntil(15000) { !vm.loading }; rule.waitForIdle()
    }
    private fun save() {
        rule.onNodeWithTag("settings_list").performScrollToNode(hasText("Beállítások mentése"))
        rule.onNodeWithText("Beállítások mentése").performClick()
        rule.waitUntil(15000) { vm.settingsDraft == null && !vm.busy }
    }
    @Test fun usedCategoryDeletionRequiresChoiceAndOnlyCommitsOnSave() {
        rule.onNodeWithContentDescription("Testreszabás").performClick()
        val delete = "Kategória törlése: Közbiztonság"
        rule.onNodeWithTag("settings_list").performScrollToNode(hasContentDescription(delete))
        rule.onNodeWithContentDescription(delete).performClick()
        rule.onNodeWithText("Törlés").assertIsNotEnabled()
        rule.onNodeWithText("Válassz").performClick()
        rule.onNodeWithText("Közösségi programok").performClick()
        rule.onNodeWithText("Törlés").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertFalse(vm.settingsDraft!!.categories.any { it.id == "SECURITY" })
            assertEquals("SECURITY", repo.snapshot.value.records.single().categoryId)
        }
        save()
        assertEquals("COMMUNITY", repo.snapshot.value.records.single().categoryId)
        assertFalse(repo.snapshot.value.settings.categories.any { it.id == "SECURITY" })
    }
    @Test fun chainedReassignmentsCanBeDiscardedAndTheLastVisibleCategoryIsProtected() {
        rule.runOnIdle {
            vm.editSettings()
            vm.settingsDraft = vm.settingsDraft!!.copy(categories = vm.settingsDraft!!.categories + Choice("temporary", "Ideiglenes"))
            vm.removeCategory("SECURITY", "temporary"); vm.removeCategory("temporary", "OTHER")
            assertEquals(mapOf("SECURITY" to "OTHER"), vm.categoryReassignments)
            assertEquals(1, vm.categoryUseCount("OTHER"))
            vm.back(); vm.confirmation!!.action(); vm.confirmation = null
            assertTrue(vm.categoryReassignments.isEmpty())
            assertEquals("SECURITY", repo.snapshot.value.records.single().categoryId)
            vm.editSettings()
            vm.settingsDraft = vm.settingsDraft!!.copy(categories = listOf(Choice("SECURITY", "Közbiztonság")))
            vm.removeCategory("SECURITY")
            assertEquals(1, vm.settingsDraft!!.categories.size)
        }
        rule.onNodeWithTag("settings_list").performScrollToNode(hasContentDescription("Kategória törlése: Közbiztonság"))
        rule.onNodeWithContentDescription("Kategória törlése: Közbiztonság").assertIsNotEnabled()
    }
    @Test fun deletedDefaultCategoryFallsBackToAnAvailableChoiceForNewRecords() {
        rule.runOnIdle { vm.editSettings(); vm.removeCategory("OTHER"); vm.saveSettings() }
        rule.waitUntil(15000) { vm.settingsDraft == null && !vm.busy }
        rule.runOnIdle {
            vm.editRecord()
            assertTrue(repo.snapshot.value.settings.categories.any { !it.hidden && it.id == vm.recordDraft!!.categoryId })
            assertNotEquals("OTHER", vm.recordDraft!!.categoryId)
        }
    }
}
