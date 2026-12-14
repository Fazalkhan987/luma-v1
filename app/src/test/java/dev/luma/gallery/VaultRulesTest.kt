package dev.luma.gallery

import org.junit.Assert.*
import org.junit.Test

class VaultRulesTest {
    @Test fun pinRules() {
        assertTrue(VaultRules.validPin("012345"))
        assertTrue(VaultRules.validPin("987654321012"))
        assertFalse(VaultRules.validPin("99999"))
        assertFalse(VaultRules.validPin("1234567891234"))
        assertFalse(VaultRules.validPin("123A56"))
    }

    @Test fun answersUseUnambiguousNormalizedValues() {
        val original = listOf("  Apple   Tree  ","Café","PeAR")
        val equivalent = listOf("APPLE Tree","cafe\u0301","pear")
        assertEquals(VaultRules.recovery(original),VaultRules.recovery(equivalent))
        assertNotEquals(VaultRules.recovery(original),VaultRules.recovery(equivalent.reversed()))
        assertNotEquals(VaultRules.recovery(listOf("aaaa","abbbb","cccc")),
            VaultRules.recovery(listOf("aaaaa","bbbb","cccc")))
    }

    @Test fun cooldownIncreasesAndCaps() {
        assertEquals(0L,VaultRules.delayMillis(4))
        assertEquals(30000L,VaultRules.delayMillis(5))
        assertEquals(60000L,VaultRules.delayMillis(6))
        assertEquals(3600000L,VaultRules.delayMillis(200))
    }
}
