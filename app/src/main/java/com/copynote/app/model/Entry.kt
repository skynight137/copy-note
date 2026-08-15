package com.copynote.app.model

import java.util.UUID

/**
 * A single account entry: a user/pass pair plus app-only metadata (pin state and last-copied
 * timestamp).
 */
data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val user: String,
    val pass: String,
    val pinned: Boolean = false,
    val lastUsedAt: Long? = null,
)
