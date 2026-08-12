package com.example.baseapp.update

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows

class VersionComparatorTest {
    @Test
    fun comparesEqualVersionsAsEqual() {
        assertEquals(0, compareVersions("1.2.3", "1.2.3"))
    }

    @Test
    fun comparesEachNumericSegment() {
        assertEquals(1, compareVersions("2.0.0", "1.99.99"))
        assertEquals(1, compareVersions("1.10.0", "1.9.9"))
        assertEquals(1, compareVersions("1.2.4", "1.2.3"))
    }

    @Test
    fun prereleaseIsOlderThanItsStableRelease() {
        assertEquals(-1, compareVersions("1.0.0-dev.1", "1.0.0"))
        assertEquals(1, compareVersions("1.0.0", "1.0.0-dev.1"))
    }

    @Test
    fun rejectsMalformedVersions() {
        assertThrows(IllegalArgumentException::class.java) {
            compareVersions("1.0", "1.0.0")
        }
    }
}