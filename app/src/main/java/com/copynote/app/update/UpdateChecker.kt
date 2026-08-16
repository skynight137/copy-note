package com.copynote.app.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class UpdateOrigin(
    val host: String,
    val port: Int,
)

internal fun httpsOrigin(url: String): UpdateOrigin {
    val uri = URI(url)
    require(uri.scheme.equals("https", ignoreCase = true))
    require(uri.userInfo == null)
    val host = uri.host
    require(!host.isNullOrBlank())
    return UpdateOrigin(
        host = host.lowercase(),
        port = uri.port.takeIf { it >= 0 } ?: 443,
    )
}

internal fun String.matchesUpdateOrigin(origin: UpdateOrigin): Boolean =
    runCatching {
            val uri = URI(this)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.userInfo == null &&
                !uri.host.isNullOrBlank() &&
                (uri.port.takeIf { it >= 0 } ?: 443) == origin.port &&
                uri.host.equals(origin.host, ignoreCase = true)
        }
        .getOrDefault(false)

internal interface UpdateTransport {
    fun open(url: String, allowedOrigin: UpdateOrigin? = null): InputStream
}

interface UpdateGateway {
    fun check(): UpdateResult

    fun downloadAndVerify(manifest: ReleaseManifest): UpdateResult
}

sealed interface UpdateResult {
    data class NoUpdate(val installedVersion: String) : UpdateResult

    data class UpdateAvailable(val manifest: ReleaseManifest) : UpdateResult

    data class MetadataFailure(
        val message: String,
        val kind: MetadataFailureKind = MetadataFailureKind.UNKNOWN,
    ) : UpdateResult

    data class DownloadFailure(val message: String) : UpdateResult

    data class DigestMismatch(val expected: String, val actual: String) : UpdateResult

    data class VerifiedUpdate(val manifest: ReleaseManifest, val apk: File) : UpdateResult
}

enum class MetadataFailureKind {
    TRANSPORT,
    MANIFEST,
    VERSION,
    UNKNOWN,
}

class UpdateChecker
internal constructor(
    private val manifestUrl: String,
    private val installedVersion: String,
    private val cacheDirectory: File,
    private val transport: UpdateTransport = HttpUrlConnectionTransport(),
) : UpdateGateway {
    private val configuredOrigin: UpdateOrigin? =
        runCatching { httpsOrigin(manifestUrl) }.getOrNull()

    override fun check(): UpdateResult {
        val origin = configuredOrigin
        if (origin == null || !manifestUrl.matchesUpdateOrigin(origin)) {
            return UpdateResult.MetadataFailure("Release metadata must use HTTPS.")
        }

        val manifestText =
            try {
                transport.open(manifestUrl, origin).use { input ->
                    readBoundedText(input, MAX_MANIFEST_BYTES)
                }
            } catch (_: Exception) {
                return UpdateResult.MetadataFailure(
                    message = "Release metadata could not be reached.",
                    kind = MetadataFailureKind.TRANSPORT,
                )
            }
        val manifest =
            try {
                ReleaseManifest.parse(manifestText)
            } catch (_: Exception) {
                return UpdateResult.MetadataFailure(
                    message = "Release metadata is invalid.",
                    kind = MetadataFailureKind.MANIFEST,
                )
            }
        val installed =
            try {
                SemanticVersion.parse(installedVersion)
            } catch (_: Exception) {
                return UpdateResult.MetadataFailure(
                    message = "The installed app version is invalid.",
                    kind = MetadataFailureKind.VERSION,
                )
            }
        val available =
            try {
                SemanticVersion.parse(manifest.version)
            } catch (_: Exception) {
                return UpdateResult.MetadataFailure(
                    message = "The release version metadata is invalid.",
                    kind = MetadataFailureKind.VERSION,
                )
            }
        return if (available > installed) {
            UpdateResult.UpdateAvailable(manifest)
        } else {
            UpdateResult.NoUpdate(installedVersion)
        }
    }

    override fun downloadAndVerify(manifest: ReleaseManifest): UpdateResult {
        val origin = configuredOrigin
        if (origin == null || !manifest.downloadUrl.matchesUpdateOrigin(origin)) {
            return UpdateResult.DownloadFailure(
                "The update download must use the configured release host."
            )
        }
        if (!LOWERCASE_SHA256.matches(manifest.sha256)) {
            return UpdateResult.DownloadFailure("The update metadata has an invalid digest.")
        }

        val safeVersion = manifest.version.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val destination = File(cacheDirectory, "CopyNote-$safeVersion.apk")
        val temporary = File(cacheDirectory, "$safeVersion.apk.part")
        return try {
            if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
                throw IOException("update cache unavailable")
            }
            temporary.delete()
            val digest = MessageDigest.getInstance("SHA-256")
            var bytes = 0L
            transport.open(manifest.downloadUrl, origin).use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        bytes += read
                        if (bytes > MAX_APK_BYTES) {
                            throw IOException("update exceeds size limit")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            val actual = digest.digest().toHex()
            if (actual != manifest.sha256) {
                temporary.delete()
                destination.delete()
                return UpdateResult.DigestMismatch(manifest.sha256, actual)
            }
            Files.move(
                temporary.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            UpdateResult.VerifiedUpdate(manifest, destination)
        } catch (_: Exception) {
            temporary.delete()
            UpdateResult.DownloadFailure("The update could not be downloaded.")
        }
    }

    private data class SemanticVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val prerelease: List<String>,
    ) : Comparable<SemanticVersion> {
        override fun compareTo(other: SemanticVersion): Int {
            compareValuesBy(this, other, SemanticVersion::major, SemanticVersion::minor)
                .takeIf { it != 0 }
                ?.let {
                    return it
                }
            if (patch != other.patch) return patch.compareTo(other.patch)
            if (prerelease.isEmpty() && other.prerelease.isNotEmpty()) return 1
            if (prerelease.isNotEmpty() && other.prerelease.isEmpty()) return -1
            for (index in 0 until minOf(prerelease.size, other.prerelease.size)) {
                val left = prerelease[index]
                val right = other.prerelease[index]
                if (left == right) continue
                val leftNumber = left.toIntOrNull()
                val rightNumber = right.toIntOrNull()
                if (leftNumber != null && rightNumber != null) {
                    return leftNumber.compareTo(rightNumber)
                }
                if (leftNumber != null) return -1
                if (rightNumber != null) return 1
                return left.compareTo(right)
            }
            return prerelease.size.compareTo(other.prerelease.size)
        }

        companion object {
            fun parse(version: String): SemanticVersion {
                val normalized = version.removePrefix("v").substringBefore('+')
                val parts = normalized.split('-', limit = 2)
                val core = parts.first().split('.')
                require(core.size == 3)
                return SemanticVersion(
                    major = core[0].toInt(),
                    minor = core[1].toInt(),
                    patch = core[2].toInt(),
                    prerelease = parts.getOrNull(1)?.split('.').orEmpty(),
                )
            }
        }
    }

    companion object {
        private const val BUFFER_SIZE = 16 * 1024
        private const val MAX_APK_BYTES = 100L * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 64L * 1024
    }
}

internal class HttpUrlConnectionTransport(
    private val openConnection: (URL) -> HttpURLConnection = { url ->
        (url.openConnection() as? HttpURLConnection)
            ?: throw IOException("unsupported update connection")
    }
) : UpdateTransport {
    override fun open(url: String, allowedOrigin: UpdateOrigin?): InputStream {
        httpsOrigin(url)
        if (allowedOrigin != null) {
            require(url.matchesUpdateOrigin(allowedOrigin)) {
                "update URL must use the configured release host"
            }
        }
        var currentUrl = url
        var redirects = 0
        while (true) {
            val connection =
                openConnection(URL(currentUrl)).apply {
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                }
            val responseCode = connection.responseCode
            if (responseCode in 200..299) {
                return try {
                    connection.inputStream
                } catch (error: Exception) {
                    connection.disconnect()
                    throw error
                }
            }
            if (responseCode in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("redirect has no location")
                }
                if (redirects++ >= MAX_REDIRECTS) {
                    throw IOException("too many update redirects")
                }
                currentUrl = resolveHttpsRedirect(currentUrl, location, allowedOrigin)
                continue
            }
            connection.disconnect()
            throw IOException("HTTP $responseCode")
        }
    }

    private companion object {
        private const val MAX_REDIRECTS = 5
    }
}

internal fun resolveHttpsRedirect(
    currentUrl: String,
    location: String,
    allowedOrigin: UpdateOrigin? = null,
): String {
    val resolvedUrl = URI(currentUrl).resolve(location).toString()
    httpsOrigin(resolvedUrl)
    if (allowedOrigin != null) {
        require(resolvedUrl.matchesUpdateOrigin(allowedOrigin)) {
            "update redirects must use the configured release host"
        }
    }
    return resolvedUrl
}

private fun readBoundedText(input: InputStream, maximumBytes: Long): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var bytes = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        bytes += read
        if (bytes > maximumBytes) throw IOException("response exceeds size limit")
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
