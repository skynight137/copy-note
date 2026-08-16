package com.copynote.app.data

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

internal class MigrationLock(private val lockFile: File) {
    fun <T> withLock(block: () -> T): T {
        val monitor =
            processMonitors.computeIfAbsent(lockFile.absoluteFile.normalize().path) { Any() }
        return synchronized(monitor) {
            lockFile.parentFile?.mkdirs()
            FileChannel.open(
                    lockFile.toPath(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                )
                .use { channel ->
                    channel.lock().use { block() }
                }
        }
    }

    private companion object {
        val processMonitors = ConcurrentHashMap<String, Any>()
    }
}
