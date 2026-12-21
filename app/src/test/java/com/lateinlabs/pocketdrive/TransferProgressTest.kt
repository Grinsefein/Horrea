package com.lateinlabs.pocketdrive

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.ui.BatchTransferProgress
import com.lateinlabs.pocketdrive.ui.TransferKind
import com.lateinlabs.pocketdrive.ui.TransferPhase
import com.lateinlabs.pocketdrive.ui.components.BatchTransferProgressBanner
import com.lateinlabs.pocketdrive.ui.components.DriveListItemRow
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class TransferProgressTest {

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
        }
    }

    @Test
    fun importFromUri_emitsIncrementalByteProgress() = runBlocking {
        val payload = ByteArray(96 * 1024) { (it % 127).toByte() }
        val src = File(application.cacheDir, "upload_progress_sample.bin").apply { writeBytes(payload) }
        val updates = mutableListOf<Long>()

        val result = repository.importFromUri(Uri.fromFile(src), parentId = null) { read, _, name ->
            assertEquals("upload_progress_sample.bin", name)
            updates.add(read)
        }

        assertTrue(result.isSuccess)
        assertTrue("Expected at least 2 progress callbacks, got $updates", updates.size >= 2)
        assertEquals(payload.size.toLong(), updates.last())
    }

    @Test
    fun batchDownloadToDownloads_emitsPerFileAndByteProgress() = runBlocking {
        val bytes1 = ByteArray(64 * 1024) { 1 }
        val bytes2 = ByteArray(64 * 1024) { 2 }
        val f1 = File(application.cacheDir, "dl_prog_1.bin").apply { writeBytes(bytes1) }
        val f2 = File(application.cacheDir, "dl_prog_2.bin").apply { writeBytes(bytes2) }

        val item1 = FileItemEntity(
            id = "prog-1",
            name = "One.bin",
            mimeType = "application/octet-stream",
            sizeBytes = bytes1.size.toLong(),
            localCachePath = f1.absolutePath
        )
        val item2 = FileItemEntity(
            id = "prog-2",
            name = "Two.bin",
            mimeType = "application/octet-stream",
            sizeBytes = bytes2.size.toLong(),
            localCachePath = f2.absolutePath
        )
        db.driveDao().upsert(item1)
        db.driveDao().upsert(item2)

        val updates = mutableListOf<DriveRepository.BatchDownloadProgressUpdate>()
        val result = repository.batchDownloadToDownloads(listOf(item1, item2)) { update ->
            updates.add(update)
        }.getOrThrow()

        assertEquals(2, result.savedCount)
        assertTrue(updates.any { it.activeFileId == "prog-1" && it.activeFileFraction > 0f })
        assertTrue(updates.any { it.activeFileId == "prog-2" && it.activeFileFraction == 1f })
        assertEquals(2, updates.last().completedCount)
        assertEquals((bytes1.size + bytes2.size).toLong(), updates.last().bytesTransferred)
    }

    @Test
    fun batchTransferProgressBanner_rendersActiveUploadAndCompletedDownloadWithDismiss() {
        var dismissed = 0
        val upload = BatchTransferProgress(
            kind = TransferKind.UPLOAD,
            phase = TransferPhase.ACTIVE,
            completedCount = 1,
            totalCount = 3,
            currentFileName = "Report.pdf",
            bytesTransferred = 512 * 1024L,
            totalBytes = 1024 * 1024L
        )
        composeRule.setContent {
            PocketDriveTheme {
                BatchTransferProgressBanner(
                    progress = upload,
                    onDismiss = { dismissed++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("batch_upload_progress_card").assertIsDisplayed()
        composeRule.onNodeWithText("Uploading 1 of 3…").assertIsDisplayed()
        composeRule.onNodeWithText("Report.pdf · 512.0 KB / 1.0 MB").assertIsDisplayed()
        composeRule.onNodeWithTag("dismiss_upload_progress_btn").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun driveListItemRow_showsInlineProgressBarWhenTransferringOrPendingUpload() {
        val item = FileItemEntity(
            id = "row-dl-1",
            name = "Backup.zip",
            mimeType = "application/zip",
            sizeBytes = 4 * 1024 * 1024L,
            syncStatus = SyncStatus.SYNCED.name
        )
        composeRule.setContent {
            PocketDriveTheme {
                DriveListItemRow(
                    item = item,
                    isSelected = false,
                    isTrashView = false,
                    isReadOnly = false,
                    showActivitySubtitle = false,
                    transferProgress = 0.6f,
                    transferLabel = "Downloading",
                    onClick = {},
                    onLongClick = {},
                    onMoreClick = {},
                    onRestore = {},
                    onDeleteForever = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("row_progress_row-dl-1").assertIsDisplayed()
        composeRule.onNodeWithText("4.0 MB ·", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Downloading 60%", substring = true).assertIsDisplayed()
    }
}
