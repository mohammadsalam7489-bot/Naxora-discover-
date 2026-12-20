package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.AppUpdateChecker
import com.example.data.network.LinkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app_name string is Naxora Web`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Naxora Web", appName)
    }

    @Test
    fun `link verifier rejects unsafe or placeholder URLs and upgrades http to https`() {
        val verifier = LinkVerifier()
        assertNull(verifier.sanitizeHttpsUrl("http://localhost:8080"))
        assertNull(verifier.sanitizeHttpsUrl("https://example.com/tool"))
        assertNull(verifier.sanitizeHttpsUrl("javascript:alert(1)"))
        assertEquals("https://vocalremover.org", verifier.sanitizeHttpsUrl("http://vocalremover.org"))
        assertEquals("https://www.remove.bg", verifier.sanitizeHttpsUrl("www.remove.bg"))
    }

    @Test
    fun `parseReleaseJson extracts NaxoraWeb APK and timestamped CI tag accurately`() {
        val sampleJson = """
            {
              "tag_name": "v1.0.5-20261220100000",
              "name": "Naxora Web v1.0.5-20261220100000",
              "body": "Navigation tabs update",
              "html_url": "https://github.com/mohammadsalam7489-bot/Naxora-Web/releases/tag/v1.0.5-20261220100000",
              "published_at": "2026-12-20T18:00:00Z",
              "draft": false,
              "assets": [
                {
                  "name": "NaxoraWeb-v1.0.5-20261220100000.apk",
                  "size": 12345678,
                  "browser_download_url": "https://github.com/mohammadsalam7489-bot/Naxora-Web/releases/download/v1.0.5-20261220100000/NaxoraWeb-v1.0.5-20261220100000.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateChecker.parseReleaseJson(sampleJson)
        requireNotNull(parsed)
        assertEquals("1.0.5", parsed.latestVersion)
        assertTrue(parsed.apkDownloadUrl?.contains("NaxoraWeb") == true)
        assertTrue(AppUpdateChecker.isNewerVersion(parsed.latestVersion, "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion(parsed.latestVersion, "1.0.5"))
    }
}
