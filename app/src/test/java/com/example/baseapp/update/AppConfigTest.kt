package com.example.baseapp.update

import org.junit.Assert.assertEquals
import org.junit.Test

class AppConfigTest {
    @Test
    fun usesTheProjectReleaseManifestUrl() {
        assertEquals(
            "https://raw.githubusercontent.com/skynight137/base-app/main/app-release.json",
            AppConfig.RELEASE_MANIFEST_URL,
        )
    }
}