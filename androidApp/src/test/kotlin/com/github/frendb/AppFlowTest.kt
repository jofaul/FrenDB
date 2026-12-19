package com.github.frendb

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.frendb.ui.components.MAP_LOADING_TAG
import com.github.frendb.ui.components.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Drives the real app (real Room database, real Compose UI) through its main
 * flows on Robolectric. Screenshots of each step land in build/screenshots.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AppFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val repository get() =
        ApplicationProvider.getApplicationContext<App>().container.dataRepository

    private fun screenshot(name: String) {
        rule.waitForIdle()
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun SemanticsNodeInteractionsProvider.waitForText(text: String, substring: Boolean = false) {
        rule.waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The layout runs on a background thread; wait for it, then let the camera settle. */
    private fun waitForMapLayout() {
        rule.waitUntil(timeoutMillis = 60_000) {
            rule.onAllNodesWithTag(MAP_LOADING_TAG).fetchSemanticsNodes().isEmpty()
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test
    fun fullFlow() {
        // Fresh install: no sample data, but the default types exist.
        rule.waitForText("Your map is empty")
        screenshot("01_empty_map")
        rule.waitUntil(10_000) { runBlocking { repository.getEntityTypes().first().size == DEFAULT_ENTITY_TYPES.size } }

        // Load the test data from the settings.
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForText("Load test data")
        screenshot("02_settings")
        rule.onNodeWithText("Load test data").performScrollTo().performClick()
        rule.onNode(hasText("Load") and hasAnyAncestor(isDialog())).performClick()
        rule.waitForText("Test data loaded")
        // Scrolling down hid the top bar (it comes back on scrolling up), like for a user.
        rule.onNodeWithText("Current user (map focus)").performScrollTo()
        rule.onNodeWithContentDescription("Back").performClick()

        rule.waitUntil(10_000) { rule.onAllNodesWithText("Your map is empty").fetchSemanticsNodes().isEmpty() }
        waitForMapLayout()
        screenshot("03_map_people")
        rule.onNodeWithText("All").performClick()
        waitForMapLayout()
        screenshot("04_map_all")

        // List with search.
        rule.onNodeWithText("List").performClick()
        rule.waitForText("Alice")
        screenshot("05_list")
        rule.onNode(hasSetTextAction() and hasText("Search")).performTextInput("chess")
        rule.waitForText("Noah")
        assertTrue(rule.onAllNodesWithText("Alice").fetchSemanticsNodes().isEmpty())
        screenshot("06_list_search")
        rule.onNodeWithContentDescription("Clear").performClick()

        // Details, then delete with undo.
        rule.onAllNodesWithText("Alice").onFirst().performClick()
        rule.waitForText("Best friend from school")
        rule.waitForText("Connected to", substring = true)
        screenshot("07_details")
        rule.onNodeWithContentDescription("Edit").performClick()
        rule.waitForText("Edit Alice")
        screenshot("07b_edit")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForText("Best friend from school")
        // A place lists the people who met there.
        rule.onNodeWithText("Bean There Cafe").performScrollTo().performClick()
        rule.waitForText("Coffee shop on Main St")
        screenshot("07c_place_details")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForText("Best friend from school")
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForText("\"Alice\" deleted")
        screenshot("08_deleted_snackbar")
        val beforeUndo = runBlocking { repository.getEntities().first().size }
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { runBlocking { repository.getEntities().first().size == beforeUndo + 1 } }
        val alice = runBlocking { repository.getEntities().first().first { it.name == "Alice" } }
        val aliceConnections = runBlocking {
            repository.getConnections().first().count { alice.id in listOf(it.entityA, it.entityB, it.connectingEntity) }
        }
        assertTrue("connections restored", aliceConnections > 0)

        // Add a new person with a relation, using the searchable pickers.
        rule.onNodeWithContentDescription("Add").performClick()
        rule.waitForText("Add Entity")
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Zoe")
        rule.onNode(hasText("Type")).performClick()
        rule.onAllNodesWithText("Person").onFirst().performClick()
        rule.onNodeWithText("Add relation").performClick()
        rule.onNode(hasSetTextAction() and hasText("Related entity")).performTextInput("Ali")
        rule.onNodeWithText("Alice").performClick()
        rule.onNode(hasSetTextAction() and hasText("Connected via")).performTextInput("bean")
        rule.onNodeWithText("Bean There Cafe").performClick()
        screenshot("09_add_form")
        // Saving the entity also keeps the still-open relation form.
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(10_000) { runBlocking { repository.getEntities().first().any { it.name == "Zoe" } } }
        val zoe = runBlocking { repository.getEntities().first().first { it.name == "Zoe" } }
        val zoeConnections = runBlocking {
            repository.getConnections().first().filter { it.entityA == zoe.id || it.entityB == zoe.id }
        }
        assertEquals(1, zoeConnections.size)

        // Backup round trip through the repository keeps everything.
        val entityCount = runBlocking { repository.getEntities().first().size }
        val connectionCount = runBlocking { repository.getConnections().first().size }
        val backup = runBlocking { repository.exportBackup() }
        runBlocking { repository.deleteAllData() }
        rule.waitForText("Nothing here yet")
        screenshot("10_list_empty")
        val summary = runBlocking { repository.importBackup(backup) }
        assertEquals(entityCount, summary.entities)
        assertEquals(connectionCount, summary.connections)
        rule.waitForText("Alice")

        // Custom types can be added in the settings and used right away.
        rule.onAllNodesWithContentDescription("Settings").onFirst().performClick()
        rule.onNode(hasSetTextAction() and hasText("New type")).performScrollTo().performTextInput("Club")
        rule.onNodeWithContentDescription("Add").performClick()
        rule.waitUntil(10_000) { runBlocking { repository.getEntityTypes().first().any { it.name == "Club" } } }
        screenshot("11_settings_types")
    }

    @Test
    fun systemBackOnDirtyFormAsksBeforeDiscarding() {
        rule.waitForText("Your map is empty")
        rule.onNodeWithText("Add Entity").performClick()
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Draft")
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForText("Discard changes?")
        rule.onNodeWithText("Keep editing").performClick()
        rule.onNodeWithText("Draft").assertExists()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Discard").performClick()
        rule.waitForText("Your map is empty")
    }
}
