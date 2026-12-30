package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.OsaifuKeitaiStatus
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import com.kormax.felicatool.device.buildInfo
import com.kormax.felicatool.device.detectDevice
import com.kormax.felicatool.device.fakeAndroid
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceManufacturerTest {
    @Test
    fun caseInsensitiveManufacturerLookup() {
        assertEquals(Google, DeviceManufacturer.of("Google"))
        assertEquals(Samsung, DeviceManufacturer.of("samsung"))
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
}
