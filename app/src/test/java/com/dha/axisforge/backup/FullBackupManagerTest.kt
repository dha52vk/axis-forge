package com.dha.axisforge.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FullBackupManagerTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun exportAndImport_roundTripsPrefsAndAssets() {
        val srcPrefs = temp.newFolder("src_prefs")
        val srcFiles = temp.newFolder("src_files")
        File(srcPrefs, "games.xml").writeText("<map><string name=\"list\">[]</string></map>")
        File(srcPrefs, "ui_settings.xml").writeText("<map><string name=\"theme_mode\">dark</string></map>")
        val cursorDir = File(srcFiles, "cursors").apply { mkdirs() }
        File(cursorDir, "custom.png").writeBytes(byteArrayOf(1, 2, 3, 4))

        val baos = ByteArrayOutputStream()
        val exported = FullBackupManager.exportBackup(srcPrefs, srcFiles, "1.2.1", baos)
        assertEquals(2, exported.prefFilesCount)
        assertEquals(1, exported.assetFilesCount)

        val dstPrefs = temp.newFolder("dst_prefs")
        val dstFiles = temp.newFolder("dst_files")
        val restored = FullBackupManager.importBackup(dstPrefs, dstFiles, ByteArrayInputStream(baos.toByteArray()))
        assertEquals(2, restored.prefFilesCount)
        assertEquals(1, restored.assetFilesCount)
        assertTrue(File(dstPrefs, "games.xml").isFile)
        assertTrue(File(dstPrefs, "ui_settings.xml").readText().contains("dark"))
        assertEquals(listOf<Byte>(1, 2, 3, 4), File(dstFiles, "cursors/custom.png").readBytes().toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun importBackup_rejectsMissingManifest() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("prefs/games.xml"))
            zos.write("<map/>".toByteArray())
            zos.closeEntry()
        }
        FullBackupManager.importBackup(temp.newFolder("p"), temp.newFolder("f"), ByteArrayInputStream(baos.toByteArray()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun importBackup_rejectsZipSlipTraversal() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"schemaVersion":1}""".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/../evil.txt"))
            zos.write("nope".toByteArray())
            zos.closeEntry()
        }
        FullBackupManager.importBackup(temp.newFolder("p2"), temp.newFolder("f2"), ByteArrayInputStream(baos.toByteArray()))
    }
}
