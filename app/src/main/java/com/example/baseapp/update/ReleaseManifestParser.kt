package com.example.baseapp.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ReleaseManifestParser(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun parse(rawJson: String): Result<ReleaseInfo> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val version = root.requiredString("version")
        val downloadUrl = root.requiredString("download_url")
        validateVersion(version)
        validateUrl(downloadUrl, "download_url")

        ReleaseInfo(
            version = version,
            downloadUrl = downloadUrl,
            signatureDownloadUrl = root.optionalString("signature_download_url")
                ?.also { validateUrl(it, "signature_download_url") },
            description = root.optionalString("description"),
            createdAt = root.optionalString("created_at"),
        )
    }

    private fun JsonElement.requiredString(name: String): String =
        optionalString(name)
            ?: error("Release manifest requires a non-blank '$name' field")

    private fun JsonElement.optionalString(name: String): String? =
        jsonObject[name]?.jsonPrimitive?.content?.trim()?.takeIf(String::isNotEmpty)

    private fun validateUrl(value: String, field: String) {
        require(value.startsWith("https://")) {
            "Release manifest '$field' must use an https URL"
        }
    }

    private fun validateVersion(value: String) {
        require(VERSION_PATTERN.matches(value)) {
            "Release manifest 'version' must use major.minor.patch semantic versioning"
        }
    }

    private companion object {
        val VERSION_PATTERN = Regex("""\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?""")
    }
}

internal fun compareVersions(left: String, right: String): Int {
    val leftVersion = SemanticVersion.parse(left)
    val rightVersion = SemanticVersion.parse(right)
    return leftVersion.compareTo(rightVersion)
}

private data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: String?,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int =
        compareValuesBy(this, other, SemanticVersion::major, SemanticVersion::minor, SemanticVersion::patch)
            .takeIf { it != 0 }
            ?: when {
                prerelease == null && other.prerelease == null -> 0
                prerelease == null -> 1
                other.prerelease == null -> -1
                else -> comparePrerelease(prerelease, other.prerelease)
            }

    private fun comparePrerelease(left: String, right: String): Int {
        val leftParts = left.split(".")
        val rightParts = right.split(".")
        for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
            val leftPart = leftParts.getOrNull(index) ?: return -1
            val rightPart = rightParts.getOrNull(index) ?: return 1
            if (leftPart == rightPart) continue
            val leftNumber = leftPart.toIntOrNull()
            val rightNumber = rightPart.toIntOrNull()
            return when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> leftPart.compareTo(rightPart)
            }
        }
        return 0
    }

    companion object {
        fun parse(value: String): SemanticVersion {
            val match = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$""").matchEntire(value)
                ?: throw IllegalArgumentException("Invalid semantic version: $value")
            return SemanticVersion(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].toInt(),
                patch = match.groupValues[3].toInt(),
                prerelease = match.groupValues[4].ifBlank { null },
            )
        }
    }
}