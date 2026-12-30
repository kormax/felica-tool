package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OsaifuKeitaiTest {
    private val firstReader = OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))

    @Test
    fun requiredEsePresentAndAbsent() {
        val configuration = "00000011,eSE1"
        assertEquals(
            OsaifuKeitaiStatus.SUPPORTED,
            deviceInfo(felicaConfiguration = configuration).osaifuKeitai.status,
        )
        for (properties in listOf(emptyMap(), mapOf(SAMSUNG_SECURE_ELEMENT to "0"))) {
            val device =
                deviceInfo(
                    "Samsung",
                    properties,
                    secureElementAccessible = false,
                    felicaConfiguration = configuration,
                )
            assertEquals(OsaifuKeitaiStatus.NO_SECURE_ELEMENT, device.osaifuKeitai.status)
        }
    }

    @Test
    fun configurationWithoutRequiredEse() {
        val statuses =
            mapOf(
                "00000001,1" to OsaifuKeitaiStatus.SUPPORTED,
                "foo,bar" to OsaifuKeitaiStatus.UNKNOWN,
                "" to OsaifuKeitaiStatus.UNKNOWN,
                null to OsaifuKeitaiStatus.NO_FELICA_CONFIGURATION,
            )

        for ((configuration, status) in statuses) {
            val device =
                deviceInfo(secureElementAccessible = false, felicaConfiguration = configuration)
            assertEquals(status, device.osaifuKeitai.status)
        }
    }

    @Test
    fun pixelModelCodeRestrictions() = runBlocking {
        val configuration = "00000011,eSE1\n00000014,content://provider"
        val pixel = buildInfo("Google", model = "Pixel 9a", sku = "GTF7P")
        suspend fun detect(build: BuildInfo, ese: Boolean = true) =
            fakeAndroid(
                    build,
                    eseDeclared = ese,
                    felicaConfiguration = configuration,
                    states = flowOf(firstReader),
                )
                .detectDevice()
                .single()

        val blocked = detect(pixel)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, blocked.osaifuKeitai.status)
        assertEquals("GTF7P", blocked.modelCode)
        assertEquals(OsaifuKeitaiStatus.NO_SECURE_ELEMENT, detect(pixel, false).osaifuKeitai.status)
        val generic = detect(buildInfo())
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, generic.osaifuKeitai.status)
        assertNull(generic.modelCode)
        val fallback = detect(pixel.copy(sku = "unknown", odmSku = "G020N"))
        assertEquals("G020N", fallback.modelCode)
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, fallback.osaifuKeitai.status)
        val preferred = detect(pixel.copy(odmSku = "G020N"))
        assertEquals("GTF7P", preferred.modelCode)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, preferred.osaifuKeitai.status)
    }

    @Test
    fun pixelConfigurationWithoutLocationCheck() = runBlocking {
        val pixel = buildInfo("Google", model = "Pixel 9a", sku = "GTF7P")
        val device =
            fakeAndroid(pixel, felicaConfiguration = "00000011,eSE1", states = flowOf(firstReader))
                .detectDevice()
                .single()
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, device.osaifuKeitai.status)
        assertEquals("GTF7P", device.modelCode)
    }

    @Test
    fun firstCommonConfigWithValidEntries() {
        fun configuration(vararg files: Pair<String, String?>) =
            OsaifuKeitai.configuration(
                files.associate { (path, text) -> path to text?.encodeToByteArray() },
            )

        assertNull(configuration())
        assertEquals(emptyMap<String, String>(), configuration("/etc/felica/mfm.cfg" to "1,2"))
        assertEquals(emptyMap<String, String>(), configuration("/etc/felica/common.cfg" to null))
        assertEquals(
            mapOf("00000011" to "eSE1"),
            configuration(
                "/product/etc/felica/common.cfg" to "# empty",
                "/vendor/etc/felica/common.cfg" to "00000011, eSE1\n",
                "/etc/felica/common.cfg" to "00000011,SIM1",
            ),
        )
    }

    @Test
    fun unknownStatusWithoutListedEseReaders() = runBlocking {
        val results =
            listOf(
                OmapiInfo.Available(emptyList()),
                OmapiInfo.Available(listOf(SecureElementReader("SIM1", null))),
                OmapiInfo.Unavailable,
            )
        for (state in results) {
            for (name in listOf("eSE", "eSE2")) {
                val device =
                    fakeAndroid(
                            buildInfo("OnePlus"),
                            properties = mapOf("persist.sys.nfc.chip_name" to "SN220T"),
                            felicaConfiguration = "00000011," + name,
                            states = flowOf(state),
                        )
                        .detectDevice()
                        .single()
                assertEquals(true, device.isComplete)
                assertEquals(OsaifuKeitaiStatus.UNKNOWN, device.osaifuKeitai.status)
                assertEquals(name, device.osaifuKeitai.requiredSecureElement)
                assertNull(device.osaifuKeitai.requiredSecureElementPresent)
            }
        }
    }

    @Test
    fun pixelSkuRestrictionsWithUnavailableOmapi() = runBlocking {
        for (sku in listOf("GP4BC", "G020N", "G4HCD")) {
            val info =
                fakeAndroid(
                        buildInfo("Google", "Pixel", sku),
                        felicaConfiguration = "00000011,eSE1\n00000014,content://provider",
                    )
                    .detectDevice()
                    .single()
                    .osaifuKeitai
            val expected =
                if (sku == "GP4BC") OsaifuKeitaiStatus.BLOCKED_MODEL_CODE
                else OsaifuKeitaiStatus.UNKNOWN
            assertEquals(expected, info.status)
        }
    }

    @Test
    fun commonConfigPresenceAndReaderRequirement() = runBlocking {
        suspend fun detect(files: Map<String, ByteArray?>) =
            fakeAndroid(extraFiles = files).detectDevice().single().osaifuKeitai
        val common = "/product/etc/felica/common.cfg"
        val auxiliary =
            mapOf(
                "/vendor/etc/felica/mfs.cfg" to byteArrayOf(),
                "/vendor/etc/felica/mfm.cfg" to byteArrayOf(),
            )
        for (files in listOf(emptyMap(), auxiliary)) {
            val info = detect(files)
            assertEquals(false, info.requiredConfigurationFilesPresent)
            assertNull(info.requiredSecureElement)
        }
        val dedicated = detect(mapOf(common to "00000001,1".encodeToByteArray()))
        assertEquals(true, dedicated.requiredConfigurationFilesPresent)
        assertNull(dedicated.requiredSecureElement)
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, dedicated.status)
        val unreadable = detect(mapOf(common to null))
        assertEquals(true, unreadable.requiredConfigurationFilesPresent)
        assertEquals(OsaifuKeitaiStatus.UNKNOWN, unreadable.status)
    }

    @Test
    fun pixelSupportStatusBeforeAndAfterOmapi() = runBlocking {
        suspend fun statuses(sku: String) =
            fakeAndroid(
                    buildInfo("Google", "Pixel", sku),
                    felicaConfiguration = "00000011,eSE1\n00000014,content://provider",
                    states =
                        flowOf(
                            OmapiInfo.Loading,
                            OmapiInfo.Available(listOf(SecureElementReader("eSE1", null))),
                        ),
                )
                .detectDevice()
                .toList()
                .map { it.osaifuKeitai.status }
        assertEquals(List(2) { OsaifuKeitaiStatus.BLOCKED_MODEL_CODE }, statuses("GP4BC"))
        for (code in listOf("G1TL8", "G5MWM", "GKXK3", "GM7CV", "GPTD4", "GST61")) assertEquals(
            listOf(OsaifuKeitaiStatus.CHECKING, OsaifuKeitaiStatus.SUPPORTED),
            statuses(code),
        )
        for (code in listOf("G07CG", "G4D5D", "GNK3C", "GZT2M")) assertEquals(
            listOf(OsaifuKeitaiStatus.CHECKING, OsaifuKeitaiStatus.SUPPORTED_IN_JAPAN),
            statuses(code),
        )
    }

    @Test
    fun requiredReaderStatusForBlockedPixel() = runBlocking {
        val (pending, confirmed) =
            fakeAndroid(
                    buildInfo("Google", "Pixel 7 Pro", "GP4BC"),
                    felicaConfiguration = "00000011,eSE1\n00000014,content://provider",
                    states =
                        flowOf(
                            OmapiInfo.Loading,
                            OmapiInfo.Available(listOf(SecureElementReader("eSE1", null))),
                        ),
                )
                .detectDevice()
                .toList()
                .map { it.osaifuKeitai }
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, pending.status)
        assertNull(pending.requiredSecureElementPresent)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, confirmed.status)
        assertEquals(true, confirmed.requiredSecureElementPresent)
    }

    @Test
    fun requiredReaderStatusBySlot() = runBlocking {
        val onlyFirst = OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))
        suspend fun detect(value: String, omapi: OmapiInfo = onlyFirst) =
            fakeAndroid(felicaConfiguration = "00000011," + value, states = flowOf(omapi))
                .detectDevice()
                .single()
        val mismatch = detect("eSE2")
        assertEquals(true, mismatch.secureElements.present)
        assertEquals(false, mismatch.osaifuKeitai.requiredSecureElementPresent)
        assertEquals(true, detect("eSE").osaifuKeitai.requiredSecureElementPresent)
        assertNull(detect("eSE1", OmapiInfo.Unavailable).osaifuKeitai.requiredSecureElementPresent)
        assertNull(detect("SIM1").osaifuKeitai.requiredSecureElementPresent)
    }
}
