package com.lateinlabs.pocketdrive

import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.ui.components.formatBytes
import com.lateinlabs.pocketdrive.ui.components.formatFullTimestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveLogicAndEdgeCasesTest {

    @Test
    fun sanitizeFileName_handlesTraversalSlashesControlCharsAndDots() {
        assertEquals("Untitled", DriveRepository.sanitizeFileName(""))
        assertEquals("Untitled", DriveRepository.sanitizeFileName("   "))
        assertEquals("Untitled", DriveRepository.sanitizeFileName("."))
        assertEquals("Untitled", DriveRepository.sanitizeFileName(".."))
        assertEquals(".._.._etc_passwd", DriveRepository.sanitizeFileName("../../etc/passwd"))
        assertEquals("folder_name_here_", DriveRepository.sanitizeFileName("folder\\name\nhere\u0000"))
    }

    @Test
    fun sanitizeFileName_preservesExtensionOnLongNames() {
        val longBase = "a".repeat(250) + ".pdf"
        val result = DriveRepository.sanitizeFileName(longBase)
        assertTrue(result.length <= 200)
        assertTrue(result.endsWith(".pdf"))
    }

    @Test
    fun wouldCreateCycle_detectsDirectNestedAndExistingLoops() {
        val parents = mapOf(
            "root_folder" to null,
            "child_folder" to "root_folder",
            "grandchild_folder" to "child_folder",
            "other_folder" to null
        )

        // Self move
        assertTrue(DriveRepository.wouldCreateCycle("root_folder", "root_folder") { parents[it] })
        // Direct child
        assertTrue(DriveRepository.wouldCreateCycle("root_folder", "child_folder") { parents[it] })
        // Deep descendant
        assertTrue(DriveRepository.wouldCreateCycle("root_folder", "grandchild_folder") { parents[it] })
        // Unrelated sibling or null root
        assertFalse(DriveRepository.wouldCreateCycle("root_folder", "other_folder") { parents[it] })
        assertFalse(DriveRepository.wouldCreateCycle("root_folder", null) { parents[it] })

        // Pre-existing corrupted cycle must terminate safely instead of hanging
        val cyclicParents = mapOf("a" to "b", "b" to "a")
        assertTrue(DriveRepository.wouldCreateCycle("z", "a") { cyclicParents[it] })
    }

    @Test
    fun filterEffectivelyActive_hidesItemsInsideTrashedAncestorFolders() {
        val trashedRoot = FileItemEntity(
            id = "f1",
            parentId = null,
            name = "TrashedFolder",
            isFolder = true,
            isTrashed = true
        )
        val nestedFolder = FileItemEntity(
            id = "f2",
            parentId = "f1",
            name = "Subfolder",
            isFolder = true,
            isTrashed = false
        )
        val nestedFile = FileItemEntity(
            id = "file1",
            parentId = "f2",
            name = "Secret.pdf",
            isFolder = false,
            isTrashed = false
        )
        val healthyFile = FileItemEntity(
            id = "file2",
            parentId = null,
            name = "Visible.txt",
            isFolder = false,
            isTrashed = false
        )

        val active = DriveRepository.filterEffectivelyActive(
            listOf(trashedRoot, nestedFolder, nestedFile, healthyFile)
        )
        assertEquals(listOf("file2"), active.map { it.id })
    }

    @Test
    fun normalizeBaseUrl_prependsSchemeAndRejectsInvalidUrls() {
        assertEquals("http://192.168.1.50:8443/", DriveApiClientFactory.normalizeBaseUrl("192.168.1.50:8443"))
        assertEquals("https://drive.example.com/", DriveApiClientFactory.normalizeBaseUrl("  https://drive.example.com  "))

        val blankErr = runCatching { DriveApiClientFactory.normalizeBaseUrl("   ") }.exceptionOrNull()
        assertTrue(blankErr is IllegalArgumentException)

        val badHostErr = runCatching { DriveApiClientFactory.normalizeBaseUrl("http://") }.exceptionOrNull()
        assertTrue(badHostErr is IllegalArgumentException)
    }

    @Test
    fun formatters_renderSizesAndTimestampsCleanly() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("512.0 B", formatBytes(512L))
        assertEquals("1.0 KB", formatBytes(1024L))
        assertEquals("1.5 MB", formatBytes(1536L * 1024L))
        assertEquals("2.0 GB", formatBytes(2L * 1024L * 1024L * 1024L))
        assertTrue(formatFullTimestamp(1700000000000L).isNotBlank())
    }
}
