package com.copynote.app.update

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `newer semantic version is reported as available`() {
        val manifest =
            manifestJson(
                version = "1.1.0",
                description = "Faster account search",
                downloadUrl = "https://example.test/CopyNote-1.1.0.apk",
                payload = "apk",
            )
        val checker =
            checker(
                installedVersion = "1.0.3",
                responses =
                    mapOf(
                        MANIFEST_URL to manifest.toByteArray(),
                        "https://example.test/CopyNote-1.1.0.apk" to "apk".toByteArray(),
                    ),
            )

        val result = checker.check()

        assertTrue(result is UpdateResult.UpdateAvailable)
        assertEquals(
            "Faster account search",
            (result as UpdateResult.UpdateAvailable).manifest.description,
        )
    }

    @Test
    fun `same version is reported as no update`() {
        val checker =
            checker(
                installedVersion = "1.0.3",
                responses =
                    mapOf(
                        MANIFEST_URL to
                            manifestJson(
                                    version = "1.0.3",
                                    description = "Current",
                                    downloadUrl = "https://example.test/current.apk",
                                    payload = "apk",
                                )
                                .toByteArray()
                    ),
            )

        assertTrue(checker.check() is UpdateResult.NoUpdate)
    }

    @Test
    fun `http manifest endpoint is rejected before network access`() {
        val transport = RecordingTransport(emptyMap())
        val checker =
            UpdateChecker(
                manifestUrl = "http://example.test/app-release.json",
                installedVersion = "1.0.0",
                cacheDirectory = temporaryFolder.root,
                transport = transport,
            )

        val result = checker.check()

        assertTrue(result is UpdateResult.MetadataFailure)
        assertFalse(transport.opened)
    }

    @Test
    fun `foreign-host manifest url is rejected before transport access`() {
        val transport = RecordingTransport(emptyMap())
        val checker =
            UpdateChecker(
                manifestUrl = MANIFEST_URL,
                installedVersion = "1.0.0",
                cacheDirectory = temporaryFolder.root,
                transport = transport,
            )
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://cdn.example.test/update.apk",
                sha256 = "0".repeat(64),
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.DownloadFailure)
        assertFalse(transport.opened)
    }

    @Test
    fun `foreign-host download from accepted manifest is rejected`() {
        val transport =
            RecordingTransport(
                mapOf(
                    MANIFEST_URL to
                        manifestJson(
                                version = "1.1.0",
                                description = "Update",
                                downloadUrl = "https://cdn.example.test/update.apk",
                                payload = "apk",
                            )
                            .toByteArray()
                )
            )
        val checker =
            UpdateChecker(
                manifestUrl = MANIFEST_URL,
                installedVersion = "1.0.0",
                cacheDirectory = temporaryFolder.root,
                transport = transport,
            )

        assertTrue(checker.check() is UpdateResult.MetadataFailure)
        val result =
            checker.downloadAndVerify(
                ReleaseManifest(
                    version = "1.1.0",
                    description = "Update",
                    downloadUrl = "https://cdn.example.test/update.apk",
                    sha256 = sha256("apk".toByteArray()),
                )
            )

        assertTrue(result is UpdateResult.DownloadFailure)
    }

    @Test
    fun `configured artifact origin permits metadata and artifacts on different hosts`() {
        val payload = "verified apk"
        val checker =
            checker(
                installedVersion = "1.0.0",
                artifactOriginUrl = ARTIFACT_ORIGIN_URL,
                responses =
                    mapOf(
                        MANIFEST_URL to
                            manifestJson(
                                    version = "1.1.0",
                                    description = "Update",
                                    downloadUrl = ARTIFACT_DOWNLOAD_URL,
                                    payload = payload,
                                    signatureUrl = ARTIFACT_SIGNATURE_URL,
                                )
                                .toByteArray(),
                        ARTIFACT_DOWNLOAD_URL to payload.toByteArray(),
                        ARTIFACT_SIGNATURE_URL to "valid signature".toByteArray(),
                    ),
                signatureVerifier = DetachedSignatureVerifier { _, _, _ -> true },
            )

        assertTrue(checker.check() is UpdateResult.UpdateAvailable)
        val result =
            checker.downloadAndVerify(
                ReleaseManifest(
                    version = "1.1.0",
                    description = "Update",
                    downloadUrl = ARTIFACT_DOWNLOAD_URL,
                    sha256 = sha256(payload.toByteArray()),
                    signatureDownloadUrl = ARTIFACT_SIGNATURE_URL,
                    signatureKeyFingerprint = TEST_FINGERPRINT,
                )
            )

        assertTrue(result is UpdateResult.VerifiedUpdate)
    }

    @Test
    fun `configured artifact origin rejects a third-host download before transport access`() {
        val transport = RecordingTransport(emptyMap())
        val checker =
            UpdateChecker(
                manifestUrl = MANIFEST_URL,
                installedVersion = "1.0.0",
                cacheDirectory = temporaryFolder.root,
                transport = transport,
                artifactOriginUrl = ARTIFACT_ORIGIN_URL,
            )
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://third.example.test/update.apk",
                sha256 = "0".repeat(64),
                signatureDownloadUrl = ARTIFACT_SIGNATURE_URL,
                signatureKeyFingerprint = TEST_FINGERPRINT,
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.DownloadFailure)
        assertTrue(transport.openedUrls.isEmpty())
    }

    @Test
    fun `configured artifact origin rejects a third-host signature before signature access`() {
        val payload = "verified apk"
        val transport = RecordingTransport(mapOf(ARTIFACT_DOWNLOAD_URL to payload.toByteArray()))
        val checker =
            UpdateChecker(
                manifestUrl = MANIFEST_URL,
                installedVersion = "1.0.0",
                cacheDirectory = temporaryFolder.root,
                transport = transport,
                artifactOriginUrl = ARTIFACT_ORIGIN_URL,
                signatureVerifier = DetachedSignatureVerifier { _, _, _ -> true },
            )
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = ARTIFACT_DOWNLOAD_URL,
                sha256 = sha256(payload.toByteArray()),
                signatureDownloadUrl = "https://third.example.test/update.apk.asc",
                signatureKeyFingerprint = TEST_FINGERPRINT,
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.SignatureFailure)
        assertTrue(transport.openedUrls.isEmpty())
    }

    @Test
    fun `release track helper distinguishes development and stable versions`() {
        assertEquals(ReleaseTrack.DEVELOPMENT, releaseTrackForVersion("1.0.4-dev.2"))
        assertEquals(ReleaseTrack.STABLE, releaseTrackForVersion("1.0.4"))
    }

    @Test
    fun `https origin normalizes omitted and explicit default ports`() {
        val origin = httpsOrigin(MANIFEST_URL)

        assertEquals(UpdateOrigin(host = "example.test", port = 443), origin)
        assertTrue("https://example.test:443/update.apk".matchesUpdateOrigin(origin))
    }

    @Test
    fun `https origin rejects foreign hosts and subdomains`() {
        val origin = httpsOrigin(MANIFEST_URL)

        assertFalse("https://cdn.example.test/update.apk".matchesUpdateOrigin(origin))
        assertFalse("https://example.test.attacker.test/update.apk".matchesUpdateOrigin(origin))
    }

    @Test
    fun `https origin rejects insecure user-info malformed and blank-host urls`() {
        val origin = httpsOrigin(MANIFEST_URL)
        val rejectedUrls =
            listOf(
                "http://example.test/update.apk",
                "https://user@example.test/update.apk",
                "https://%",
                "https:///update.apk",
            )

        rejectedUrls.forEach { url -> assertFalse(url.matchesUpdateOrigin(origin)) }
    }

    @Test
    fun `malformed manifest is rejected`() {
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses = mapOf(MANIFEST_URL to """{"version":"1.1.0"}""".toByteArray()),
            )

        val result = checker.check()

        assertTrue(result is UpdateResult.MetadataFailure)
        assertEquals(
            MetadataFailureKind.MANIFEST,
            (result as UpdateResult.MetadataFailure).kind,
        )
    }

    @Test
    fun `metadata transport failures are typed for retry decisions`() {
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses = emptyMap(),
            )

        val result = checker.check()

        assertTrue(result is UpdateResult.MetadataFailure)
        assertEquals(
            MetadataFailureKind.TRANSPORT,
            (result as UpdateResult.MetadataFailure).kind,
        )
    }

    @Test
    fun `installed version failures are typed separately from manifest failures`() {
        val checker =
            checker(
                installedVersion = "not-a-version",
                responses =
                    mapOf(
                        MANIFEST_URL to
                            manifestJson(
                                    version = "1.1.0",
                                    description = "Update",
                                    downloadUrl = "https://example.test/update.apk",
                                    payload = "apk",
                                )
                                .toByteArray()
                    ),
            )

        val result = checker.check()

        assertTrue(result is UpdateResult.MetadataFailure)
        assertEquals(
            MetadataFailureKind.VERSION,
            (result as UpdateResult.MetadataFailure).kind,
        )
    }

    @Test
    fun `digest mismatch deletes the cached artifact`() {
        val payload = "downloaded apk"
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://example.test/update.apk",
                sha256 = "0".repeat(64),
                signatureDownloadUrl = SIGNATURE_URL,
                signatureKeyFingerprint = TEST_FINGERPRINT,
            )
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses =
                    mapOf(
                        "https://example.test/update.apk" to payload.toByteArray(),
                        SIGNATURE_URL to "valid signature".toByteArray(),
                    ),
                signatureVerifier = DetachedSignatureVerifier { _, _, _ -> true },
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.DigestMismatch)
        assertFalse(temporaryFolder.root.walk().any { it.extension == "apk" })
    }

    @Test
    fun `matching digest and signature return a verified cached artifact`() {
        val payload = "verified apk"
        val digest = sha256(payload.toByteArray())
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://example.test/update.apk",
                sha256 = digest,
                signatureDownloadUrl = SIGNATURE_URL,
                signatureKeyFingerprint = TEST_FINGERPRINT,
            )
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses =
                    mapOf(
                        "https://example.test/update.apk" to payload.toByteArray(),
                        SIGNATURE_URL to "valid signature".toByteArray(),
                    ),
                signatureVerifier = DetachedSignatureVerifier { _, _, _ -> true },
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.VerifiedUpdate)
        val verified = (result as UpdateResult.VerifiedUpdate).apk
        assertEquals(payload, verified.readText())
        assertEquals(payload.length.toLong(), verified.length())
    }

    @Test
    fun `missing detached signature is rejected after a matching digest`() {
        val payload = "verified apk"
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://example.test/update.apk",
                sha256 = sha256(payload.toByteArray()),
                signatureDownloadUrl = null,
                signatureKeyFingerprint = null,
            )
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses = mapOf("https://example.test/update.apk" to payload.toByteArray()),
            )

        val result = checker.downloadAndVerify(manifest)

        assertFalse(result is UpdateResult.VerifiedUpdate)
        assertTrue(result is UpdateResult.SignatureFailure)
        assertFalse(temporaryFolder.root.walk().any { it.extension == "apk" })
    }

    @Test
    fun `invalid detached signature is rejected after a matching digest`() {
        val payload = "verified apk"
        val manifest = signedManifest(payload)
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses =
                    mapOf(
                        "https://example.test/update.apk" to payload.toByteArray(),
                        SIGNATURE_URL to "invalid signature".toByteArray(),
                    ),
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.SignatureFailure)
        assertFalse(temporaryFolder.root.walk().any { it.extension == "apk" })
    }

    @Test
    fun `cross-origin detached signature is rejected`() {
        val payload = "verified apk"
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "https://example.test/update.apk",
                sha256 = sha256(payload.toByteArray()),
                signatureDownloadUrl = "https://cdn.example.test/update.apk.asc",
                signatureKeyFingerprint = TEST_FINGERPRINT,
            )
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses = mapOf("https://example.test/update.apk" to payload.toByteArray()),
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.SignatureFailure)
        assertFalse(checker.transport.openedUrls.contains(manifest.signatureDownloadUrl))
    }

    @Test
    fun `signature mismatch is rejected even when digest matches`() {
        val payload = "verified apk"
        val manifest = signedManifest(payload)
        val checker =
            checker(
                installedVersion = "1.0.0",
                responses =
                    mapOf(
                        "https://example.test/update.apk" to payload.toByteArray(),
                        SIGNATURE_URL to "mismatched signature".toByteArray(),
                    ),
            )

        val result = checker.downloadAndVerify(manifest)

        assertTrue(result is UpdateResult.SignatureFailure)
        assertFalse(temporaryFolder.root.walk().any { it.extension == "apk" })
    }

    @Test
    fun `non-https artifact url is rejected`() {
        val manifest =
            ReleaseManifest(
                version = "1.1.0",
                description = "Update",
                downloadUrl = "http://example.test/update.apk",
                sha256 = "0".repeat(64),
            )
        val checker = checker(installedVersion = "1.0.0", responses = emptyMap())

        assertTrue(checker.downloadAndVerify(manifest) is UpdateResult.DownloadFailure)
    }

    @Test
    fun `http transport follows relative https redirects`() {
        val openedUrls = mutableListOf<String>()
        val transport = HttpUrlConnectionTransport { url ->
            openedUrls += url.toString()
            when (url.toString()) {
                "https://example.test/start.apk" ->
                    FakeHttpURLConnection(url, 302, location = "/final.apk")
                "https://example.test/final.apk" ->
                    FakeHttpURLConnection(url, 200, body = "verified apk".toByteArray())
                else -> error("unexpected URL: $url")
            }
        }

        val body = transport.open("https://example.test/start.apk").use { it.readBytes() }

        assertEquals("verified apk", body.toString(Charsets.UTF_8))
        assertEquals(
            listOf("https://example.test/start.apk", "https://example.test/final.apk"),
            openedUrls,
        )
    }

    @Test
    fun `http transport follows same-origin absolute redirects`() {
        val openedUrls = mutableListOf<String>()
        val transport = HttpUrlConnectionTransport { url ->
            openedUrls += url.toString()
            when (url.toString()) {
                "https://example.test/start.apk" ->
                    FakeHttpURLConnection(
                        url,
                        302,
                        location = "https://example.test/final.apk",
                    )
                "https://example.test/final.apk" ->
                    FakeHttpURLConnection(url, 200, body = "verified apk".toByteArray())
                else -> error("unexpected URL: $url")
            }
        }

        val body =
            transport
                .open(
                    "https://example.test/start.apk",
                    UpdateOrigin(host = "example.test", port = 443),
                )
                .use { it.readBytes() }

        assertEquals("verified apk", body.toString(Charsets.UTF_8))
        assertEquals(
            listOf("https://example.test/start.apk", "https://example.test/final.apk"),
            openedUrls,
        )
    }

    @Test
    fun `http transport rejects cross-host https redirect`() {
        val openedUrls = mutableListOf<String>()
        val transport = HttpUrlConnectionTransport { url ->
            openedUrls += url.toString()
            when (url.toString()) {
                "https://example.test/start.apk" ->
                    FakeHttpURLConnection(
                        url,
                        302,
                        location = "https://cdn.example.test/final.apk",
                    )
                else -> error("cross-host redirect must not be opened")
            }
        }

        val error =
            runCatching {
                    transport.open(
                        "https://example.test/start.apk",
                        UpdateOrigin(host = "example.test", port = 443),
                    )
                }
                .exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertEquals(listOf("https://example.test/start.apk"), openedUrls)
    }

    @Test
    fun `http transport rejects redirects that downgrade to http`() {
        val transport = HttpUrlConnectionTransport {
            FakeHttpURLConnection(it, 302, location = "http://example.test/final.apk")
        }

        val error =
            runCatching { transport.open("https://example.test/start.apk") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    private fun checker(
        installedVersion: String,
        responses: Map<String, ByteArray>,
        signatureVerifier: DetachedSignatureVerifier? = null,
        artifactOriginUrl: String = MANIFEST_URL,
    ): TestableUpdateChecker {
        val transport = RecordingTransport(responses)
        val updateChecker =
            if (signatureVerifier == null) {
                UpdateChecker(
                    manifestUrl = MANIFEST_URL,
                    installedVersion = installedVersion,
                    cacheDirectory = temporaryFolder.root,
                    transport = transport,
                    artifactOriginUrl = artifactOriginUrl,
                )
            } else {
                UpdateChecker(
                    manifestUrl = MANIFEST_URL,
                    installedVersion = installedVersion,
                    cacheDirectory = temporaryFolder.root,
                    transport = transport,
                    signatureVerifier = signatureVerifier,
                    artifactOriginUrl = artifactOriginUrl,
                )
            }
        return TestableUpdateChecker(
            checker = updateChecker,
            transport = transport,
        )
    }

    private fun manifestJson(
        version: String,
        description: String,
        downloadUrl: String,
        payload: String,
        signatureUrl: String = SIGNATURE_URL,
    ): String =
        """
        {
          "version": "$version",
          "description": "$description",
          "download_url": "$downloadUrl",
          "sha256": "${sha256(payload.toByteArray())}",
          "signature_download_url": "$signatureUrl",
          "signature_key_fingerprint": "$TEST_FINGERPRINT"
        }
        """
            .trimIndent()

    private fun signedManifest(payload: String): ReleaseManifest =
        ReleaseManifest(
            version = "1.1.0",
            description = "Update",
            downloadUrl = "https://example.test/update.apk",
            sha256 = sha256(payload.toByteArray()),
            signatureDownloadUrl = SIGNATURE_URL,
            signatureKeyFingerprint = TEST_FINGERPRINT,
        )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private data class TestableUpdateChecker(
        val checker: UpdateChecker,
        val transport: RecordingTransport,
    ) {
        fun check(): UpdateResult = checker.check()

        fun downloadAndVerify(manifest: ReleaseManifest): UpdateResult =
            checker.downloadAndVerify(manifest)
    }

    private class RecordingTransport(private val responses: Map<String, ByteArray>) :
        UpdateTransport {
        var opened = false
        val openedUrls = mutableListOf<String>()

        override fun open(url: String, allowedOrigin: UpdateOrigin?): InputStream {
            opened = true
            openedUrls += url
            return ByteArrayInputStream(responses[url] ?: error("no response for $url"))
        }
    }

    private class FakeHttpURLConnection(
        url: URL,
        private val status: Int,
        private val location: String? = null,
        private val body: ByteArray = ByteArray(0),
    ) : HttpURLConnection(url) {
        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false

        override fun connect() = Unit

        override fun getResponseCode(): Int = status

        override fun getHeaderField(name: String): String? =
            if (name.equals("Location", ignoreCase = true)) location else null

        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
    }

    companion object {
        private const val MANIFEST_URL = "https://example.test/app-release.json"
        private const val SIGNATURE_URL = "https://example.test/update.apk.asc"
        private const val ARTIFACT_ORIGIN_URL = "https://artifacts.example.test"
        private const val ARTIFACT_DOWNLOAD_URL = "$ARTIFACT_ORIGIN_URL/update.apk"
        private const val ARTIFACT_SIGNATURE_URL = "$ARTIFACT_ORIGIN_URL/update.apk.asc"
        private const val TEST_FINGERPRINT = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    }
}
