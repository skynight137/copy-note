package com.copynote.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseManifestTest {
    @Test
    fun `signed manifest requires a nonblank key fingerprint`() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                ReleaseManifest.parse(
                    """
                    {
                      "version": "1.1.0",
                      "description": "Update",
                      "download_url": "https://example.test/update.apk",
                      "signature_download_url": "https://example.test/update.apk.asc",
                      "signature_key_fingerprint": " ",
                      "sha256": "${"0".repeat(64)}"
                    }
                    """
                )
            }

        assertEquals("release signature fingerprint must not be blank", error.message)
    }

    @Test
    fun `signature metadata must be complete as a pair`() {
        assertThrows(IllegalArgumentException::class.java) {
            ReleaseManifest.parse(
                """
                {
                  "version": "1.1.0",
                  "description": "Update",
                  "download_url": "https://example.test/update.apk",
                  "signature_key_fingerprint": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                  "sha256": "${"0".repeat(64)}"
                }
                """
            )
        }
    }
}
