package com.example.baseapp.update

data class ReleaseInfo(
    val version: String,
    val downloadUrl: String,
    val signatureDownloadUrl: String?,
    val description: String?,
    val createdAt: String?,
)