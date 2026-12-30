package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.AndroidDeviceInfo
import com.kormax.felicatool.device.android.NfcAdapterInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import com.kormax.felicatool.device.controller.NxpController
import com.kormax.felicatool.device.controller.SamsungController
import com.kormax.felicatool.device.controller.StController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceInfoTest {
    private val noSecureElement = mapOf(SAMSUNG_SECURE_ELEMENT to "0")
    private val none = emptyList<String>()

    private fun states(
        result: OmapiInfo,
        firmware: String? = "st54j_fw.bin",
        properties: Map<String, String> = emptyMap(),
        felicaConfiguration: String? = null,
    ) = runBlocking {
        fakeAndroid(
                buildInfo("Samsung"),
                properties,
                firmware?.let { listOf(nfcConfiguration(it)) }.orEmpty(),
                felicaConfiguration = felicaConfiguration,
                states = flowOf(OmapiInfo.Loading, result),
            )
            .detectDevice()
            .toList()
    }

    @Test
    fun st54kDetectionFromEmbeddedAtrOnly() {
        val atr = "c7008131fe008065d0023f1524b0".hexToByteArray()
        val sim = SecureElementReader("SIM1", atr)
        val ese = SecureElementReader("eSE2", atr)
        val (pending, resolved) = states(OmapiInfo.Available(listOf(sim, ese)))
        assertFalse(pending.isComplete)
        assertFalse(pending.nfcController.isComplete)
        assertFalse(pending.secureElements.isComplete)
        val simOnly = states(OmapiInfo.Available(listOf(sim))).last()
        assertEquals(listOf("ST54J", "ST54K"), simOnly.nfcController.models)
        assertTrue(simOnly.isComplete)
        assertTrue(simOnly.secureElements.instances.isEmpty())
        assertEquals(listOf("ST54K"), resolved.nfcController.models)
        assertEquals(listOf("ST54K"), resolved.secureElements.instances.single().models)
        assertEquals("eSE2", resolved.secureElements.instances.single().name)
        assertSame(atr, resolved.secureElements.instances.single().atr)
        assertEquals(
            SecureElementVendor.THALES,
            resolved.secureElements.instances.single().softwareVendor,
        )
        assertSame(pending.nfcService, resolved.nfcService)
        assertTrue(resolved.isComplete)
        assertTrue(pending.secureElements.instances.isEmpty())
        assertEquals(listOf("ST54J", "ST54K"), pending.nfcController.models)
    }

    @Test
    fun declaredEseWithUnavailableOmapi() {
        val result = states(OmapiInfo.Unavailable).last()
        assertTrue(result.isComplete)
        assertEquals(true, result.secureElements.present)
        assertTrue(result.secureElements.instances.isEmpty())
    }

    @Test
    fun controllerDetectionWithoutOmapiDependency() {
        val known = states(OmapiInfo.Unavailable, "st21nfc_fw.bin")
        val unknown = states(OmapiInfo.Unavailable, null)
        val ambiguous =
            states(OmapiInfo.Unavailable, null, mapOf(SAMSUNG_FIRMWARE to "N01.10.68.01"))
        for (pending in listOf(known.first(), unknown.first(), ambiguous.first())) {
            assertTrue(pending.nfcController.isComplete)
            assertFalse(pending.secureElements.isComplete)
            assertFalse(pending.isComplete)
        }
    }

    @Test
    fun ambiguousSt54ModelWithoutAtr() {
        val (pending, finished) = states(OmapiInfo.Unavailable)
        assertFalse(pending.nfcController.isComplete)
        assertTrue(finished.nfcController.isComplete)
        assertTrue(finished.secureElements.isComplete)
        assertTrue(finished.isComplete)
        assertEquals(listOf("ST54J", "ST54K"), finished.nfcController.models)
        assertTrue(
            deviceInfo(
                    configurations = listOf(nfcConfiguration("st54j_fw.bin")),
                    secureElementAccessible = false,
                )
                .isComplete,
        )
    }

    @Test
    fun systemPropertiesByPhoneManufacturer() {
        val properties =
            mapOf(
                "persist.sys.nfc.chip_name" to "ST54K",
                SAMSUNG_FIRMWARE to "N02.20.A1.14",
                SAMSUNG_SECURE_ELEMENT to "1",
                SAMSUNG_SECURE_ELEMENT_SOFTWARE to "JCOP7.0U",
            )
        fun identify(phone: String) =
            deviceInfo(
                phone,
                properties,
                secureElementAccessible = false,
                felicaConfiguration = "00000011,eSE1",
            )

        val samsung = identify("samsung")
        val onePlus = identify("OnePlus")
        val generic = identify("Sony")

        assertEquals(listOf("SN300"), samsung.nfcController.models)
        assertTrue(samsung.secureElements.instances.isEmpty())
        assertEquals(OsaifuKeitaiStatus.UNKNOWN, samsung.osaifuKeitai.status)
        assertEquals(listOf("ST54K"), onePlus.nfcController.models)
        assertNull(onePlus.nfcController.firmwareVersion)
        assertTrue(onePlus.secureElements.instances.isEmpty())
        assertNull(generic.nfcController.manufacturer)
        assertNull(generic.secureElements.present)
    }

    @Test
    fun stControllerWithMultipleFirmwareFiles() {
        assertEquals(
            listOf("ST21NFC"),
            st("/st21nfc_fw.bin", "/st21nfc_fw_jp.bin").nfcController.models,
        )
        assertEquals(none, st("st54l_fw.bin", null).nfcController.models)
        assertEquals(none, st("st54l_fw.bin", "st21nfc_fw.bin").nfcController.models)
        assertEquals(none, deviceInfo().nfcController.models)
    }

    @Test
    fun controllerPropertyPrecedence() {
        val stated =
            deviceInfo(
                "OnePlus",
                mapOf("persist.sys.nfc.chip_name" to "SN220T"),
                listOf(nfcConfiguration("st54l_fw.bin")),
            )
        val partNumber =
            deviceInfo("Nothing", mapOf("persist.nfc_cfg.mode_name" to "ST54K1ATEFL9CQJ9"))

        assertEquals(listOf("SN220T"), stated.nfcController.models)
        assertEquals(NxpController, stated.nfcController.manufacturer)
        assertEquals(listOf("ST54K"), partNumber.nfcController.models)
        assertEquals(StController, partNumber.nfcController.manufacturer)
    }

    @Test
    fun manufacturerFromControllerProperty() {
        val manufacturers =
            mapOf(
                "THN31" to null,
                "SN220T" to NxpController,
                "S3NSEN6" to SamsungController,
                "ST54L" to StController,
            )

        for ((name, manufacturer) in manufacturers) {
            val device = deviceInfo("OPPO", mapOf("persist.sys.nfc.chip_name" to name))
            assertEquals(name, manufacturer, device.nfcController.manufacturer)
        }
        assertNull(deviceInfo().nfcController.manufacturer)
    }

    @Test
    fun manufacturerFromFirmwareWithoutConfiguration() {
        val nxp = samsung("N02.20.A1.14")

        assertEquals(NxpController, nxp.nfcController.manufacturer)
        assertEquals(listOf("SN300"), nxp.nfcController.models)
        assertEquals("N02.20.A1.14", nxp.nfcController.firmwareVersion)
    }

    @Test
    fun st54kFromSamsungFirmwareIdAndAtr() {
        val reader = SecureElementReader("eSE1", "c7008131fe008065d0023f1524b0".hexToByteArray())
        val (pending, finished) =
            states(
                OmapiInfo.Available(listOf(reader)),
                firmware = null,
                properties = mapOf(SAMSUNG_FIRMWARE to "T05.02.05.06"),
            )
        assertFalse(pending.nfcController.isComplete)
        assertEquals(listOf("ST54J", "ST54K"), pending.nfcController.models)
        assertTrue(finished.isComplete)
        assertEquals(listOf("ST54K"), finished.nfcController.models)
        assertEquals("T05.02.05.06", finished.nfcController.firmwareVersion)
        assertEquals(listOf("ST54K"), finished.secureElements.instances.single().models)
    }

    @Test
    fun nxpModelsByFirmwareVersion() {
        val nxp = listOf(nfcConfiguration(null, "libnfc-nxp.conf"))
        val controllers =
            mapOf(
                "N02.20.A1.14" to listOf("SN300"),
                "N01.10.68.01" to listOf("SN100", "SN110"),
                "NXP 1.10.56" to listOf("SN100", "SN110"),
                "NXP 12.21.25" to listOf("PN557"),
                "N01.01.32.15" to listOf("SN220", "PN560"),
                "N03.30.01.01" to none,
            )

        for ((version, models) in controllers) {
            assertEquals(
                version,
                models,
                samsung(version, nxp, noSecureElement).nfcController.models,
            )
        }
        assertEquals(listOf("SN220", "PN560"), samsung("N01.01.32.16", nxp).nfcController.models)
        assertEquals(
            none,
            samsung("N02.20.A1.14", listOf(nfcConfiguration(null))).nfcController.models,
        )
    }

    @Test
    fun sn220tWithMatchingAndMismatchedFirmwareIds() {
        val files = listOf(nfcConfiguration("libsn220t_fw.so", "libnfc-nxp.conf"))
        val compatible = samsung("N01.01.32.15", files)
        assertEquals(listOf("SN220T"), compatible.nfcController.models)
        assertEquals(listOf("SN220T"), compatible.secureElements.instances.single().models)
        assertEquals(listOf("SN300"), samsung("N02.20.A1.14", files).nfcController.models)

        val unrelated = listOf(nfcConfiguration("libsn2200_fw.so", "libnfc-nxp.conf"))
        assertEquals(
            listOf("SN220", "PN560"),
            samsung("N01.01.32.15", unrelated).nfcController.models,
        )
    }

    @Test
    fun nxpVariantsFromFirmwareIdsAndFileNames() {
        for ((version, name) in
            listOf(
                "NXP 1.1.32" to "sn220u",
                "N01.10.68.01" to "sn100u",
                "N02.20.A1.14" to "sn300t",
            )) {
            val files = listOf(nfcConfiguration("lib${name}_fw.so", "libnfc-nxp.conf"))
            val result = samsung(version, files)
            assertEquals(listOf(name.uppercase()), result.nfcController.models)
            assertEquals(
                result.nfcController.models,
                result.secureElements.instances.single().models,
            )
        }
        val generic = nfcConfiguration("libsn220_fw.so", "libnfc-nxp.conf")
        val t = nfcConfiguration("libsn220t_fw.so", "libnfc-nxp-t.conf")
        val u = nfcConfiguration("libsn220u_fw.so", "libnfc-nxp-u.conf")
        assertEquals(
            listOf("SN220T"),
            samsung("N01.01.32.15", listOf(t, generic)).nfcController.models,
        )
        assertEquals(listOf("SN220"), samsung("N01.01.32.15", listOf(u, t)).nfcController.models)
    }

    @Test
    fun st54kFromAtr() {
        fun models(atr: String?) = st("/st54j_fw.bin", atr = atr).nfcController.models

        assertEquals(listOf("ST54J", "ST54K"), models(null))
        assertEquals(listOf("ST54K"), models("c7008131fe008065d0023f1524b0"))
        assertEquals(listOf("ST54J", "ST54K"), models("c8008131fe008066d0026a15e0012c"))
        assertEquals(
            listOf("ST54J", "ST54K"),
            samsung(null, listOf(nfcConfiguration("/st54j_fw.bin")), noSecureElement)
                .nfcController
                .models,
        )
    }

    @Test
    fun st21nfclFromHardwareId() {
        val st = listOf(nfcConfiguration("st54l_conf.txt"))
        val unstated = deviceInfo(configurations = st, secureElementAccessible = false)
        val newerHardware =
            samsung("T07.02.05.06", st, secureElementAccessible = false).nfcController.models

        assertEquals(
            unstated.nfcController.models,
            samsung(null, st, noSecureElement).nfcController.models,
        )
        assertEquals(
            unstated.nfcController.models,
            deviceInfo(configurations = st).nfcController.models,
        )
        assertEquals(listOf("ST54L", "ST21NFCL"), unstated.nfcController.models)
        assertNull(unstated.secureElements.present)
        assertEquals(listOf("ST21NFCL"), newerHardware)
    }

    @Test
    fun integratedSt54kSecureElement() {
        val device = st("st54j_fw.bin", atr = "c7008131fe008065d0023f1524b0")

        assertEquals(true, device.secureElements.present)
        assertEquals(
            SecureElementVendor.ST,
            device.secureElements.instances.single().hardwareVendor,
        )
        assertEquals(listOf("ST54K"), device.secureElements.instances.single().models)
        assertEquals("Thales", device.secureElements.instances.single().softwareVendor?.label)
    }

    @Test
    fun unknownHardwareForSeparateSecureElement() {
        val controllers =
            mapOf(
                "sec_s3nsen6_firmware.bin" to "libnfc-sec-vendor.conf",
                "libpn557_fw.so" to "libnfc-nxp.conf",
                "st21nfc_fw.bin" to "libnfc-hal-st.conf",
            )

        for ((firmwareFile, name) in controllers) {
            val device =
                deviceInfo(
                    "samsung",
                    mapOf(SAMSUNG_SECURE_ELEMENT_SOFTWARE to "UT8.2U"),
                    listOf(nfcConfiguration(firmwareFile, name)),
                )
            assertNull(firmwareFile, device.secureElements.instances.single().hardwareVendor)
            assertEquals(firmwareFile, none, device.secureElements.instances.single().models)
            assertEquals(
                firmwareFile,
                "Thales",
                device.secureElements.instances.single().softwareVendor?.label,
            )
        }
    }

    @Test
    fun secureElementVendorFromSoftwareVersion() {
        fun device(software: String?) =
            deviceInfo(
                "samsung",
                listOfNotNull(software?.let { SAMSUNG_SECURE_ELEMENT_SOFTWARE to it }).toMap(),
                listOf(nfcConfiguration("st21nfc_fw.bin")),
            )

        assertEquals(
            "NXP",
            device("JCOP7.0U_00433953").secureElements.instances.single().softwareVendor?.label,
        )
        assertEquals(
            "JCOP7.0U",
            device("JCOP7.0U_00433953").secureElements.instances.single().softwareVersion,
        )
        assertEquals(
            SecureElementVendor.NXP,
            device("JCOP7.0U").secureElements.instances.single().hardwareVendor,
        )
        assertEquals(none, device("JCOP7.0U").secureElements.instances.single().models)
        assertEquals(
            "Thales",
            device("UT8.2U").secureElements.instances.single().softwareVendor?.label,
        )
        assertNull(device("UT8.2U").secureElements.instances.single().hardwareVendor)
        assertNull(device(null).secureElements.instances.single().softwareVendor)
        assertNull(device(null).secureElements.instances.single().hardwareVendor)
    }

    @Test
    fun nxpSecureElementWithStController() {
        val device =
            deviceInfo(
                "samsung",
                mapOf(SAMSUNG_SECURE_ELEMENT_SOFTWARE to "JCOP7.0U_00433953"),
                listOf(nfcConfiguration("st54l_fw.bin")),
            )

        assertEquals(StController, device.nfcController.manufacturer)
        assertEquals(listOf("ST54L", "ST21NFCL"), device.nfcController.models)
        assertEquals(
            SecureElementVendor.NXP,
            device.secureElements.instances.single().hardwareVendor,
        )
        assertEquals(none, device.secureElements.instances.single().models)
    }

    @Test
    fun jcopPropertyWithoutSecureElement() {
        val properties = noSecureElement + (SAMSUNG_SECURE_ELEMENT_SOFTWARE to "JCOP7.0U")
        val device = samsung(null, properties = properties)

        assertEquals(false, device.secureElements.present)
        assertTrue(device.secureElements.instances.isEmpty())
    }

    @Test
    fun samsungEseDisabledWithSt54Firmware() {
        val device = samsung(null, listOf(nfcConfiguration("st54l_fw.bin")), noSecureElement)

        assertEquals(false, device.secureElements.present)
        assertTrue(device.secureElements.instances.isEmpty())
    }

    @Test
    fun osaifuKeitaiStatusWithRequiredReader() {
        val configuration = "00000001,100008\n00000011,eSE1\n"

        assertEquals(
            OsaifuKeitaiStatus.SUPPORTED,
            deviceInfo(felicaConfiguration = configuration).osaifuKeitai.status,
        )
        assertEquals(
            OsaifuKeitaiStatus.NO_SECURE_ELEMENT,
            deviceInfo(secureElementAccessible = false, felicaConfiguration = configuration)
                .osaifuKeitai
                .status,
        )
        assertEquals(
            OsaifuKeitaiStatus.NO_FELICA_CONFIGURATION,
            deviceInfo().osaifuKeitai.status,
        )
    }

    @Test
    fun sn300FromFirmwareIdWithUnknownFileName() {
        val config = listOf(nfcConfiguration("libfoo_fw.so", "libnfc-nxp.conf"))
        assertEquals(none, deviceInfo(configurations = config).nfcController.models)
        assertEquals(listOf("SN300"), samsung("N02.20.A1.14", config).nfcController.models)
    }

    @Test
    fun unknownControllerModelWithNxpConfiguration() {
        val device =
            deviceInfo(
                "OPPO",
                mapOf("persist.sys.nfc.chip_name" to "THN31"),
                listOf(nfcConfiguration("libsn300_fw.so", "libnfc-nxp.conf")),
            )
        assertNull(device.nfcController.manufacturer)
        assertEquals(listOf("THN31"), device.nfcController.models)
    }

    @Test
    fun requiredEse2WithOnlyEse1Available() {
        val (pending, resolved) =
            states(
                OmapiInfo.Available(listOf(SecureElementReader("eSE1", null))),
                felicaConfiguration = "00000011,eSE2",
            )
        assertEquals(OsaifuKeitaiStatus.CHECKING, pending.osaifuKeitai.status)
        assertEquals(OsaifuKeitaiStatus.NO_SECURE_ELEMENT, resolved.osaifuKeitai.status)
    }

    @Test
    fun multipleReadersWithoutHalMapping() {
        val first = SecureElementReader("eSE1", "c7008131fe008065d0023f1524b0".hexToByteArray())
        val second = SecureElementReader("eSE2", null)
        val device = states(OmapiInfo.Available(listOf(first, second))).last()
        val elements = device.secureElements.instances
        assertEquals(listOf("eSE1", "eSE2"), elements.map { it.name })
        assertTrue(elements.all { it.hardwareVendor == null && it.models.isEmpty() })
        assertEquals(SecureElementVendor.THALES, elements.first().softwareVendor)
        assertNull(elements.last().softwareVendor)
        assertEquals(listOf("ST54J", "ST54K"), device.nfcController.models)
    }

    @Test
    fun pixel9aSt54lFromPrimarySpiNode() = runBlocking {
        val android =
            fakeAndroid(
                buildInfo("Google", model = "Pixel 9a", sku = "GTF7P"),
                configurations =
                    listOf(
                        nfcConfiguration("/st54l_fw_jp.bin", "libnfc-hal-st-G3Y12.conf"),
                        nfcConfiguration("/st54l_fw.bin"),
                    ),
                felicaConfiguration =
                    "00000011,eSE1\n00000014,content://com.google.android.pixelnfc.provider.DeviceInfoContentProvider/isJapanSku",
                states = flowOf(OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))),
                extraFiles =
                    mapOf(
                        "/vendor/etc/libse-gto-hal.conf" to
                            "#Gemalto SPI devnode\nGTO_DEV=/dev/st54spi;\n".encodeToByteArray(),
                    ),
            )
        val device = android.detectDevice().toList().single()
        assertEquals("GTF7P", device.modelCode)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, device.osaifuKeitai.status)
        assertEquals(listOf("ST54L"), device.nfcController.models)
        assertEquals(
            SecureElementVendor.ST,
            device.secureElements.instances.single().hardwareVendor,
        )
        assertEquals("/dev/st54spi", device.secureElements.instances.single().deviceNode)
        assertTrue(device.isComplete)
    }

    @Test
    fun invalidAndCommentedOutDeviceNodes() = runBlocking {
        val files =
            mapOf(
                "/vendor/etc/libse-gto-hal.conf" to "GTO_DEV=unknown;".encodeToByteArray(),
                "/vendor/etc/libse-gto-hal2.conf" to "#GTO_DEV=/dev/st33spi;".encodeToByteArray(),
            )
        val android =
            fakeAndroid(
                buildInfo("Google", "Pixel 7 Pro"),
                extraFiles = files,
                states =
                    flowOf(
                        OmapiInfo.Available(
                            listOf(
                                SecureElementReader("eSE1", null),
                                SecureElementReader("eSE2", null),
                            ),
                        ),
                    ),
            )
        val elements = android.detectDevice().toList().single().secureElements.instances
        assertEquals(2, elements.size)
        assertTrue(elements.all { it.deviceNode == null })
    }

    @Test
    fun pixel9aWithoutPrimarySt54SpiMapping() = runBlocking {
        val primary = "/vendor/etc/libse-gto-hal.conf"
        val secondary = "/vendor/etc/libse-gto-hal2.conf"
        val st54 = "GTO_DEV=/dev/st54spi;".encodeToByteArray()
        val st33 = "GTO_DEV=/dev/st33spi;".encodeToByteArray()
        for (files in
            listOf(
                emptyMap(),
                mapOf(primary to null),
                mapOf(secondary to st54),
                mapOf(primary to st33, secondary to st54),
                mapOf(primary to "#GTO_DEV=/dev/st54spi;".encodeToByteArray()),
                mapOf(
                    primary to "GTO_DEV=/dev/st54spi;\nGTO_DEV=/dev/st33spi;".encodeToByteArray(),
                ),
            )) {
            val device =
                fakeAndroid(
                        buildInfo("Google", model = "Pixel 9a"),
                        configurations = listOf(nfcConfiguration("st54l_fw.bin")),
                        extraFiles = files,
                        states =
                            flowOf(OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))),
                    )
                    .detectDevice()
                    .toList()
                    .single()
            assertEquals(listOf("ST54L", "ST21NFCL"), device.nfcController.models)
            assertTrue(device.secureElements.instances.none { "ST54L" in it.models })
        }
    }

    private suspend fun pixel7Pro(vararg readers: SecureElementReader) =
        fakeAndroid(
                buildInfo("Google", model = "Pixel 7 Pro"),
                configurations = listOf(nfcConfiguration("st54j_fw.bin")),
                extraFiles =
                    mapOf(
                        "/vendor/etc/libse-gto-hal.conf" to
                            "GTO_DEV=/dev/st54spi;\nGTO_DEBUG=enable;".encodeToByteArray(),
                        "/vendor/etc/libse-gto-hal2.conf" to
                            "GTO_DEV=/dev/st33spi;".encodeToByteArray(),
                    ),
                felicaConfiguration = "00000011,eSE1",
                states = flowOf(OmapiInfo.Loading, OmapiInfo.Available(readers.toList())),
            )
            .detectDevice()
            .toList()

    @Test
    fun pixel7ProSt54kFromEse1Atr() = runBlocking {
        val reader = SecureElementReader("eSE1", "c7008131fe008065d0023f1524b0".hexToByteArray())
        val secondary = SecureElementReader("eSE2", null)
        for (readers in
            listOf(listOf(reader), listOf(secondary, reader), listOf(reader, secondary))) {
            val states = pixel7Pro(*readers.toTypedArray())
            assertEquals(listOf("ST54J", "ST54K"), states.first().nfcController.models)
            val device = states.last()
            val elements = device.secureElements.instances
            assertTrue(states.first().secureElements.instances.all { it.readerPresent == null })
            assertEquals(listOf("ST54K"), device.nfcController.models)
            val first = elements.single { it.name == "eSE1" }
            assertEquals(listOf("ST54K"), first.models)
            assertEquals("/dev/st54spi", first.deviceNode)
            assertEquals(SecureElementVendor.ST, first.hardwareVendor)
            assertEquals(SecureElementVendor.THALES, first.softwareVendor)
            assertSame(reader.atr, first.atr)
            assertEquals(
                readers.map { it.name },
                elements.filter { it.readerPresent == true }.map { it.name },
            )
            assertEquals(2, elements.size)
            assertEquals(readers.size == 2, elements.single { it.name == "eSE2" }.readerPresent)
            if (readers.size == 2) {
                val second = elements.single { it.name == "eSE2" }
                assertEquals(listOf("ST33"), second.models)
                assertEquals("/dev/st33spi", second.deviceNode)
                assertEquals(SecureElementVendor.ST, second.hardwareVendor)
                assertNull(second.softwareVendor)
                assertNull(second.atr)
            }
            assertTrue(device.isComplete)
        }
    }

    @Test
    fun pixel7ProIgnoresSt33AtrForSt54Detection() = runBlocking {
        val primary = SecureElementReader("eSE1", null)
        val secondary = SecureElementReader("eSE2", "c7008131fe008065d0023f1524b0".hexToByteArray())
        val device = pixel7Pro(secondary, primary).last()
        assertEquals(listOf("ST54J", "ST54K"), device.nfcController.models)
        assertNull(device.secureElements.instances.single { it.name == "eSE1" }.softwareVendor)
        val missing = pixel7Pro(secondary).last()
        val second = missing.secureElements.instances.single { it.readerPresent == true }
        assertEquals("eSE2", second.name)
        assertEquals(listOf("ST33"), second.models)
        assertEquals(SecureElementVendor.THALES, second.softwareVendor)
        assertEquals(listOf("ST54J", "ST54K"), missing.nfcController.models)
        assertEquals(OsaifuKeitaiStatus.NO_SECURE_ELEMENT, missing.osaifuKeitai.status)
    }

    @Test
    fun nothingPhoneWithSt54OnEse2() = runBlocking {
        val first = SecureElementReader("eSE1", null)
        val second = SecureElementReader("eSE2", "c7008131fe008065d0023f1524b0".hexToByteArray())
        val files =
            mapOf(
                "/vendor/etc/libse-gto-hal.conf" to "GTO_DEV=/dev/st33spi;".encodeToByteArray(),
                "/vendor/etc/libse-gto-hal2.conf" to "GTO_DEV=/dev/st54spi;".encodeToByteArray(),
            )
        suspend fun detect(firmware: String) =
            fakeAndroid(
                    buildInfo("Nothing"),
                    configurations = listOf(nfcConfiguration(firmware)),
                    states = flowOf(OmapiInfo.Available(listOf(first, second))),
                    extraFiles = files,
                    felicaConfiguration = "00000011,eSE2",
                )
                .detectDevice()
                .toList()
                .single()

        val device = detect("st54j_fw.bin")
        assertEquals(listOf("ST54K"), device.nfcController.models)
        assertEquals(listOf("ST33"), device.secureElements.instances[0].models)
        assertEquals(listOf("ST54K"), device.secureElements.instances[1].models)
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, device.osaifuKeitai.status)
        assertEquals(listOf("ST54L"), detect("st54l_fw.bin").nfcController.models)
    }

    @Test
    fun st54HalConfigurationWithoutOmapiReaders() = runBlocking {
        for (declared in listOf(false, true)) {
            val device =
                fakeAndroid(
                        buildInfo("Nothing"),
                        configurations = listOf(nfcConfiguration("st54l_fw.bin")),
                        eseDeclared = declared,
                        extraFiles =
                            mapOf(
                                "/vendor/etc/libse-gto-hal.conf" to
                                    "GTO_DEV=/dev/st54spi;".encodeToByteArray(),
                            ),
                    )
                    .detectDevice()
                    .toList()
                    .single()
            assertEquals(if (declared) true else null, device.secureElements.present)
            if (declared) {
                val configured = device.secureElements.instances.single()
                assertNull(configured.readerPresent)
                assertNull(configured.hardwareVendor)
                assertEquals("/dev/st54spi", configured.deviceNode)
            } else assertTrue(device.secureElements.instances.isEmpty())
            assertEquals(listOf("ST54L", "ST21NFCL"), device.nfcController.models)
            assertTrue(device.isComplete)
        }
    }

    @Test
    fun samsungOsVersionWithMultipleReaders() {
        val readers =
            listOf(
                SecureElementReader("eSE1", null),
                SecureElementReader("eSE2", "c8008131fe008066d0026a15e0012c".hexToByteArray()),
            )
        val device =
            states(
                    OmapiInfo.Available(readers),
                    null,
                    mapOf(SAMSUNG_SECURE_ELEMENT_SOFTWARE to "JCOP7.0U"),
                )
                .last()
        val elements = device.secureElements.instances
        assertTrue(elements.all { it.softwareVersion == null && it.hardwareVendor == null })
        assertNull(elements.first().softwareVendor)
        assertEquals(SecureElementVendor.THALES, elements.last().softwareVendor)
    }

    private fun st(vararg firmwareFiles: String?, atr: String? = null) =
        deviceInfo(configurations = firmwareFiles.map { nfcConfiguration(it) }, atr = atr)

    private fun samsung(
        firmwareVersion: String?,
        configurations: List<NfcControllerConfiguration> = emptyList(),
        properties: Map<String, String> = emptyMap(),
        secureElementAccessible: Boolean = properties.isEmpty(),
    ) =
        deviceInfo(
            "samsung",
            properties + listOfNotNull(firmwareVersion?.let { SAMSUNG_FIRMWARE to it }),
            configurations,
            secureElementAccessible,
        )

    @Test
    fun firmwareDetectionAfterAndroidLookupFailures() = runBlocking {
        val source =
            fakeAndroid(
                configurations = listOf(nfcConfiguration("st21nfc_fw.bin")),
                felicaConfiguration = "00000011,eSE1",
            )
        val failing =
            object : AndroidDeviceInfo by source {
                override val nfcAdapter: NfcAdapterInfo
                    get() = error("adapter unavailable")

                override suspend fun readProperties(
                    names: Collection<String>,
                ): Map<String, String> = error("getprop unavailable")

                override fun hasFeature(name: String): Boolean =
                    error("package manager unavailable")
            }
        val result = failing.detectDevice().toList().single()
        assertEquals(NfcAdapterInfo.Unknown, result.nfcAdapter)
        assertTrue(result.isComplete)
        assertEquals(listOf("ST21NFC"), result.nfcController.models)
        assertEquals(OsaifuKeitaiStatus.UNKNOWN, result.osaifuKeitai.status)
    }

    @Test(expected = CancellationException::class)
    fun cancellationDuringPropertyLookup() = runBlocking {
        val cancelled =
            object : AndroidDeviceInfo by fakeAndroid() {
                override suspend fun readProperties(
                    names: Collection<String>,
                ): Map<String, String> = throw CancellationException()
            }
        cancelled.detectDevice().toList()
        Unit
    }

    @Test
    fun omapiDisconnectionDuringSt54Detection() = runBlocking {
        val source = fakeAndroid(configurations = listOf(nfcConfiguration("st54j_fw.bin")))
        val failing =
            object : AndroidDeviceInfo by source {
                override val omapi: Flow<OmapiInfo> = flow {
                    emit(OmapiInfo.Loading)
                    error("service disconnected")
                }
            }
        val (loading, finished) = failing.detectDevice().toList()
        assertFalse(loading.isComplete)
        assertTrue(finished.isComplete)
        assertEquals(true, finished.secureElements.present)
        assertFalse(finished.secureElements.readersAvailable)
        assertEquals(listOf("ST54J", "ST54K"), finished.nfcController.models)
    }
}
