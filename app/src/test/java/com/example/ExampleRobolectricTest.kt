package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.LinkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
