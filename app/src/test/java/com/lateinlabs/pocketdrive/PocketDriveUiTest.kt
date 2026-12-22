package com.lateinlabs.pocketdrive

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.ui.DriveViewModel
import com.lateinlabs.pocketdrive.ui.PocketDriveApp
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class PocketDriveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var application: Application

    @Before
    fun setUp() {
        runBlocking {
            application = ApplicationProvider.getApplicationContext()
            val db = AppDatabase.getInstance(application)
            db.driveDao().clearAllSyncOps()
            db.driveDao().clearAllFiles()
            ServerPreferences(application).apply {
                disconnectServer()
                setReadOnlyMode(false)
                setAutoBackupEnabled(false)
                setAppLanguage(AppLanguage.SYSTEM)
                setThemeMode(ThemeMode.SYSTEM)
                setColorPreset(ThemeColorPreset.DRIVE_BLUE)
                setHapticsEnabled(true)
                setShareQuality(ShareQuality.ORIGINAL)
                setSyncNetworkPolicy(SyncNetworkPolicy.WIFI_AND_MOBILE)
                setDownloadQualityWifi(DownloadQuality.ORIGINAL)
                setDownloadQualityMetered(DownloadQuality.MEDIUM)
                setRespectSystemDataSaver(true)
                setAutoPurgeEnabled(true)
                setNotificationCategories(sync = true, sharing = true, storage = true)
            }
        }
    }

    @Test
    fun homeAndFilesJourney_createFolderAndNoteAndSearch() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Verify Drive bottom nav and FAB are rendered on compact portrait screen
        composeRule.onNodeWithTag("bottom_nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_files").assertIsDisplayed()
        composeRule.onNodeWithTag("drive_new_fab").assertIsDisplayed()

        // Switch to Files tab and create a folder + note via FAB sheet
        composeRule.onNodeWithTag("bottom_nav_files").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drive_new_fab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet_new_folder").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_name_input").assertIsDisplayed()

        composeRule.onNodeWithTag("folder_name_input").performTextReplacement("Quarterly Reports")
        composeRule.onNodeWithTag("confirm_create_folder").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Quarterly Reports").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Quarterly Reports").assertIsDisplayed()

        // Create a text note
        composeRule.onNodeWithTag("drive_new_fab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet_new_note").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Quick Note.md").performTextReplacement("Meeting Notes")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Meeting Notes.md").assertIsDisplayed()

        // Search in Drive filters cleanly
        composeRule.onNodeWithTag("search_input").performTextReplacement("Meeting")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Meeting Notes.md").assertIsDisplayed()
        assertEqualsZeroMatches("Quarterly Reports")
    }

    @Test
    fun serverHubJourney_movesAdminToolsOutOfDrawerIntoSettingsAndDisplaysBundle() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Left sidebar only has file-management items (no Self-Host Server / Sync Queue admin tools)
        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_my_drive").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_recent").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_offline").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_trash").assertIsDisplayed()
        org.junit.Assert.assertEquals(
            0,
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("drawer_server_hub")).fetchSemanticsNodes().size
        )
        org.junit.Assert.assertEquals(
            0,
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("drawer_sync_queue")).fetchSemanticsNodes().size
        )

        // Open Settings from drawer, then open Account & Sign In
        composeRule.onNodeWithTag("drawer_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_sync_queue_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_server_hub_row").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Sign in to PocketDrive").assertIsDisplayed()
        composeRule.onNodeWithTag("open_browser_auth_button").assertIsDisplayed()
        composeRule.onNodeWithText("Create Account in Browser").assertIsDisplayed()
        composeRule.onNodeWithText("Download Self-Hosted Server").assertDoesNotExist()
        composeRule.onNodeWithTag("server_url_input").assertDoesNotExist()
    }

    @Test
    fun storageViewJourney_displaysCanvasChartAndInteractiveBreakdown() {
        runBlocking {
            val dao = AppDatabase.getInstance(application).driveDao()
            dao.upsertAll(
                listOf(
                    FileItemEntity(id = "s-img", name = "Vacation.jpg", mimeType = "image/jpeg", sizeBytes = 2048L * 1024L),
                    FileItemEntity(id = "s-pdf", name = "Contract.pdf", mimeType = "application/pdf", sizeBytes = 1024L * 1024L),
                    FileItemEntity(id = "s-doc", name = "Roadmap.md", mimeType = "text/markdown", sizeBytes = 512L * 1024L)
                )
            )
        }

        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_storage").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Storage by file type").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_breakdown_chart").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_category_images").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("storage_category_pdfs").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Largest files").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Vacation.jpg").performScrollTo().assertIsDisplayed()

        // Tap category row to inspect slice details on the Canvas donut chart
        composeRule.onNodeWithTag("storage_category_images").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tap row to reset").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun homeActivityLayoutAndAccountHubJourney_rendersExpressiveDriveFlows() {
        runBlocking {
            val dao = AppDatabase.getInstance(application).driveDao()
            dao.upsertAll(
                listOf(
                    FileItemEntity(id = "doc-1", name = "Q4 Strategy.pdf", mimeType = "application/pdf", sizeBytes = 4096L, isStarred = true),
                    FileItemEntity(id = "doc-2", name = "Notes.md", mimeType = "text/markdown", sizeBytes = 1024L)
                )
            )
        }

        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Verify main Home UI does not spam status banners or promotional chips
        org.junit.Assert.assertEquals(
            0,
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("drive_status_banner")).fetchSemanticsNodes().size
        )

        // Home -> Suggested shows Suggested carousel + file rows
        composeRule.onNodeWithTag("suggested_card_doc-1").assertIsDisplayed()
        composeRule.onNodeWithTag("file_row_doc-1").assertIsDisplayed()

        // Toggle Grid View and confirm Google Drive Grid card renders
        composeRule.onNodeWithTag("toggle_layout_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("file_grid_doc-1")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("file_grid_doc-1").performScrollTo().assertIsDisplayed()

        // Switch Home sub-tab to Activity feed cards
        composeRule.onNodeWithTag("home_subtab_activity").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity_card_doc-1").assertIsDisplayed()

        // Clicking profile avatar opens Google-style Account Switcher pop-up overlay
        composeRule.onNodeWithTag("account_hub_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_switcher_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("account_overlay_manage_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("account_overlay_add_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().assertIsDisplayed()

        // Open Drive settings from the pop-up overlay
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_theme_dark").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Navigate back to Home cleanly
        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_nav_home").assertIsDisplayed()
    }

    @Test
    fun guestShareJourney_opensFromProfileOverlaySettingsAndShowsErrorRetryAndBack() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_hub_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_guest_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("guest_prompt_input")
            .performTextReplacement("http://127.0.0.1:1/s/demo-token")
        composeRule.onNodeWithTag("guest_prompt_open_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Unable to open shared link").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("guest_share_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
        composeRule.onNodeWithText("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    @Test
    fun settingsAndOverlayControls_toggleBackupReadOnlyHapticsLanguageNotificationsAndReleaseStorage() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Profile overlay shows Release storage button cleanly
        composeRule.onNodeWithTag("account_hub_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_overlay_release_storage_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Verify Sync Status & Network rows and open Notification Categories dialog (all 3 categories)
        composeRule.onNodeWithTag("settings_sync_status_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_network_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_notifications_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notifications_categories_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("notify_cat_sync_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("notify_cat_sharing_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("notify_cat_storage_switch").assertIsDisplayed()
        composeRule.onNodeWithText("Done").performClick()
        composeRule.waitForIdle()

        // Verify Language, Color Preset, Share Quality dialogs & Haptics switch
        composeRule.onNodeWithTag("settings_haptics_switch").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_language_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lang_option_german").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_color_preset_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("color_preset_emerald_teal").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_share_quality_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("share_quality_high").performClick()
        composeRule.waitForIdle()

        // Toggle Auto Backup and Read-only mode
        composeRule.onNodeWithTag("settings_auto_backup_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_readonly_switch").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Returning to Home while read-only mode is active hides the '+ New' FAB
        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertEquals(
            0,
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("drive_new_fab")).fetchSemanticsNodes().size
        )
    }

    @Test
    fun createSheet_excludesScanQrAndSpamDrawerAndActionsWork() {
        runBlocking {
            AppDatabase.getInstance(application).driveDao().upsert(
                FileItemEntity(id = "spam-doc-1", name = "Promo.pdf", mimeType = "application/pdf", sizeBytes = 2048L)
            )
        }
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        // Creation bottom sheet has the 4 core actions and NO Scan Server QR tile
        composeRule.onNodeWithTag("drive_new_fab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet_new_folder").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_upload_media").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_upload_file").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_new_note").assertIsDisplayed()
        org.junit.Assert.assertEquals(
            0,
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("sheet_scan_qr")).fetchSemanticsNodes().size
        )
        assertEqualsZeroMatches("Scan Server QR")
        // Dismiss creation sheet cleanly via Compose actions (no Espresso dependency)
        composeRule.onNodeWithTag("sheet_new_folder").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        // Open file overflow actions -> Report spam
        composeRule.onNodeWithContentDescription("More actions for Promo.pdf").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_toggle_spam").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Open left drawer -> Spam destination shows the reported item
        composeRule.onNodeWithTag("top_menu_or_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_spam").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Promo.pdf").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("empty_spam_button").assertIsDisplayed()

        // Empty Spam clears items and shows empty state
        composeRule.onNodeWithTag("empty_spam_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("No spam files").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No spam files").assertIsDisplayed()
    }

    @Test
    fun settingsAdaptiveNetworkQuality_showsLiveBannerAndAllowsSelectingWifiAndMeteredQualities() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_hub_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_network_status_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_download_quality_wifi_row").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("wifi_dl_quality_high")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wifi_dl_quality_high").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_readonly_switch").performScrollTo()
        composeRule.onNodeWithTag("settings_download_quality_metered_row").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("metered_dl_quality_low")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("metered_dl_quality_low").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_respect_data_saver_switch").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun searchFilterChips_includeStarredSharedAndOfflineStatusFilters() {
        runBlocking {
            AppDatabase.getInstance(application).driveDao().upsertAll(
                listOf(
                    FileItemEntity(id = "f-star", name = "StarredDoc.md", mimeType = "text/markdown", isStarred = true),
                    FileItemEntity(id = "f-plain", name = "PlainDoc.md", mimeType = "text/markdown", isStarred = false)
                )
            )
        }
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("search_input").performTextReplacement("Doc")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_chip_starred").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("StarredDoc.md").assertIsDisplayed()
        assertEqualsZeroMatches("PlainDoc.md")
        composeRule.onNodeWithTag("filter_chip_shared").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("filter_chip_offline").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsBackupAndAutoPurgeRows_areVisibleAndInteractive() {
        val viewModel = DriveViewModel(application)
        composeRule.setContent {
            PocketDriveApp(viewModel = viewModel)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_hub_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_overlay_settings_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_backup_folder_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_auto_purge_switch").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xxhdpi")
    fun markdownLiveEditor_switchesBetweenPreviewEditAndSplitModes() {
        composeRule.setContent {
            com.lateinlabs.pocketdrive.ui.components.MarkdownLiveEditor(
                fileName = "Notes.md",
                text = "# Hello PocketDrive\n- [x] Done task\n- [ ] Next task",
                isDirty = false,
                isReadOnly = false,
                onTextChange = {},
                onSave = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("editor_mode_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_preview_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_mode_edit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown_edit_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_mode_split").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown_preview_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_edit_pane").assertIsDisplayed()
    }

    private fun assertEqualsZeroMatches(text: String) {
        val count = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size
        org.junit.Assert.assertEquals("Expected '$text' to be filtered out, found $count", 0, count)
    }
}
