package com.lateinlabs.pocketdrive

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.scanner.DocumentScanPdfBuilder
import com.lateinlabs.pocketdrive.scanner.ScanFilter
import com.lateinlabs.pocketdrive.scanner.ScannedPageDraft
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.screens.DocumentScannerScreen
import com.lateinlabs.pocketdrive.ui.screens.ServerHubScreen
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class DocumentScannerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun renderFilteredBitmap_appliesRotationCropAndFilters() {
        val src = Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(180, 120, 80))

        val rotated = DocumentScanPdfBuilder.renderFilteredBitmap(
            source = src,
            rotationDegrees = 90,
            filter = ScanFilter.DOCUMENT_BW,
            cropInsetFraction = 0.1f
        )
        // Cropped 100x60 by 10% on each side -> 80x48, then rotated 90° -> 48x80
        assertEquals(48, rotated.width)
        assertEquals(80, rotated.height)

        val vivid = DocumentScanPdfBuilder.renderFilteredBitmap(
            source = src,
            rotationDegrees = 0,
            filter = ScanFilter.COLOR_BOOST,
            cropInsetFraction = 0f
        )
        assertEquals(100, vivid.width)
        assertEquals(60, vivid.height)
    }

    @Test
    fun colorMatrixFor_returnsExpectedConfigurationsForAllFilters() {
        val original = DocumentScanPdfBuilder.colorMatrixFor(ScanFilter.ORIGINAL).array
        val bw = DocumentScanPdfBuilder.colorMatrixFor(ScanFilter.DOCUMENT_BW).array
        val crisp = DocumentScanPdfBuilder.colorMatrixFor(ScanFilter.HIGH_CONTRAST).array
        val vivid = DocumentScanPdfBuilder.colorMatrixFor(ScanFilter.COLOR_BOOST).array

        assertEquals(20, original.size)
        assertTrue(!original.contentEquals(bw))
        assertTrue(!original.contentEquals(crisp))
        assertTrue(!original.contentEquals(vivid))
    }

    @Test
    fun buildPdfFromPages_failsCleanlyWhenImageMissing() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val missing = File(app.cacheDir, "does_not_exist_${System.nanoTime()}.jpg")
        val outPdf = File(app.cacheDir, "missing_scan_out.pdf")
        try {
            val result = DocumentScanPdfBuilder.buildPdfFromPages(
                pages = listOf(ScannedPageDraft(id = "missing", imageFile = missing)),
                outputFile = outPdf
            )
            assertTrue(result.isFailure)
        } finally {
            outPdf.delete()
        }
    }

    @Test
    fun buildPdfFromPages_rejectsEmptyPageList() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val outPdf = File(app.cacheDir, "empty_scan.pdf")
        val result = DocumentScanPdfBuilder.buildPdfFromPages(emptyList(), outPdf)
        assertTrue(result.isFailure)
    }

    @Test
    fun scannerScreen_showsNativeSyncSubtitleAndControls() {
        val sampleFolder = FileItemEntity(
            id = "folder-receipts",
            parentId = null,
            name = "Receipts",
            isFolder = true,
            mimeType = "inode/directory",
            sizeBytes = 0L,
            updatedAt = 1000L,
            createdAt = 1000L
        )
        composeRule.setContent {
            PocketDriveTheme {
                DocumentScannerScreen(
                    folders = listOf(sampleFolder),
                    initialParentId = "folder-receipts",
                    onClose = {},
                    onSavePdf = { _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("scanner_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_gallery_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_shutter_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_save_pdf_btn").assertIsDisplayed()
        composeRule.onNodeWithText("Multi-page PDF · uploads via native sync").assertIsDisplayed()
    }

    @Test
    fun serverHubScreen_displaysGrpcSyncCardReplacingWebDav() {
        composeRule.setContent {
            PocketDriveTheme {
                ServerHubScreen(
                    uiState = DriveUiState(),
                    composeYamlPreview = "services:\n  pocketdrive:\n    ports:\n      - \"8443:8443\"",
                    onBack = {},
                    onConnectManual = { _, _, _, _, _ -> },
                    onScanQrClick = {},
                    onDisconnect = {},
                    onSwitchLocalVault = {},
                    onSyncNow = {},
                    onSaveToDownloadsClick = {},
                    onShareZipClick = {},
                    onSaveAsZipClick = {},
                    onCopyComposeSnippet = {}
                )
            }
        }

        composeRule.onNodeWithTag("server_grpc_card").assertIsDisplayed()
        composeRule.onNodeWithTag("grpc_header_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_grpc_endpoint_button").assertIsDisplayed()
        composeRule.onNodeWithTag("ping_grpc_button").assertIsDisplayed()
        composeRule.onNodeWithText("gRPC Bidirectional Sync").assertIsDisplayed()
        composeRule.onNodeWithText("Desktop WebDAV Mount").assertDoesNotExist()
    }
}
