package dev.luma.gallery

import org.junit.Assert.*
import org.junit.Test

class MediaAccessTest {
    @Test fun managementRequiredEvenWithFullOrSelectedReadAccess() {
        for (grants in listOf(listOf(true), listOf(true, true), listOf(false, false, true), listOf(false))) {
            val access = mediaAccess(false, grants)
            assertEquals(MediaAccess.NEEDS_MANAGEMENT, access)
            assertFalse(access.canRead)
        }
    }

    @Test fun managementAloneCannotReadMedia() {
        val access = mediaAccess(true, listOf(false, false, false))
        assertEquals(MediaAccess.NEEDS_READ, access)
        assertFalse(access.canRead)
    }

    @Test fun limitedReadAccessIsPreserved() {
        assertEquals(MediaAccess.LIMITED, mediaAccess(true, listOf(false, false, true)))
        assertEquals(MediaAccess.LIMITED, mediaAccess(true, listOf(true, false)))
        assertTrue(MediaAccess.LIMITED.canRead)
    }

    @Test fun recognizesLegacyAndModernReadGrants() {
        assertEquals(MediaAccess.FULL, mediaAccess(true, listOf(true)))
        assertEquals(MediaAccess.FULL, mediaAccess(true, listOf(true, true, false)))
        assertTrue(MediaAccess.FULL.canRead)
    }
}
