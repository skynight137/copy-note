package com.copynote.app.update

import org.json.JSONObject

data class ReleaseManifest(
    val version: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long? = null,
    val signatureDownloadUrl: String? = null,
    val signatureKeyFingerprint: String? = null,
) {
    companion object {
        fun parse(json: String): ReleaseManifest {
            val objectJson = JSONObject(json)
            val version = objectJson.getString("version").trim()
            val description = objectJson.optString("description", "")
            val downloadUrl = objectJson.getString("download_url").trim()
            val sha256 = objectJson.getString("sha256").trim()
            val sizeBytes =
                if (objectJson.has("size_bytes")) {
                    objectJson.getLong("size_bytes").also { require(it >= 0) }
                } else {
                    null
                }
            val signatureDownloadUrl =
                objectJson.optString("signature_download_url", "").trim().ifEmpty { null }
            val signatureKeyFingerprint =
                objectJson
                    .optString("signature_key_fingerprint", "")
                    .trim()
                    .ifEmpty { null }

            require(SEMANTIC_VERSION.matches(version)) { "invalid release version" }
            require(downloadUrl.isHttpsUrl()) { "release download must use HTTPS" }
            require(LOWERCASE_SHA256.matches(sha256)) { "invalid release digest" }
            if (signatureDownloadUrl != null) {
                require(signatureDownloadUrl.isHttpsUrl()) {
                    "release signature must use HTTPS"
                }
                require(!signatureKeyFingerprint.isNullOrBlank()) {
                    "release signature fingerprint must not be blank"
                }
            }
            require(signatureDownloadUrl != null || signatureKeyFingerprint == null) {
                "release signature metadata must be complete"
            }
            if (signatureKeyFingerprint != null) {
                require(GPG_FINGERPRINT.matches(signatureKeyFingerprint)) {
                    "invalid release signature fingerprint"
                }
            }

            return ReleaseManifest(
                version = version,
                description = description,
                downloadUrl = downloadUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                signatureDownloadUrl = signatureDownloadUrl,
                signatureKeyFingerprint = signatureKeyFingerprint?.uppercase(),
            )
        }
    }
}

internal val SEMANTIC_VERSION =
    Regex(
        """^v?\d+\.\d+\.\d+(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$"""
    )

internal val LOWERCASE_SHA256 = Regex("^[0-9a-f]{64}$")

internal val GPG_FINGERPRINT = Regex("^[A-Fa-f0-9]{40}$")

internal fun String.isHttpsUrl(): Boolean = startsWith("https://") && length > "https://".length
