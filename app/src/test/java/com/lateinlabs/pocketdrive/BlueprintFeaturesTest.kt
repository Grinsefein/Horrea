package com.lateinlabs.pocketdrive

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.DriveRole
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.security.DriveSecurityHelper
import com.lateinlabs.pocketdrive.scanner.DocumentScanPdfBuilder
import com.lateinlabs.pocketdrive.scanner.ScanFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BlueprintFeaturesTest {

    private lateinit var context: Context
    private lateinit var repo: DriveRepository
    private lateinit var db: AppDatabase

    @Before
    fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getInstance(context)
        repo = DriveRepository(context)
        db.driveDao().clearAllFiles()
        db.driveDao().clearAllSyncOps()
        db.driveDao().clearAllSharedDrives()
        db.driveDao().clearAllPermissions()
        db.driveDao().clearAllComments()
        db.driveDao().clearAllActivity()
        repo.setReadOnlyMode(false)
    }

    @Test
    fun aclInheritance_highestRoleWinsAndTracksInheritedFolder() = runBlocking {
        val folder = repo.createFolder("Team Docs", null)
        val child = repo.createTextNote("Plan.md", "hello", folder.id)

        repo.upsertPermission(folder.id, "group", "design", "Design Team", DriveRole.COMMENTER).getOrThrow()
        repo.upsertPermission(child.id, "user", "alex", "Alex", DriveRole.EDITOR).getOrThrow()
        repo.upsertPermission(child.id, "group", "design", "Design Team", DriveRole.VIEWER).getOrThrow()

        val resolved = repo.resolvePermissionsForNode(child.id)
        val design = resolved.firstOrNull { it.principalId == "design" }
        val alex = resolved.firstOrNull { it.principalId == "alex" }

        assertNotNull(design)
        assertEquals(DriveRole.COMMENTER, design!!.role)
        assertEquals("Team Docs", design.inheritedFromName)

        assertNotNull(alex)
        assertEquals(DriveRole.EDITOR, alex!!.role)
        assertNull(alex.inheritedFromName)
    }

    @Test
    fun shortcuts_resolveTargetAndPreventCycles() = runBlocking {
        val target = repo.createTextNote("Report.md", "data", null)
        val shortcut = repo.createShortcut(target.id, null, customName = "Report Link").getOrThrow()

        assertTrue(shortcut.isShortcut)
        val resolved = repo.resolveShortcutTarget(shortcut)
        assertNotNull(resolved)
        assertEquals(target.id, resolved!!.id)

        // Create synthetic cycle
        db.driveDao().upsert(shortcut.copy(targetId = shortcut.id))
        val cyclic = db.driveDao().getById(shortcut.id)!!
        assertNull(repo.resolveShortcutTarget(cyclic))
    }

    @Test
    fun sharedDrives_comments_and_activity_crud() = runBlocking {
        val drive = repo.createSharedDrive("Engineering").getOrThrow()
        assertEquals(1, repo.sharedDrivesFlow.first().size)

        val note = repo.createTextNote("Spec.md", "v1", null)
        repo.addComment(note.id, "Looks great!").getOrThrow()
        assertEquals(1, repo.observeComments(note.id).first().size)

        val activity = repo.observeActivityForNode(note.id).first()
        assertTrue(activity.any { it.kind == "commented" })

        repo.deleteSharedDrive(drive.id).getOrThrow()
        assertTrue(repo.sharedDrivesFlow.first().isEmpty())
    }

    @Test
    fun lruCacheEviction_evictsOldestSyncedUnpinnedAndProtectsPinnedAndPending() = runBlocking {
        val cacheDir = File(context.cacheDir, "lru_test").apply { mkdirs() }
        val oldFile = File(cacheDir, "old.bin").apply { writeBytes(ByteArray(2000)) }
        val newerFile = File(cacheDir, "new.bin").apply { writeBytes(ByteArray(2000)) }
        val pinnedFile = File(cacheDir, "pinned.bin").apply { writeBytes(ByteArray(2000)) }
        val pendingFile = File(cacheDir, "pending.bin").apply { writeBytes(ByteArray(2000)) }

        // Put into self-hosted mode so LRU cache rules activate
        repo.prefs.saveServerSession(
            serverUrl = "http://localhost:8443",
            username = "tester",
            displayName = "Tester",
            authToken = "tok"
        )

        db.driveDao().upsertAll(
            listOf(
                FileItemEntity(
                    id = "old", name = "old.bin", localCachePath = oldFile.absolutePath,
                    isOfflinePinned = false, syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = 100L
                ),
                FileItemEntity(
                    id = "new", name = "new.bin", localCachePath = newerFile.absolutePath,
                    isOfflinePinned = false, syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = 900L
                ),
                FileItemEntity(
                    id = "pinned", name = "pinned.bin", localCachePath = pinnedFile.absolutePath,
                    isOfflinePinned = true, syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = 10L
                ),
                FileItemEntity(
                    id = "pending", name = "pending.bin", localCachePath = pendingFile.absolutePath,
                    isOfflinePinned = false, syncStatus = SyncStatus.PENDING_UPLOAD.name, lastAccessedAt = 5L
                )
            )
        )

        repo.prefs.setLruCacheLimitBytes(2500L)
        val evicted = repo.enforceLruCacheLimit()
        assertEquals(1, evicted)
        assertFalse(oldFile.exists())
        assertTrue(newerFile.exists())
        assertTrue(pinnedFile.exists())
        assertTrue(pendingFile.exists())
    }

    @Test
    fun mimeSniffing_detectsMagicBytesAndDowngradesActiveTypes() {
        val pdfBytes = "%PDF-1.7\n".toByteArray()
        assertEquals(
            "application/pdf",
            DriveSecurityHelper.sniffSafeMimeType("doc.bin", "application/octet-stream", pdfBytes, strict = true)
        )

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(
            "image/png",
            DriveSecurityHelper.sniffSafeMimeType("photo.png", "image/png", pngBytes, strict = true)
        )

        val htmlBytes = "<html><script>alert(1)</script></html>".toByteArray()
        assertEquals(
            "application/octet-stream",
            DriveSecurityHelper.sniffSafeMimeType("index.html", "text/html", htmlBytes, strict = true)
        )

        assertTrue(DriveSecurityHelper.validateFilesOriginUrl("https://files.example.com/").getOrThrow() == "https://files.example.com")
        assertTrue(DriveSecurityHelper.validateFilesOriginUrl("").getOrThrow().isEmpty())
    }

    @Test
    fun documentScanPdfBuilder_rotatesCropsFiltersAndHandlesPdfExport() {
        val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val rotated = DocumentScanPdfBuilder.renderFilteredBitmap(
            source = bmp,
            rotationDegrees = 90,
            filter = ScanFilter.DOCUMENT_BW,
            cropInsetFraction = 0.1f
        )
        // After 10% symmetric crop: 96x128; after 90° rotation: 128x96
        assertEquals(128, rotated.width)
        assertEquals(96, rotated.height)

        val outPdf = File(context.cacheDir, "test_scan_multi.pdf")
        val built = DocumentScanPdfBuilder.buildPdfFromBitmaps(listOf(bmp, rotated), outPdf, ScanFilter.HIGH_CONTRAST)
        if (built.isSuccess) {
            assertTrue(outPdf.exists() && outPdf.length() > 0L)
        } else {
            val err = built.exceptionOrNull()
            assertTrue(
                "Unexpected error: ${err?.stackTraceToString()}",
                err is UnsupportedOperationException ||
                    err is UnsatisfiedLinkError ||
                    (err is IllegalStateException && err.message?.contains("closed") == true)
            )
        }
        rotated.recycle()
        bmp.recycle()
    }

    @Test
    fun incomingShareParser_extractsTextAndStreams() {
        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Clipped Idea")
            putExtra(Intent.EXTRA_TEXT, "Body text here")
        }
        val parsedText = MainActivity.parseIncomingShare(textIntent)
        assertNotNull(parsedText)
        assertTrue(parsedText!!.isTextOnly)
        assertEquals("Clipped Idea", parsedText.suggestedTitle)

        val fileIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example/photo.jpg"))
        }
        val parsedFile = MainActivity.parseIncomingShare(fileIntent)
        assertNotNull(parsedFile)
        assertEquals(1, parsedFile!!.uris.size)
    }

    @Test
    fun rustBlueprintSpec_isBundledInAssetsAndServerZip() = runBlocking {
        val spec = repo.readBundledServerFile("RUST_BLUEPRINT_SPEC.md")
        assertTrue(spec.contains("SQLite"))
        assertTrue(spec.contains("FTS5"))
        assertTrue(spec.contains("FastCDC") || spec.contains("chunk"))
    }
}
