package com.kormax.felicatool.device

import com.kormax.felicatool.device.controller.NxpController
import com.kormax.felicatool.device.controller.SamsungController
import com.kormax.felicatool.device.controller.StController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NfcControllerInfoTest {
    @Test
    fun controllerModelFromVendorConfiguration() {
        val nxp = nfcConfiguration("libpn557_fw.so", "libnfc-nxp.conf")
        val samsung = nfcConfiguration("sec_s3nsen6_firmware.bin", "libnfc-sec-vendor.conf")
        val other = nfcConfiguration("st54l_fw.bin", "libnfc-nci.conf")

        assertEquals(NxpController, nxp.manufacturer)
        assertEquals("PN557", nxp.model)
        assertEquals(SamsungController, samsung.manufacturer)
        assertEquals("S3NSEN6", samsung.model)
        assertEquals("ST54L", nfcConfiguration("/st54l_fw_jp.bin").model)
        assertNull(nfcConfiguration(null).model)
        assertNull(other.manufacturer)
        assertNull(other.model)
    }

    @Test
    fun stModelFromSettingsFile() {
        fun configuration(vararg settingsFiles: String) =
            NfcControllerConfiguration(
                "/vendor/etc/libnfc-hal-st.conf",
                null,
                settingsFiles.asList(),
            )

        assertEquals("ST54L", configuration("st54l_conf.txt", "readme.txt").model)
        assertNull(configuration().model)
    }

    @Test
    fun firmwareModelWithMultipleConfigurations() {
        assertEquals("ST21NFC", firmwareModel("/st21nfc_fw.bin", "/st21nfc_fw_jp.bin"))
        assertNull(firmwareModel("st54l_fw.bin", null))
        assertNull(firmwareModel("st54l_fw.bin", "st21nfc_fw.bin"))
        assertNull(firmwareModel())
    }

    @Test
    fun unknownManufacturerWithMixedConfigurations() {
        val st = nfcConfiguration("st54j_fw.bin")
        val nxp = nfcConfiguration("st54j_fw.bin", "libnfc-nxp.conf")

        assertEquals(StController, nfcControllerInfo(listOf(st)).manufacturer)
        assertNull(nfcControllerInfo(listOf(st, nxp)).manufacturer)
        assertNull(nfcControllerInfo(emptyList()).manufacturer)
    }

    private fun firmwareModel(vararg firmwareFiles: String?) =
        NfcController.firmwareModel(firmwareFiles.map { nfcConfiguration(it) })
}
