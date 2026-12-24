package com.owesistudio.moosakhata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CodeTest {
    @Test fun normalizeCodeCleansInput() {
        assertEquals("moosa-store", Crypto.normalizeCode("  Moosa Store "))
        assertEquals("moosa-store-2", Crypto.normalizeCode("MOOSA_store--2"))
    }

    @Test fun shortOrInvalidCodeRejected() {
        assertThrows(IllegalArgumentException::class.java) { Crypto.normalizeCode("ab") }
        assertThrows(IllegalArgumentException::class.java) { Crypto.normalizeCode("moosa!store") }
    }

    @Test fun sameCodeSameKhataEveryPhone() {
        val code = Crypto.normalizeCode("Moosa Store")
        assertEquals(Crypto.workspaceIdForCode(code), Crypto.workspaceIdForCode("moosa-store"))
        assertArrayEquals(Crypto.keyForCode(code), Crypto.keyForCode("moosa-store"))
        assertEquals(32, Crypto.keyForCode(code).size)
    }

    @Test fun differentCodeDifferentKhata() {
        assertNotEquals(Crypto.workspaceIdForCode("moosa-store"), Crypto.workspaceIdForCode("moosa-store-2"))
        assertNotEquals(
            Crypto.keyForCode("moosa-store").toList(),
            Crypto.keyForCode("moosa-store-2").toList()
        )
    }
}
