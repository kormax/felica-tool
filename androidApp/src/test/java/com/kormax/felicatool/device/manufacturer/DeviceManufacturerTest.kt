package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.OsaifuKeitaiStatus
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import com.kormax.felicatool.device.buildInfo
import com.kormax.felicatool.device.controller.NxpController
import com.kormax.felicatool.device.controller.SamsungController
import com.kormax.felicatool.device.controller.StController
import com.kormax.felicatool.device.detectDevice
import com.kormax.felicatool.device.deviceInfo
import com.kormax.felicatool.device.fakeAndroid
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceManufacturerTest {
    @Test
    fun caseInsensitiveManufacturerLookup() {
        assertEquals(Google, DeviceManufacturer.of("Google"))
        assertEquals(Samsung, DeviceManufacturer.of("samsung"))
        assertEquals(Oplus, DeviceManufacturer.of("OnePlus"))
        assertEquals(DeviceManufacturer.Other, DeviceManufacturer.of("Sony"))
    }

    @Test
    fun pixelOsaifuKeitaiStatusByModelCode() = runBlocking {
        val statuses =
            mapOf(
                "G020N" to OsaifuKeitaiStatus.SUPPORTED,
                "g020n" to OsaifuKeitaiStatus.SUPPORTED,
                "GZDQ6" to OsaifuKeitaiStatus.SUPPORTED_IN_JAPAN,
                "GP4BC" to OsaifuKeitaiStatus.BLOCKED_MODEL_CODE,
                "unknown" to OsaifuKeitaiStatus.UNKNOWN,
                "" to OsaifuKeitaiStatus.UNKNOWN,
            )

        for ((modelCode, status) in statuses) {
            val android =
                fakeAndroid(
                    buildInfo("Google", model = "Pixel", sku = modelCode),
                    states = flowOf(OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))),
                    felicaConfiguration = "00000011,eSE1\n00000014,content://provider",
                )
            assertEquals(modelCode, status, android.detectDevice().single().osaifuKeitai.status)
        }
    }

    @Test
    fun controllerFromSamsungFirmwareVersion() {
        val controllers =
            mapOf(
                "N02.20.A1.14" to (NxpController to listOf("SN300")),
                "NXP 1.10.56" to (NxpController to listOf("SN100", "SN110")),
                "NXP 12.21.25" to (NxpController to listOf("PN557")),
                "S07.02.36.11" to (SamsungController to emptyList<String>()),
                "S.LSI 6.2.8" to (SamsungController to emptyList<String>()),
                "T07.02.05.06" to (StController to listOf("ST21NFCL")),
                "Not available" to (null to emptyList<String>()),
                "1.0" to (null to emptyList<String>()),
            )

        for ((version, controller) in controllers) {
            val firmware = deviceInfo("Samsung", mapOf("nfc.fw.ver" to version)).nfcController
            assertEquals(version, firmware.firmwareVersion)
            assertEquals(version, controller, firmware.manufacturer to firmware.models)
        }
    }

    @Test
    fun samsungFirmwareAndSecureElementProperties() {
        val properties =
            mapOf(
                "nfc.fw.ver" to "N02.20.A1.14",
                "nfc.product.support.ese" to "1",
                "ro.security.ese.cosname" to "JCOP7.0U_00433953",
            )

        assertEquals(properties.keys, Samsung.properties.toSet())
        assertEquals(
            "N02.20.A1.14",
            deviceInfo("Samsung", properties).nfcController.firmwareVersion,
        )
        fun element(values: Map<String, String>) =
            deviceInfo("Samsung", values, secureElementAccessible = false).secureElements
        assertEquals(true, element(properties).present)
        assertEquals(false, element(mapOf("nfc.product.support.ese" to "0")).present)
        assertEquals(
            "JCOP7.0U",
            deviceInfo("Samsung", properties).secureElements.instances.single().softwareVersion,
        )
        assertNull(deviceInfo("Samsung").nfcController.firmwareVersion)
        assertNull(element(emptyMap()).present)
        assertEquals(0, element(emptyMap()).instances.size)
    }

    @Test
    fun controllerFromOplusProperty() {
        val properties = mapOf("persist.sys.nfc.chip_name" to "SN220T")
        assertEquals(listOf("SN220T"), deviceInfo("OPPO", properties).nfcController.models)
        assertEquals(emptyList<String>(), deviceInfo("OPPO").nfcController.models)
        assertEquals(properties.keys, Oplus.properties.toSet())
    }
}
