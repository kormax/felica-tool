package com.kormax.felicatool.device.controller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NfcControllerManufacturerTest {
    @Test
    fun manufacturerFromConfigurationName() {
        val manufacturers =
            mapOf(
                "libnfc-hal-st.conf" to StController,
                "libnfc-hal-st54j.conf" to StController,
                "libnfc-nxp.conf" to NxpController,
                "libnfc-nxpTransit.conf_24624" to NxpController,
                "libnfc-sec-vendor.conf" to SamsungController,
                "libnfc-nxp_RF.conf" to null,
                "libnfc-nci.conf" to null,
                "libnfc-storage.conf" to null,
            )

        for ((name, manufacturer) in manufacturers) {
            assertEquals(name, manufacturer, NfcControllerManufacturer.of(name))
        }
    }

    @Test
    fun manufacturerFromModelName() {
        val manufacturers =
            mapOf(
                "SN220T" to NxpController,
                "PN557" to NxpController,
                "S3NSEN6" to SamsungController,
                "ST21NFCL" to StController,
                "THN31" to null,
            )

        for ((model, manufacturer) in manufacturers) {
            assertEquals(model, manufacturer, NfcControllerManufacturer.ofModel(model))
        }
    }

    @Test
    fun firmwareFileFromConfiguration() {
        fun NfcControllerManufacturer.file(content: String) = firmwareFile(content, emptyList())

        assertEquals("/st54l_fw.bin", StController.file("STNFC_FW_BIN_NAME=\"/st54l_fw.bin\""))
        assertNull(StController.file("#STNFC_FW_BIN_NAME=\"st21nfc_fw.bin\""))
        assertNull(StController.file(""))
        assertNull(StController.firmwareFile(null, emptyList()))
        assertEquals(
            "libpn557_fw.so",
            NxpController.file("A=1\nNXP_FW_NAME = \"libpn557_fw.so\" # b"),
        )
        assertEquals(
            "sec_s3nsen6_firmware.bin",
            SamsungController.file("FW_FILE_NAME=\"sec_s3nsen6_firmware.bin\""),
        )
    }

    @Test
    fun modelFromFirmwareFileName() {
        val models =
            listOf(
                Triple(StController, "/st54l_fw.bin", "ST54L"),
                Triple(StController, "/vendor/firmware/st54l_fw_jp.bin", "ST54L"),
                Triple(StController, "st54l_conf.txt", "ST54L"),
                Triple(StController, "firmware.bin", null),
                Triple(StController, "stock_fw.bin", null),
                Triple(NxpController, "libsnapshot_fw.so", null),
                Triple(NxpController, "libfoo_fw.so", null),
                Triple(NxpController, "libpn557_fw.so", "PN557"),
                Triple(NxpController, "sn300t_fw.so", "SN300T"),
                Triple(SamsungController, "sec_s3nsen6_firmware.bin", "S3NSEN6"),
            )

        for ((manufacturer, file, model) in models) {
            assertEquals(file, model, manufacturer.firmwareModel(file))
        }
    }

    @Test
    fun stFirmwareFallbackWithOneSettingsFile() {
        val content = "STNFC_FW_CONF_STORAGE=\"/vendor/etc/nfc/\""

        assertEquals("/vendor/etc/nfc/", StController.settingsDirectory(content))
        assertNull(StController.settingsDirectory("STNFC_FW_BIN_NAME=\"st54j_fw.bin\""))
        assertNull(NxpController.settingsDirectory(content))
        assertEquals(
            "st54l_conf.txt",
            StController.firmwareFile(content, listOf("st54l_conf.txt", "readme.txt")),
        )
        assertNull(StController.firmwareFile(content, listOf("st54l_conf.txt", "st21_conf.txt")))
        assertNull(NxpController.firmwareFile(content, listOf("st54l_conf.txt")))
    }

    @Test
    fun controllerFromStPartNumber() {
        val property = NfcControllerManufacturer.properties.single()

        assertEquals("ST54K", StController.name("ST54K1ATEFL9CQJ9"))
        assertEquals("ST54L", StController.name("ST54L01AEL9CCK5"))
        assertEquals("ST21NFCL", StController.name("ST21NFCL"))
        assertNull(StController.name("default"))
        assertEquals(
            "ST54K",
            NfcControllerManufacturer.statedName(mapOf(property to "ST54K1ATEFL9CQJ9")),
        )
        assertNull(NfcControllerManufacturer.statedName(emptyMap()))
    }

    @Test
    fun integratedSecureElementByControllerModel() {
        val integrated =
            mapOf(
                NxpController to mapOf("SN220" to true, "PN557" to false),
                StController to mapOf("ST54L" to true, "ST21NFCL" to false),
                SamsungController to mapOf("S3NSEN6" to false),
            )

        for ((manufacturer, models) in integrated) {
            for ((model, expected) in models) {
                assertEquals(model, expected, manufacturer.integratesSecureElement(model))
            }
        }
    }
}
