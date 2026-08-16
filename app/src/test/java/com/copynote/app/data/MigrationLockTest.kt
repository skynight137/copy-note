package com.copynote.app.data

import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MigrationLockTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `migration lock serializes concurrent owners`() {
        val lockFile = File(temporaryFolder.root, "accounts.migration.lock")
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)
        val order = Collections.synchronizedList(mutableListOf<String>())
        val executor = Executors.newFixedThreadPool(2)

        try {
            val first =
                executor.submit {
                    MigrationLock(lockFile).withLock {
                        order += "first"
                        firstEntered.countDown()
                        releaseFirst.await(2, TimeUnit.SECONDS)
                    }
                }
            assertTrue(firstEntered.await(2, TimeUnit.SECONDS))

            val second =
                executor.submit {
                    MigrationLock(lockFile).withLock {
                        order += "second"
                        secondEntered.countDown()
                    }
                }

            assertFalse(secondEntered.await(200, TimeUnit.MILLISECONDS))
            releaseFirst.countDown()
            assertTrue(secondEntered.await(2, TimeUnit.SECONDS))
            first.get(2, TimeUnit.SECONDS)
            second.get(2, TimeUnit.SECONDS)
            assertEquals(listOf("first", "second"), order)
        } finally {
            executor.shutdownNow()
        }
    }
}