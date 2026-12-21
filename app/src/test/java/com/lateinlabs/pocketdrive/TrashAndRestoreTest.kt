package com.lateinlabs.pocketdrive

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.FileVersionEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.sync.TrashPurgeWorker
import com.lateinlabs.pocketdrive.ui.components.DriveListItemRow
import com.lateinlabs.pocketdrive.ui.components.TrashHeaderBanner
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class TrashAndRestoreTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private lateinit var repository: DriveRepository

    @Before
    fun setUp() {
        runBlocking {
            application = ApplicationProvider.getApplicationContext()
            db = AppDatabase.getInstance(application)
            db.offlineCacheDao().clearAll()
            db.driveDao().clearAllSyncOps()
            db.driveDao().clearAllFiles()
            repository = DriveRepository(application)
            repository.prefs.disconnectServer()
            repository.prefs.setAutoPurgeEnabled(true)
        }
    }

    @Test
    fun trashPurgeWorker_deletesExpiredFilesVersionsAndCache_keepsRecent() = runBlocking {
        val now = System.currentTimeMillis()
        val thirtyFiveDaysAgo = now - 35L * 86_400_000L
        val fiveDaysAgo = now - 5L * 86_400_000L

        val oldDiskFile = File(application.cacheDir, "trash_old_blob.txt").apply { writeText("old content") }
        val oldSnapshotFile = File(application.cacheDir, "trash_old_v1.ver").apply { writeText("v1 snapshot") }
        val recentDiskFile = File(application.cacheDir, "trash_recent_blob.txt").apply { writeText("recent content") }

        db.driveDao().upsert(
            FileItemEntity(
                id = "old-trashed",
                name = "Expired.txt",
                mimeType = "text/plain",
                sizeBytes = oldDiskFile.length(),
                localCachePath = oldDiskFile.absolutePath,
                isTrashed = true,
                trashedAt = thirtyFiveDaysAgo
            )
        )
        db.driveDao().insertFileVersion(
            FileVersionEntity(
                id = "ver-old-1",
                fileId = "old-trashed",
                version = 1,
                sizeBytes = oldSnapshotFile.length(),
                mimeType = "text/plain",
                localSnapshotPath = oldSnapshotFile.absolutePath
            )
        )
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "old-trashed",
                localPath = oldDiskFile.absolutePath,
                mimeType = "text/plain",
                sizeBytes = oldDiskFile.length(),
                status = OfflineCacheStatus.CACHED.name
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "old-spam",
                name = "ExpiredSpam.txt",
                mimeType = "text/plain",
                sizeBytes = 42L,
                isSpam = true,
                spamAt = thirtyFiveDaysAgo
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "recent-trashed",
                name = "Fresh.txt",
                mimeType = "text/plain",
                sizeBytes = recentDiskFile.length(),
                localCachePath = recentDiskFile.absolutePath,
                isTrashed = true,
                trashedAt = fiveDaysAgo
            )
        )

        val result = TrashPurgeWorker.executePurge(application, retentionDays = 30)
        assertEquals(ListenableWorker.Result.success(), result)

        assertNull(db.driveDao().getById("old-trashed"))
        assertNull(db.driveDao().getById("old-spam"))
        assertNotNull(db.driveDao().getById("recent-trashed"))
        assertTrue(db.driveDao().getFileVersions("old-trashed").isEmpty())
        assertNull(db.offlineCacheDao().getByFileId("old-trashed"))
        assertFalse("Old blob file should be deleted", oldDiskFile.exists())
        assertFalse("Old version snapshot should be deleted", oldSnapshotFile.exists())
        assertTrue("Recent trashed blob should stay", recentDiskFile.exists())
    }

    @Test
    fun trashPurgeWorker_respectsAutoPurgeDisabled() = runBlocking {
        repository.prefs.setAutoPurgeEnabled(false)
        val fortyDaysAgo = System.currentTimeMillis() - 40L * 86_400_000L
        db.driveDao().upsert(
            FileItemEntity(
                id = "kept-when-disabled",
                name = "Kept.txt",
                mimeType = "text/plain",
                sizeBytes = 10L,
                isTrashed = true,
                trashedAt = fortyDaysAgo
            )
        )

        val result = TrashPurgeWorker.executePurge(application, retentionDays = 30)
        assertEquals(ListenableWorker.Result.success(), result)
        assertNotNull(db.driveDao().getById("kept-when-disabled"))
    }

    @Test
    fun restoreFromTrashDetailed_detectsRootFallbackWhenParentUnavailable() = runBlocking {
        val now = System.currentTimeMillis()
        db.driveDao().upsert(
            FileItemEntity(
                id = "active-parent",
                name = "Projects",
                isFolder = true,
                mimeType = "inode/directory"
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "child-in-active",
                name = "Notes.md",
                parentId = "active-parent",
                mimeType = "text/markdown",
                isTrashed = true,
                trashedAt = now
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "trashed-parent",
                name = "OldFolder",
                isFolder = true,
                mimeType = "inode/directory",
                isTrashed = true,
                trashedAt = now
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "orphan-child",
                name = "Orphan.txt",
                parentId = "trashed-parent",
                mimeType = "text/plain",
                isTrashed = true,
                trashedAt = now
            )
        )

        val normalRestore = repository.restoreFromTrashDetailed("child-in-active")
        assertTrue(normalRestore.restored)
        assertFalse(normalRestore.restoredToRootFallback)
        assertEquals("active-parent", db.driveDao().getById("child-in-active")?.parentId)

        val fallbackRestore = repository.restoreFromTrashDetailed("orphan-child")
        assertTrue(fallbackRestore.restored)
        assertTrue(fallbackRestore.restoredToRootFallback)
        assertNull(db.driveDao().getById("orphan-child")?.parentId)
    }

    @Test
    fun restoreAllFromTrash_preservesFolderChildHierarchy() = runBlocking {
        val now = System.currentTimeMillis()
        db.driveDao().upsert(
            FileItemEntity(
                id = "root-folder",
                name = "Archive",
                isFolder = true,
                mimeType = "inode/directory",
                isTrashed = true,
                trashedAt = now
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "nested-doc",
                name = "Plan.txt",
                parentId = "root-folder",
                mimeType = "text/plain",
                isTrashed = true,
                trashedAt = now
            )
        )

        val count = repository.restoreAllFromTrash()
        assertEquals(2, count)

        val folder = db.driveDao().getById("root-folder")
        val child = db.driveDao().getById("nested-doc")
        assertNotNull(folder)
        assertNotNull(child)
        assertFalse(folder!!.isTrashed)
        assertFalse(child!!.isTrashed)
        assertEquals("root-folder", child.parentId)
    }

    @Test
    fun trashHeaderBanner_showsSummaryExpiringSoonAndTriggersActions() {
        var restoreClicks = 0
        var emptyClicks = 0
        composeRule.setContent {
            PocketDriveTheme {
                TrashHeaderBanner(
                    itemCount = 3,
                    totalBytes = 2 * 1024 * 1024L,
                    expiringSoonCount = 1,
                    onRestoreAll = { restoreClicks++ },
                    onEmptyTrash = { emptyClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trash_header_banner").assertIsDisplayed()
        composeRule.onNodeWithText("3 items · 2.0 MB. Items in Trash are deleted after 30 days.").assertIsDisplayed()
        composeRule.onNodeWithTag("trash_expiring_soon_label").assertIsDisplayed()
        composeRule.onNodeWithText("1 item deletes within 3 days").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_all_trash_button").performClick()
        composeRule.onNodeWithTag("empty_trash_button").performClick()

        assertEquals(1, restoreClicks)
        assertEquals(1, emptyClicks)
    }

    @Test
    fun driveListItemRow_inTrashViewShowsDaysLeftCountdown() {
        val now = System.currentTimeMillis()
        val item = FileItemEntity(
            id = "trash-row-1",
            name = "OldPhoto.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 512 * 1024L,
            isTrashed = true,
            trashedAt = now - 28L * 86_400_000L
        )
        composeRule.setContent {
            PocketDriveTheme {
                DriveListItemRow(
                    item = item,
                    isSelected = false,
                    isTrashView = true,
                    isReadOnly = false,
                    showActivitySubtitle = false,
                    onClick = {},
                    onLongClick = {},
                    onMoreClick = {},
                    onRestore = {},
                    onDeleteForever = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trash_countdown_trash-row-1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("2 days left", substring = true).assertIsDisplayed()
    }

    @Test
    fun trashPurgeWorker_honorsCustomRetentionDays() = runBlocking {
        val now = System.currentTimeMillis()
        val twentyDaysAgo = now - 20L * 86_400_000L
        val fortyDaysAgo = now - 40L * 86_400_000L

        db.driveDao().upsert(
            FileItemEntity(
                id = "age-20",
                name = "TwentyDays.txt",
                mimeType = "text/plain",
                sizeBytes = 100L,
                isTrashed = true,
                trashedAt = twentyDaysAgo
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "age-40",
                name = "FortyDays.txt",
                mimeType = "text/plain",
                sizeBytes = 200L,
                isTrashed = true,
                trashedAt = fortyDaysAgo
            )
        )

        // With 60-day retention, both remain
        repository.prefs.setTrashRetentionDays(60)
        TrashPurgeWorker.executePurge(application)
        assertNotNull(db.driveDao().getById("age-20"))
        assertNotNull(db.driveDao().getById("age-40"))

        // With 15-day retention, both are deleted
        repository.prefs.setTrashRetentionDays(15)
        TrashPurgeWorker.executePurge(application)
        assertNull(db.driveDao().getById("age-20"))
        assertNull(db.driveDao().getById("age-40"))
    }

    @Test
    fun batchRestoreFromTrashDetailed_preservesHierarchyAndReportsFallback() = runBlocking {
        val now = System.currentTimeMillis()
        db.driveDao().upsert(
            FileItemEntity(id = "sel-parent", name = "Work", isFolder = true, mimeType = "inode/directory", isTrashed = true, trashedAt = now)
        )
        db.driveDao().upsert(
            FileItemEntity(id = "sel-child", name = "Doc.txt", parentId = "sel-parent", mimeType = "text/plain", isTrashed = true, trashedAt = now)
        )
        db.driveDao().upsert(
            FileItemEntity(id = "unselected-parent", name = "GoneFolder", isFolder = true, mimeType = "inode/directory", isTrashed = true, trashedAt = now)
        )
        db.driveDao().upsert(
            FileItemEntity(id = "sel-orphan", name = "Orphan.txt", parentId = "unselected-parent", mimeType = "text/plain", isTrashed = true, trashedAt = now)
        )

        val result = repository.batchRestoreFromTrashDetailed(listOf("sel-child", "sel-parent", "sel-orphan")).getOrThrow()
        assertEquals(3, result.restoredCount)
        assertEquals(1, result.restoredToRootCount)
        assertEquals("sel-parent", db.driveDao().getById("sel-child")?.parentId)
        assertNull(db.driveDao().getById("sel-orphan")?.parentId)
        assertTrue(db.driveDao().getById("unselected-parent")!!.isTrashed)
    }

    @Test
    fun trashHeaderBanner_showsCustomRetentionAndSelectionSummary() {
        composeRule.setContent {
            PocketDriveTheme {
                TrashHeaderBanner(
                    itemCount = 4,
                    totalBytes = 1024 * 1024L,
                    expiringSoonCount = 0,
                    retentionDays = 15,
                    isSelectionMode = true,
                    selectedCount = 2,
                    selectedBytes = 512 * 1024L,
                    onEmptyTrash = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trash_header_banner").assertIsDisplayed()
        composeRule.onNodeWithText("2 selected · 512.0 KB. Choose Restore or Delete forever below.").assertIsDisplayed()
    }

    @Test
    fun driveSelectionActionBar_inTrashExposesRestoreAndDeleteForever() {
        var restoreClicks = 0
        var deleteClicks = 0
        val trashItem = FileItemEntity(
            id = "t-sel-1",
            name = "Old.pdf",
            mimeType = "application/pdf",
            sizeBytes = 2048L,
            isTrashed = true
        )
        val state = com.lateinlabs.pocketdrive.ui.DriveUiState(
            drawerDestination = com.lateinlabs.pocketdrive.ui.DrawerDestination.TRASH,
            displayedItems = listOf(trashItem),
            selectedIds = setOf("t-sel-1")
        )
        composeRule.setContent {
            PocketDriveTheme {
                com.lateinlabs.pocketdrive.ui.components.DriveSelectionActionBar(
                    uiState = state,
                    onBatchDownload = {},
                    onBatchMove = {},
                    onBatchStar = {},
                    onBatchTrash = {},
                    onBatchRestore = { restoreClicks++ },
                    onBatchDeleteForever = { deleteClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("batch_restore_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("batch_delete_forever_button").assertIsDisplayed().performClick()
        assertEquals(1, restoreClicks)
        assertEquals(1, deleteClicks)
    }
}

