package com.copynote.app.debug

import com.copynote.app.BuildConfig
import java.net.URI

private const val MAX_DEVICE_FIELD_LENGTH = 80
private const val MAX_GENERAL_FIELD_LENGTH = 256

data class DebugLogMetadata(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val updateChannel: String,
    val releasePageUrl: String,
    val manufacturer: String,
    val model: String,
    val product: String,
    val androidRelease: String,
    val apiLevel: Int,
    val supportedAbis: List<String>,
) {
    companion object {
        fun current(): DebugLogMetadata =
            DebugLogMetadata(
                packageName = BuildConfig.APPLICATION_ID,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                buildType = BuildConfig.BUILD_TYPE,
                updateChannel = BuildConfig.RELEASE_CHANNEL,
                releasePageUrl = sanitizedReleasePageUrl(BuildConfig.RELEASE_PAGE_URL),
                manufacturer = normalizedDeviceField(android.os.Build.MANUFACTURER.orEmpty()),
                model = normalizedDeviceField(android.os.Build.MODEL.orEmpty()),
                product = normalizedDeviceField(android.os.Build.PRODUCT.orEmpty()),
                androidRelease = normalizedField(android.os.Build.VERSION.RELEASE.orEmpty()),
                apiLevel = android.os.Build.VERSION.SDK_INT,
                supportedAbis =
                    android.os.Build.SUPPORTED_ABIS?.map(::normalizedDeviceField)
                        .orEmpty()
                        .filter(String::isNotBlank),
            )
    }
}

internal fun DebugLogMetadata.logLines(): List<String> =
    listOf(
        "package: ${normalizedField(packageName)}",
        "version_name: ${normalizedField(versionName)}",
        "version_code: $versionCode",
        "build_type: ${normalizedField(buildType)}",
        "update_channel: ${normalizedField(updateChannel)}",
        "release_page_url: ${sanitizedReleasePageUrl(releasePageUrl)}",
        "device_manufacturer: ${normalizedDeviceField(manufacturer)}",
        "device_model: ${normalizedDeviceField(model)}",
        "device_product: ${normalizedDeviceField(product)}",
        "android_release: ${normalizedField(androidRelease)}",
        "api_level: $apiLevel",
        "supported_abis: ${
            supportedAbis
                .map(::normalizedDeviceField)
                .filter(String::isNotBlank)
                .ifEmpty { listOf("none") }
                .joinToString(", ")
        }",
    )

private fun normalizedDeviceField(value: String): String =
    normalizedField(value, MAX_DEVICE_FIELD_LENGTH)

private fun normalizedField(value: String, maxLength: Int = MAX_GENERAL_FIELD_LENGTH): String =
    value.replace(Regex("\\s+"), " ").trim().take(maxLength).ifBlank { "unknown" }

private fun sanitizedReleasePageUrl(value: String): String =
    runCatching {
            val uri = URI(value)
            require(!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank())
            URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null).toString()
        }
        .getOrDefault("redacted")
