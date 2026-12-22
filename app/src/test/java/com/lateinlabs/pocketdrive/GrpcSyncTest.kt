package com.lateinlabs.pocketdrive

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.lateinlabs.pocketdrive.data.grpc.GrpcConnectionStatus
import com.lateinlabs.pocketdrive.data.grpc.GrpcFileDelta
import com.lateinlabs.pocketdrive.data.grpc.GrpcFrameDecoder
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncClientFrame
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncProtocol
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncServerFrame
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncState
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.components.DriveTopSearchBar
import com.lateinlabs.pocketdrive.ui.screens.ServerHubScreen
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class GrpcSyncTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun protoCodec_roundTripsClientAndServerFrames() {
        val delta = GrpcFileDelta(
            id = "doc-42",
            parentId = "folder-root",
            name = "Architecture.md",
            isFolder = false,
            mimeType = "text/markdown",
            sizeBytes = 12345L,
            version = 4,
            isTrashed = false,
            isStarred = true,
            updatedAtMs = 1735000000123L
        )
        val clientFrame = GrpcSyncClientFrame(
            clientId = "android-pixel",
            sinceCursor = 1734999999000L,
            sentAtMs = 1735000000200L,
            eventType = GrpcSyncProtocol.EVENT_UPSERT,
            delta = delta
        )
        val decodedClient = GrpcSyncProtocol.decodeSyncClientFrame(
            GrpcSyncProtocol.encodeSyncClientFrame(clientFrame)
        )
        assertEquals(clientFrame.clientId, decodedClient.clientId)
        assertEquals(clientFrame.sinceCursor, decodedClient.sinceCursor)
        assertEquals(clientFrame.eventType, decodedClient.eventType)
        assertEquals(delta, decodedClient.delta)

        val serverFrame = GrpcSyncServerFrame(
            serverCursor = 1735000000500L,
            sentAtMs = 1735000000501L,
            eventType = GrpcSyncProtocol.EVENT_DELTA,
            activeStreams = 3,
            delta = delta,
            message = "SYNC_BROADCAST"
        )
        val decodedServer = GrpcSyncProtocol.decodeSyncServerFrame(
            GrpcSyncProtocol.encodeSyncServerFrame(serverFrame)
        )
        assertEquals(serverFrame.serverCursor, decodedServer.serverCursor)
        assertEquals(serverFrame.activeStreams, decodedServer.activeStreams)
        assertEquals(serverFrame.eventType, decodedServer.eventType)
        assertEquals(serverFrame.message, decodedServer.message)
        assertEquals(delta, decodedServer.delta)
    }

    @Test
    fun frameDecoder_reassemblesFragmentedAndTrailersFrames() {
        val dataFrame = GrpcSyncProtocol.encodeGrpcFrame(
            GrpcSyncProtocol.encodeSyncServerFrame(
                GrpcSyncServerFrame(
                    serverCursor = 999L,
                    eventType = GrpcSyncProtocol.EVENT_WELCOME,
                    activeStreams = 1,
                    message = "ok"
                )
            )
        )
        val trailersPayload = "grpc-status: 0\r\n".toByteArray(Charsets.UTF_8)
        val trailersFrame = GrpcSyncProtocol.encodeGrpcFrame(trailersPayload, flags = 0x80)
        val combined = dataFrame + trailersFrame

        val decoder = GrpcFrameDecoder()
        val collected = mutableListOf<com.lateinlabs.pocketdrive.data.grpc.DecodedGrpcFrame>()
        var idx = 0
        while (idx < combined.size) {
            val end = minOf(idx + 2, combined.size)
            collected.addAll(decoder.push(combined, idx, end - idx))
            idx = end
        }
        assertEquals(2, collected.size)
        assertTrue(!collected[0].isTrailers)
        assertEquals("WELCOME", GrpcSyncProtocol.decodeSyncServerFrame(collected[0].payload).eventType)
        assertTrue(collected[1].isTrailers)
        assertEquals(0, GrpcSyncProtocol.parseGrpcWebTrailers(collected[1].payload).first)
    }

    @Test
    fun serverHubScreen_showsLiveGrpcTelemetryAndBadges() {
        val state = DriveUiState(
            config = ServerConfig(
                serverUrl = "http://192.168.1.50:8443",
                username = "alex",
                activeMode = StorageMode.SELF_HOSTED,
                grpcPort = 50051
            ),
            grpcStatus = GrpcConnectionStatus(
                state = GrpcSyncState.STREAMING,
                transport = "gRPC/H2C",
                endpoint = "grpc://192.168.1.50:50051",
                activeStreams = 2,
                latencyMs = 14L,
                framesIn = 12L,
                framesOut = 8L
            )
        )
        composeRule.setContent {
            PocketDriveTheme {
                ServerHubScreen(
                    uiState = state,
                    composeYamlPreview = "services:\n  pocketdrive:",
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
        composeRule.onNodeWithText("H2 · 2").assertIsDisplayed()
        composeRule.onNodeWithText("grpc://192.168.1.50:50051").assertIsDisplayed()
        composeRule.onNodeWithText("14 ms").assertIsDisplayed()
        composeRule.onNodeWithTag("ping_grpc_button").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_grpc_button").assertIsDisplayed()
    }

    @Test
    fun topSearchBar_showsGrpcStatusBadgeInSelfHostedMode() {
        val state = DriveUiState(
            config = ServerConfig(
                serverUrl = "http://192.168.1.50:8443",
                username = "alex",
                activeMode = StorageMode.SELF_HOSTED
            ),
            grpcStatus = GrpcConnectionStatus(
                state = GrpcSyncState.STREAMING,
                latencyMs = 9L
            )
        )
        composeRule.setContent {
            PocketDriveTheme {
                DriveTopSearchBar(
                    uiState = state,
                    onMenuClick = {},
                    onBackClick = {},
                    onSearchQueryChange = {},
                    onSearchFocusChange = {},
                    onFilterSelect = {},
                    onToggleLayout = {},
                    onAccountClick = {},
                    onClearSelection = {},
                    onSelectAll = {},
                    onBatchStar = {},
                    onBatchMove = {},
                    onBatchTrash = {}
                )
            }
        }
        composeRule.onNodeWithTag("app_grpc_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("H2 9ms").assertIsDisplayed()
    }
}
