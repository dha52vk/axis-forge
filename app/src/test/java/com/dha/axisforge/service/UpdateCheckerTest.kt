package com.dha.axisforge.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isNewerVersion_comparesSemverCorrectly() {
        assertTrue(UpdateChecker.isNewerVersion("1.3.1", "1.3.0"))
        assertTrue(UpdateChecker.isNewerVersion("v1.4.0", "1.3.9"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.3.0.1", "1.3.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.3.0", "1.3.0"))
        assertFalse(UpdateChecker.isNewerVersion("v1.3.0", "1.3.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.9", "1.3.0"))
    }

    @Test
    fun parseReleaseJson_extractsTagUrlApkAndNotes() {
        val json = """
            {
              "tag_name": "v1.3.1",
              "html_url": "https://github.com/dha52vk/axis-forge/releases/tag/v1.3.1",
              "body": "Bug fixes and improvements",
              "assets": [
                { "name": "notes.txt", "browser_download_url": "https://example.com/notes.txt" },
                { "name": "AxisForge-v1.3.1-universal.apk", "browser_download_url": "https://example.com/app.apk" }
              ]
            }
        """.trimIndent()

        val info = UpdateChecker.parseReleaseJson(json)
        assertNotNull(info)
        assertEquals("v1.3.1", info!!.tagName)
        assertEquals("1.3.1", info.versionName)
        assertEquals("https://github.com/dha52vk/axis-forge/releases/tag/v1.3.1", info.htmlUrl)
        assertEquals("https://example.com/app.apk", info.apkUrl)
        assertEquals("Bug fixes and improvements", info.notes)
    }

    @Test
    fun parseReleaseJson_returnsNullWhenMissingRequiredFields() {
        assertNull(UpdateChecker.parseReleaseJson("{}"))
        assertNull(UpdateChecker.parseReleaseJson("not json"))
    }

    @Test
    fun parseReleaseFromRedirectUrl_extractsTagAndVersion() {
        val info = UpdateChecker.parseReleaseFromRedirectUrl(
            "https://github.com/dha52vk/axis-forge/releases/tag/v1.3.1"
        )
        assertNotNull(info)
        assertEquals("v1.3.1", info!!.tagName)
        assertEquals("1.3.1", info.versionName)
        assertNull(info.apkUrl)
        assertNull(UpdateChecker.parseReleaseFromRedirectUrl("https://github.com/dha52vk/axis-forge/releases"))
    }
}
