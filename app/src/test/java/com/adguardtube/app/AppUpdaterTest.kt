package com.adguardtube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun detectsNewerSemanticVersions() {
        assertTrue(AppUpdater.isNewerVersion("1.1.0", "1.0.1"))
        assertTrue(AppUpdater.isNewerVersion("v1.1.0", "1.0.1"))
        assertTrue(AppUpdater.isNewerVersion("v1.10.0", "v1.2.9"))
        assertTrue(AppUpdater.isNewerVersion("2.0.0", "1.99.99"))
        assertTrue(AppUpdater.isNewerVersion("1.1.1", "1.1.0-debug"))
        assertTrue(AppUpdater.isNewerVersion("1.2.1", "1.2"))
    }

    @Test
    fun returnsFalseForSameOrOlderVersions() {
        assertFalse(AppUpdater.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(AppUpdater.isNewerVersion("1.2.0", "1.2"))
        assertFalse(AppUpdater.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(AppUpdater.isNewerVersion("1.0.9", "1.1.0"))
        assertFalse(AppUpdater.isNewerVersion("0.9.9", "1.0.0"))
        assertFalse(AppUpdater.isNewerVersion("1.1.0", "1.1.0-debug"))
        assertFalse(AppUpdater.isNewerVersion("", "1.0.0"))
    }

    @Test
    fun normalizesVersionLabelWithSingleLeadingV() {
        assertEquals("v1.1.0", AppUpdater.normalizeVersionLabel("1.1.0"))
        assertEquals("v1.1.0", AppUpdater.normalizeVersionLabel("v1.1.0"))
        assertEquals("v1.1.0", AppUpdater.normalizeVersionLabel("V1.1.0"))
    }
}
