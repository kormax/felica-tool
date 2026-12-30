package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureElementHalTest {
    private val primary = "/vendor/etc/libse-gto-hal.conf"
    private val secondary = "/vendor/etc/libse-gto-hal2.conf"
    private val nxp = "/vendor/etc/libese-nxp.conf"
    private val st54 = "GTO_DEV=/dev/st54spi;".encodeToByteArray()
    private val st33 = "GTO_DEV=/dev/st33spi;".encodeToByteArray()
    private val first = SecureElementReader("eSE1", null)
    private val second =
        SecureElementReader("eSE2", "c7008131fe008065d0023f1524b0".hexToByteArray())
    private val spi =
        """
        # NXP embedded terminal
        NXP_ESE_DEV_NODE="/dev/p61" # SPI
        NXP_SPI_SE_TERMINAL_NUM = "eSE1"
        NXP_VISO_SE_TERMINAL_NUM = "eSE2"
        NXP_OS_VERSION="JCOP5.2"
        """
            .trimIndent()

    private suspend fun samsung(
        files: Map<String, ByteArray>,
        vararg readers: SecureElementReader,
    ) =
        fakeAndroid(
                buildInfo("Samsung"),
                properties = mapOf(SAMSUNG_FIRMWARE to "N02.20.A1.14"),
                extraFiles = files,
                states = flowOf(OmapiInfo.Available(readers.toList())),
            )
            .detectDevice()
            .single()
            .secureElements

    @Test
    fun sn300AndSt33WithSeparateHalConfigurations() = runBlocking {
        val files = mapOf(nxp to spi.encodeToByteArray(), secondary to st33)
        val info = samsung(files, second, first)
        assertEquals(2, info.instances.size)
        assertEquals(
            secondary,
            info.instances.single { it.name == "eSE2" }.configurations.single().path,
        )
        val embedded = info.instances.single { it.name == "eSE1" }
        assertEquals("/dev/p61", embedded.deviceNode)
        assertEquals(true, embedded.readerPresent)
        assertEquals(nxp, embedded.configurations.single().path)
        assertEquals(spi, embedded.configurations.single().content.decodeToString())
        assertEquals(listOf("SN300"), embedded.models)
        assertNull(embedded.softwareVersion)
        assertEquals(listOf("ST33"), info.instances.single { it.name == "eSE2" }.models)
        val reversed =
            samsung(mapOf(nxp to spi.replace("eSE1", "eSE2").encodeToByteArray()), second)
        assertEquals("/dev/p61", reversed.instances.single().deviceNode)
        assertEquals(listOf("SN300"), reversed.instances.single().models)
    }

    @Test
    fun invalidNxpSpiConfigurations() = runBlocking {
        for (invalid in
            listOf(
                spi.replace("NXP_SPI_SE_TERMINAL_NUM", "#disabled"),
                spi.replace("eSE1", "SIM1"),
                spi.replace("/dev/p61", "unknown"),
                spi + "\nNXP_SPI_SE_TERMINAL_NUM=eSE2",
            )) {
            val info = samsung(mapOf(nxp to invalid.encodeToByteArray()), first)
            assertTrue(info.instances.single().configurations.isEmpty())
            assertNull(info.instances.single().deviceNode)
        }
    }

    @Test
    fun multipleHalConfigurationsForOneReader() = runBlocking {
        val info = samsung(mapOf(nxp to spi.encodeToByteArray(), primary to st54), first)
        val element = info.instances.single()
        assertEquals(setOf(nxp, primary), element.configurations.map { it.path }.toSet())
        assertEquals(true, element.readerPresent)
        assertNull(element.deviceNode)
        assertNull(element.hardwareVendor)
        assertTrue(element.models.isEmpty())
    }

    @Test
    fun unknownHardwareForGenericThalesNode() = runBlocking {
        val element =
            samsung(mapOf(primary to "GTO_DEV=/dev/p3;".encodeToByteArray()), first)
                .instances
                .single()
        assertEquals("/dev/p3", element.deviceNode)
        assertNull(element.hardwareVendor)
        assertTrue(element.models.isEmpty())
    }

    @Test
    fun primarySpiNodeWithOnlySecondaryReader() = runBlocking {
        val device =
            fakeAndroid(
                    configurations = listOf(nfcConfiguration("st54j_fw.bin")),
                    extraFiles = mapOf(primary to st54, secondary to null),
                    states = flowOf(OmapiInfo.Available(listOf(second))),
                )
                .detectDevice()
                .single()
        assertEquals(listOf("ST54J", "ST54K"), device.nfcController.models)
        val configured = device.secureElements.instances.single { it.name == "eSE1" }
        assertEquals(false, configured.readerPresent)
        assertEquals(primary, configured.configurations.single().path)
        assertEquals("/dev/st54spi", configured.deviceNode)
        assertNull(configured.hardwareVendor)
        val visible = device.secureElements.instances.single { it.readerPresent == true }
        assertEquals("eSE2", visible.name)
        assertNull(visible.deviceNode)
        assertTrue(visible.models.isEmpty())
    }

    @Test
    fun st21nfclHardwareIdWithSt54SpiNode() = runBlocking {
        val results =
            fakeAndroid(
                    buildInfo("Samsung"),
                    properties = mapOf(SAMSUNG_FIRMWARE to "T07.02.05.06"),
                    configurations = listOf(nfcConfiguration("st54l_fw.bin")),
                    extraFiles = mapOf(primary to st54),
                    states = flowOf(OmapiInfo.Loading, OmapiInfo.Available(listOf(first))),
                )
                .detectDevice()
                .toList()
        assertEquals(2, results.size)
        for (device in results) {
            assertTrue(device.nfcController.isComplete)
            assertEquals(listOf("ST21NFCL"), device.nfcController.models)
        }
        assertEquals(listOf("ST54"), results.last().secureElements.instances.single().models)
    }

    @Test
    fun secureElementDetailsWithUnavailableOmapi() = runBlocking {
        val info =
            fakeAndroid(
                    buildInfo("Samsung"),
                    properties = mapOf(SAMSUNG_SECURE_ELEMENT_SOFTWARE to "JCOP7.2_123"),
                    extraFiles = mapOf(nxp to spi.encodeToByteArray()),
                )
                .detectDevice()
                .single()
                .secureElements
        assertFalse(info.readersAvailable)
        val configured = info.instances.single()
        assertNull(configured.readerPresent)
        assertNull(configured.hardwareVendor)
        assertEquals("JCOP7.2", info.reportedSoftwareVersion)
        assertEquals("/dev/p61", configured.deviceNode)
        assertEquals(spi, configured.configurations.single().content.decodeToString())
        val onePlus =
            fakeAndroid(
                    buildInfo("OnePlus"),
                    properties = mapOf("persist.sys.nfc.chip_name" to "SN220T"),
                )
                .detectDevice()
                .single()
                .secureElements
        assertTrue(onePlus.instances.isEmpty())
        assertEquals(
            IntegratedHardware(SecureElementVendor.NXP, listOf("SN220T")),
            onePlus.integratedHardware,
        )
        val absent =
            fakeAndroid(eseDeclared = false, extraFiles = mapOf(primary to st54))
                .detectDevice()
                .single()
        assertTrue(absent.secureElements.instances.isEmpty())
        assertNull(absent.secureElements.integratedHardware)
    }

    private suspend fun stDevice(
        files: Map<String, ByteArray>,
        vararg readers: SecureElementReader,
    ) =
        fakeAndroid(
                configurations = listOf(nfcConfiguration("st54j_fw.bin")),
                extraFiles = files,
                states = flowOf(OmapiInfo.Available(readers.toList())),
            )
            .detectDevice()
            .single()

    @Test
    fun st54kAtrWithGenericThalesNodes() = runBlocking {
        for (node in listOf("/dev/gto", "/dev/p3")) {
            val files = mapOf(primary to "GTO_DEV=$node;".encodeToByteArray())
            for (identifier in listOf("D0023F1524", "D0023F1546")) {
                val reader =
                    SecureElementReader(
                        "eSE1",
                        ("c7008131fe008065" + identifier + "b0").hexToByteArray(),
                    )
                val result = stDevice(files, reader)
                assertEquals(listOf("ST54K"), result.nfcController.models)
                val instance = result.secureElements.instances.single()
                assertEquals(node, instance.deviceNode)
                assertEquals(SecureElementVendor.ST, instance.hardwareVendor)
                assertEquals(listOf("ST54K"), instance.models)
            }
            val unconfirmed = stDevice(files, first)
            assertEquals(listOf("ST54J", "ST54K"), unconfirmed.nfcController.models)
            assertNull(unconfirmed.secureElements.instances.single().hardwareVendor)
        }
    }

    @Test
    fun st54kAtrOnUnrelatedOrAmbiguousReader() = runBlocking {
        val generic = "GTO_DEV=/dev/gto;".encodeToByteArray()
        val matching = SecureElementReader("eSE1", second.atr)
        val cases =
            listOf(
                stDevice(mapOf(primary to st33), matching),
                stDevice(mapOf(primary to generic, nxp to spi.encodeToByteArray()), matching),
                stDevice(mapOf(primary to generic), matching, second),
                stDevice(mapOf(primary to st54, secondary to generic), second),
                stDevice(mapOf(nxp to spi.encodeToByteArray()), matching),
            )
        for (result in cases) {
            assertEquals(listOf("ST54J", "ST54K"), result.nfcController.models)
            assertTrue(result.secureElements.instances.none { "ST54K" in it.models })
        }
    }

    private suspend fun samsungNxp(
        firmware: String = "N01.01.32.15",
        software: String = "JCOP6.5",
        files: Map<String, ByteArray> = mapOf(nxp to spi.encodeToByteArray()),
        readers: List<SecureElementReader> = listOf(first),
        firmwareFile: String? = null,
        ese: String = "1",
    ) =
        fakeAndroid(
                buildInfo("Samsung"),
                properties =
                    mapOf(
                        SAMSUNG_FIRMWARE to firmware,
                        SAMSUNG_SECURE_ELEMENT_SOFTWARE to software,
                        SAMSUNG_SECURE_ELEMENT to ese,
                    ),
                configurations = listOf(nfcConfiguration(firmwareFile, "libnfc-nxp.conf")),
                extraFiles = files,
                states = flowOf(OmapiInfo.Loading, OmapiInfo.Available(readers)),
            )
            .detectDevice()
            .toList()

    @Test
    fun samsungSn220FromFirmwareJcop6AndSpiReader() = runBlocking {
        for ((fw, os) in listOf("NXP 1.1.32" to "JCOP6.3U_00323643", "N01.01.32.15" to "JCOP6.5")) {
            val (pending, result) = samsungNxp(fw, os)
            assertFalse(pending.nfcController.isComplete)
            assertEquals(listOf("SN220", "PN560"), pending.nfcController.models)
            assertTrue(result.isComplete)
            assertEquals(listOf("SN220"), result.nfcController.models)
            assertEquals(listOf("SN220"), result.secureElements.instances.single().models)
        }
    }

    @Test
    fun samsungSn220FallbacksAndExplicitModels() = runBlocking {
        val uncertain =
            listOf(
                samsungNxp(files = emptyMap()),
                samsungNxp(software = "JCOP7.0"),
                samsungNxp(software = "JCOP60.0"),
                samsungNxp(ese = "0"),
                samsungNxp(readers = emptyList()),
                samsungNxp(readers = listOf(second)),
                samsungNxp(readers = listOf(first, second)),
                samsungNxp(files = mapOf(primary to st33, nxp to spi.encodeToByteArray())),
            )
        for (states in uncertain) {
            assertTrue(states.last().isComplete)
            assertEquals(listOf("SN220", "PN560"), states.last().nfcController.models)
        }
        assertEquals(
            listOf("PN560"),
            samsungNxp(firmwareFile = "libpn560_fw.so").last().nfcController.models,
        )
        assertEquals(
            listOf("SN220U"),
            samsungNxp(firmwareFile = "libsn220u_fw.so").last().nfcController.models,
        )
        assertEquals(
            listOf("SN100", "SN110"),
            samsungNxp(firmware = "NXP 1.10.64").last().nfcController.models,
        )
    }
}
