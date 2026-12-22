package com.tory.pms.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class AppUpdateCheckerTest {

    private val sampleManifest = """
        {
          "schemaVersion": 1,
          "apps": [
            {
              "id": "com.tory.pms",
              "channel": "irDirect",
              "versionCode": 5,
              "versionName": "0.2.0",
              "minSupportedVersionCode": 3,
              "apkUrl": "https://tory.ir/releases/pms/pms-0.2.0.apk",
              "sha256": "abc123",
              "changelog": "UI upgrade + A/B ads"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun detectsOptionalAndForcedUpdates() {
        val optional = AppUpdateChecker.parseManifest(sampleManifest, 4, "com.tory.pms", "irDirect")
        assertNotNull(optional)
        assertEquals(5, optional!!.versionCode)
        assertFalse(optional.forceUpdate)

        val forced = AppUpdateChecker.parseManifest(sampleManifest, 2, "com.tory.pms", "irDirect")
        assertNotNull(forced)
        assertTrue(forced!!.forceUpdate)

        val upToDate = AppUpdateChecker.parseManifest(sampleManifest, 5, "com.tory.pms", "irDirect")
        assertNull(upToDate)
    }

    @Test
    fun rejectsHttpApkUrlAndMismatchedChannel() {
        val httpJson = sampleManifest.replace("https://", "http://")
        assertNull(AppUpdateChecker.parseManifest(httpJson, 1, "com.tory.pms", "irDirect"))
        assertNull(AppUpdateChecker.parseManifest(sampleManifest, 1, "com.tory.pms", "globalStore"))
    }

    @Test
    fun verifiesSha256FileDigest() {
        val f = File.createTempFile("pms-sha", ".apk")
        try {
            val content = "tory-pms-test-bytes".toByteArray()
            f.writeBytes(content)
            val expected = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
            assertTrue(AppUpdateChecker.verifySha256(f, expected.uppercase()))
            assertFalse(AppUpdateChecker.verifySha256(f, "0".repeat(64)))
        } finally {
            f.delete()
        }
    }
}
