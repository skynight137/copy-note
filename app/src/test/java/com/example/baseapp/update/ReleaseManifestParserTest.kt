package com.example.baseapp.update

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class ReleaseManifestParserTest {
    private val parser = ReleaseManifestParser()

    @Test
    fun parsesRequiredAndOptionalReleaseFields() {
        val result = parser.parse(
            """
            {
              "created_at": "2026-08-11T00:00:00Z",
              "description": "First template release.",
              "download_url": "https://example.com/base-app-1.0.0.apk",
              "signature_download_url": "https://example.com/base-app-1.0.0.apk.asc",
              "version": "1.0.0"
            }
            """.trimIndent(),
        )

        assertTrue(result.isSuccess)
        assertEquals(
            ReleaseInfo(
                version = "1.0.0",
                downloadUrl = "https://example.com/base-app-1.0.0.apk",
                signatureDownloadUrl = "https://example.com/base-app-1.0.0.apk.asc",
                description = "First template release.",
                createdAt = "2026-08-11T00:00:00Z",
            ),
            result.getOrThrow(),
        )
    }

    @Test
    fun parsesManifestWithoutOptionalFields() {
        val result = parser.parse(
            """
            {
              "download_url": "https://example.com/base-app-1.0.0.apk",
              "version": "1.0.0"
            }
            """.trimIndent(),
        )

        assertTrue(result.isSuccess)
        assertEquals(null, result.getOrThrow().description)
        assertEquals(null, result.getOrThrow().signatureDownloadUrl)
        assertEquals(null, result.getOrThrow().createdAt)
    }

    @Test
    fun rejectsManifestWithoutVersion() {
        val result = parser.parse(
            """{"download_url":"https://example.com/base-app-1.0.0.apk"}""",
        )

        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("version"))
    }

    @Test
    fun rejectsManifestWithoutDownloadUrl() {
        val result = parser.parse("""{"version":"1.0.0"}""")

        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("download_url"))
    }

    @Test
    fun rejectsMalformedJson() {
        val result = parser.parse("""{"version":"1.0.0"""")

        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().isNotBlank())
    }
}