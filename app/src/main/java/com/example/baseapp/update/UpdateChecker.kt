package com.example.baseapp.update

import java.net.HttpURLConnection
import java.net.URL

object AppConfig {
    const val RELEASE_MANIFEST_URL =
        "https://raw.githubusercontent.com/skynight137/base-app/main/app-release.json"
}

class UpdateChecker(
    private val manifestUrl: String = AppConfig.RELEASE_MANIFEST_URL,
    private val parser: ReleaseManifestParser = ReleaseManifestParser(),
) {
    fun check(): Result<ReleaseInfo> = runCatching {
        val connection = URL(manifestUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        try {
            connection.connect()
            require(connection.responseCode in 200..299) {
                "Update server returned HTTP ${connection.responseCode}"
            }
            parser.parse(connection.inputStream.bufferedReader().use { it.readText() }).getOrThrow()
        } finally {
            connection.disconnect()
        }
    }
}