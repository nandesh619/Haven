package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL

class HttpSafetyTest {
    @Test fun preservesAuthOnlyWhenSchemeHostAndPortMatch() {
        assertTrue(HttpSafety.shouldPreserveAuthHeader(URL("https://example.org/a"), URL("https://EXAMPLE.ORG:443/b")))
        assertFalse(HttpSafety.shouldPreserveAuthHeader(URL("https://example.org/a"), URL("http://example.org/b")))
        assertFalse(HttpSafety.shouldPreserveAuthHeader(URL("http://example.org:9696/a"), URL("http://example.org:9697/b")))
        assertFalse(HttpSafety.shouldPreserveAuthHeader(URL("https://example.org/a"), URL("https://other.org/b")))
    }

    @Test fun rejectsNonHttpSchemes() {
        assertThrows(IllegalArgumentException::class.java) {
            HttpSafety.requireHttpScheme(URL("file:///etc/passwd"))
        }
    }

    @Test fun enforcesStreamingByteLimitOnStreamAndFile() {
        val ok = HttpSafety.readBoundedBytes(ByteArrayInputStream("hello".toByteArray()), 5)
        assertEquals("hello", String(ok))
        assertThrows(IllegalArgumentException::class.java) {
            HttpSafety.readBoundedBytes(ByteArrayInputStream("hello!".toByteArray()), 5)
        }
        val temp = File.createTempFile("haven-http-safety-", ".bin")
        try {
            assertThrows(IllegalArgumentException::class.java) {
                HttpSafety.copyBoundedToFile(ByteArrayInputStream(ByteArray(128)), temp, 64L)
            }
            assertFalse("Partial oversized file should be deleted", temp.exists())
        } finally {
            temp.delete()
        }
    }

    @Test fun stripsAuthHeaderAcrossCrossPortRedirect() {
        var targetSawKey: String? = null
        var sameOriginSawKey: String? = null
        LocalHttpFixture { req ->
            targetSawKey = req.headers["x-api-key"]
            FixtureResponse(200, "ok")
        }.use { target ->
            LocalHttpFixture { req ->
                when (req.path) {
                    "/same" -> FixtureResponse(302, headers = mapOf("Location" to "/same-dest"))
                    "/same-dest" -> {
                        sameOriginSawKey = req.headers["x-api-key"]
                        FixtureResponse(200, "same")
                    }
                    "/cross" -> FixtureResponse(302, headers = mapOf("Location" to "${target.baseUrl}/final"))
                    else -> FixtureResponse(404)
                }
            }.use { source ->
                val sameConn = HttpSafety.openWithSafeRedirects(
                    initialUrl = "${source.baseUrl}/same",
                    connectTimeoutMs = 5_000,
                    readTimeoutMs = 5_000,
                    authHeaders = mapOf("X-Api-Key" to "secret")
                )
                try {
                    assertEquals(200, sameConn.connection.responseCode)
                    assertEquals("secret", sameOriginSawKey)
                } finally {
                    sameConn.connection.disconnect()
                }

                val crossConn = HttpSafety.openWithSafeRedirects(
                    initialUrl = "${source.baseUrl}/cross",
                    connectTimeoutMs = 5_000,
                    readTimeoutMs = 5_000,
                    authHeaders = mapOf("X-Api-Key" to "secret")
                )
                try {
                    assertEquals(200, crossConn.connection.responseCode)
                    assertNull("API key must not be forwarded to another port", targetSawKey)
                } finally {
                    crossConn.connection.disconnect()
                }
            }
        }
    }
}
