package com.copynote.app.update

import java.io.File

sealed interface UpdateUiState {
    data object Idle : UpdateUiState

    data object Checking : UpdateUiState

    data class Available(
        val manifest: ReleaseManifest,
        val installedVersion: String,
    ) : UpdateUiState

    data class Downloading(val manifest: ReleaseManifest) : UpdateUiState

    data class Ready(val manifest: ReleaseManifest, val apk: File) : UpdateUiState

    data class Failure(
        val message: String,
        val metadataFailureKind: MetadataFailureKind? = null,
    ) : UpdateUiState
}
