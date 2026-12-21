package com.lateinlabs.pocketdrive

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.ui.DriveViewModel
import com.lateinlabs.pocketdrive.ui.PocketDriveApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class MultiSelectBatchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private lateinit var prefs: ServerPreferences
    private lateinit var repository: DriveRepository

    @Before
    fun setUp() {
        runBlocking {
            application = ApplicationProvider.getApplicationContext()
            db = AppDatabase.getInstance(application)
            db.driveDao().clearAllSyncOps()
            db.driveDao().clearAllFiles()
            prefs = ServerPreferences(application)
            prefs.disconnectServer()
            prefs.setReadOnlyMode(false)
            repository = DriveRepository(application)
        }
    }

    @Test
    fun batchDownloadToDownloads_savesFilesSkipsFoldersAndWorksInReadOnlyMode() = runBlocking {
        val file1 = File(application.cacheDir, "ms_doc1.txt").apply { writeText("hello one") }
        val file2 = File(application.cacheDir, "ms_doc2.txt").apply { writeText("hello two") }
        val entity1 = FileItemEntity(
            id = "dl-1",
            name = "Report.txt",
            mimeType = "text/plain",
            sizeBytes = file1.length(),
            localCachePath = file1.absolutePath
        )
        val entity2 = FileItemEntity(
            id = "dl-2",
            name = "Report.txt",
            mimeType = "text/plain",
            sizeBytes = file2.length(),
            localCachePath = file2.absolutePath
        )
        val folder = FileItemEntity(
            id = "dl-folder",
            name = "Archive",
            isFolder = true,
            mimeType = "inode/directory"
        )
        db.driveDao().upsertAll(listOf(entity1, entity2, folder))
        prefs.setReadOnlyMode(true)

        val result = repository.batchDownloadToDownloads(listOf(entity1, entity2, folder)).getOrThrow()

        assertEquals(2, result.savedCount)
        assertEquals(1, result.skippedFolderCount)
        assertEquals(0, result.failedCount)
    }

    @Test
    fun batchAction_movePreventsFolderCyclesAndDeleteRemovesTree() = runBlocking {
        val parent = FileItemEntity(id = "f-parent", name = "Parent", isFolder = true, mimeType = "inode/directory")
        val child = FileItemEntity(id = "f-child", parentId = "f-parent", name = "Child", isFolder = true, mimeType = "inode/directory")
        val doc = FileItemEntity(id = "f-doc", name = "Note.md", mimeType = "text/markdown", sizeBytes = 12L)
        db.driveDao().upsertAll(listOf(parent, child, doc))

        // Attempt to move parent into its own descendant child -> ignored for parent, succeeds for doc
        repository.batchAction(listOf("f-parent", "f-doc"), "move", "f-child").getOrThrow()
        assertNull(db.driveDao().getById("f-parent")?.parentId)
        assertEquals("f-child", db.driveDao().getById("f-doc")?.parentId)

        // Trash & restore
        repository.batchAction(listOf("f-parent"), "trash").getOrThrow()
        assertTrue(db.driveDao().getById("f-parent")?.isTrashed == true)
        assertTrue(db.driveDao().getById("f-child")?.isTrashed == true)
        assertTrue(db.driveDao().getById("f-doc")?.isTrashed == true)

        repository.batchAction(listOf("f-parent"), "restore").getOrThrow()
        assertFalse(db.driveDao().getById("f-parent")?.isTrashed == true)

        // Permanent delete removes entire subtree
        repository.batchAction(listOf("f-parent"), "delete").getOrThrow()
        assertNull(db.driveDao().getById("f-parent"))
        assertNull(db.driveDao().getById("f-child"))
        assertNull(db.driveDao().getById("f-doc"))
    }

    @Test
    fun multiSelectUi_selectMoveTrashAndDeleteForeverFlow() {
        runBlocking {
            val f1 = File(application.cacheDir, "ui_a.txt").apply { writeText("alpha") }
            val f2 = File(application.cacheDir, "ui_b.txt").apply { writeText("beta") }
            db.driveDao().upsertAll(
                listOf(
                    FileItemEntity(id = "dest-folder", name = "Projects", isFolder = true, mimeType = "inode/directory"),
                    FileItemEntity(id = "ui-a", name = "Alpha.txt", mimeType = "text/plain", sizeBytes = 5L, localCachePath = f1.absolutePath),
                    FileItemEntity(id = "ui-b", name = "Beta.txt", mimeType = "text/plain", sizeBytes = 4L, localCachePath = f2.absolutePath)
                )
            )
        }

        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Go to Files tab where folders and files are visible together
        composeRule.onNodeWithTag("bottom_nav_files").performClick()
        composeRule.waitForIdle()

        // Enter multi-select via header checklist button
        composeRule.onNodeWithTag("enter_select_mode_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("selection_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_action_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Select items").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("drive_new_fab")).fetchSemanticsNodes().size)

        // Tap two files to select them
        composeRule.onNodeWithTag("file_row_ui-a").performClick()
        composeRule.onNodeWithTag("file_row_ui-b").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_download_button").assertIsEnabled()
        composeRule.onNodeWithTag("batch_move_button").assertIsEnabled()
        composeRule.onNodeWithTag("batch_delete_button").assertIsEnabled()

        // Batch move both files into Projects
        composeRule.onNodeWithTag("batch_move_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("move_target_dest-folder").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking {
                db.driveDao().getById("ui-a")?.parentId == "dest-folder" &&
                    db.driveDao().getById("ui-b")?.parentId == "dest-folder"
            }
        }

        // Open Projects, select all, and move to Trash
        composeRule.onNodeWithTag("file_row_dest-folder").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("enter_select_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("selection_bar_select_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_delete_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking {
                db.driveDao().getById("ui-a")?.isTrashed == true &&
                    db.driveDao().getById("ui-b")?.isTrashed == true
            }
        }

        // Navigate to Trash and permanently delete both with confirmation dialog
        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_trash").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Alpha.txt").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("enter_select_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("selection_bar_select_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("batch_delete_forever_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_batch_delete_forever_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_batch_delete_forever_btn").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking {
                db.driveDao().getById("ui-a") == null && db.driveDao().getById("ui-b") == null
            }
        }
        composeRule.onNodeWithText("Trash is empty").assertIsDisplayed()
    }

    @Test
    fun multiSelectReadOnlyMode_keepsDownloadAvailableAndHidesWriteActions() {
        runBlocking {
            val f = File(application.cacheDir, "ro_file.txt").apply { writeText("readonly") }
            prefs.setReadOnlyMode(true)
            db.driveDao().upsert(
                FileItemEntity(
                    id = "ro-1",
                    name = "ReadOnly.txt",
                    mimeType = "text/plain",
                    sizeBytes = 8L,
                    localCachePath = f.absolutePath
                )
            )
        }

        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("enter_select_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("file_row_ro-1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("batch_download_button").assertIsDisplayed().assertIsEnabled()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("batch_move_button")).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodes(hasTestTag("batch_star_button")).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodes(hasTestTag("batch_delete_button")).fetchSemanticsNodes().size)
    }
}
