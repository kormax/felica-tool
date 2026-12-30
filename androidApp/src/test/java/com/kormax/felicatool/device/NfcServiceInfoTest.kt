package com.kormax.felicatool.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NfcServiceInfoTest {
    @Test
    fun persistentPackageSelection() {
        val info =
            NfcServiceInfo(
                listOf(
                    servicePackage("com.android.nfc", persistent = false),
                    servicePackage("com.google.android.nfc", persistent = true),
                ),
            )

        assertEquals("com.google.android.nfc", info.active?.packageName)
        assertEquals(NfcServiceVariant.GOOGLE, info.active?.variant)
    }

    @Test
    fun singlePackageSelection() {
        val info = NfcServiceInfo(listOf(servicePackage("com.android.nfc", persistent = false)))

        assertEquals(NfcServiceVariant.DEFAULT, info.active?.variant)
    }

    @Test
    fun ambiguousPackageSelection() {
        val names = listOf("com.android.nfc", "com.samsung.android.nfc")

        for (persistent in listOf(true, false)) {
            assertNull(NfcServiceInfo(names.map { servicePackage(it, persistent) }).active)
        }
        assertNull(NfcServiceInfo(emptyList()).active)
    }

    @Test
    fun variantFromPackageName() {
        val variants =
            mapOf(
                "com.android.nfc" to NfcServiceVariant.DEFAULT,
                "com.google.android.nfc" to NfcServiceVariant.GOOGLE,
                "com.samsung.android.nfc" to NfcServiceVariant.SAMSUNG,
                "com.android.nfcstm" to NfcServiceVariant.OTHER,
            )

        for ((packageName, variant) in variants) {
            assertEquals(variant, NfcServiceVariant.of(packageName))
        }
    }

    private fun servicePackage(packageName: String, persistent: Boolean) =
        NfcServicePackage(packageName, "17", 37, persistent, module = null)
}
