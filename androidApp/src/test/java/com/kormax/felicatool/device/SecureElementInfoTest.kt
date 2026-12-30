package com.kormax.felicatool.device

import org.junit.Assert.assertEquals
import org.junit.Test

class SecureElementInfoTest {
    @Test
    fun vendorFromSoftwarePrefix() {
        val vendors =
            mapOf(
                "JCOP7.0U" to SecureElementVendor.NXP,
                "UT8.2U" to SecureElementVendor.THALES,
                "OS1.0" to null,
                null to null,
            )

        for ((software, vendor) in vendors) {
            assertEquals(software, vendor, vendor(software, atr = null))
        }
    }

    @Test
    fun thalesVendorFromAtr() {
        val vendors =
            mapOf(
                "c8008131fe008066d0026a15e0012c" to SecureElementVendor.THALES,
                "c7008131fe008065d0023f1524b0" to SecureElementVendor.THALES,
                "3b8f8001804f0ca000000306030001000000006a" to null,
            )

        for ((atr, vendor) in vendors) {
            assertEquals(atr, vendor, vendor(software = null, atr))
        }
        assertEquals(SecureElementVendor.NXP, vendor("JCOP7.0U", "c8008131fe008066d0026a15e0012c"))
    }

    private fun vendor(software: String?, atr: String?): SecureElementVendor? {
        return SecureElementVendor.of(software, atr?.hexToByteArray())
    }
}
