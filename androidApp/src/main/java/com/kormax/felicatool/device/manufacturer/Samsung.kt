package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.NfcControllerConfiguration
import com.kormax.felicatool.device.NfcControllerInfo
import com.kormax.felicatool.device.SecureElementVendor
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.controller.NxpController
import com.kormax.felicatool.device.controller.SamsungController
import com.kormax.felicatool.device.controller.StController
import com.kormax.felicatool.device.hal.SecureElementConfiguration

internal data object Samsung : DeviceManufacturer() {
    private const val NFC_FIRMWARE_PROPERTY = "nfc.fw.ver"
    private const val SECURE_ELEMENT_PROPERTY = "nfc.product.support.ese"
    private const val SECURE_ELEMENT_SOFTWARE_PROPERTY = "ro.security.ese.cosname"
    private val NXP_FIRMWARE_ID = Regex("^N(?:XP )?0?(\\d+)\\.(\\d{1,2})\\.")
    private val JCOP_6 = Regex("""^JCOP6\.[0-9]""")
    private val SAMSUNG_FIRMWARE = Regex("^S(?:[0-9]{2}[.]|[.]LSI )")
    private val ST_FIRMWARE_ID = Regex("^T(\\d{2})\\.")

    override val properties =
        listOf(NFC_FIRMWARE_PROPERTY, SECURE_ELEMENT_PROPERTY, SECURE_ELEMENT_SOFTWARE_PROPERTY)

    override fun detectNfcController(
        properties: Map<String, String>,
        configurations: List<NfcControllerConfiguration>,
        secureElements: SecureElementsInfo,
    ): NfcControllerInfo {
        val base = super.detectNfcController(properties, configurations, secureElements)
        val version = properties[NFC_FIRMWARE_PROPERTY] ?: return base
        val controller = base.copy(firmwareVersion = version)
        // nfc.fw.ver contains the NXP ROM and major version or the ST hardware ID.
        val nxp = NXP_FIRMWARE_ID.find(version)
        val st = ST_FIRMWARE_ID.find(version)
        val manufacturer =
            when {
                nxp != null -> NxpController
                st != null -> StController
                SAMSUNG_FIRMWARE.containsMatchIn(version) -> SamsungController
                else -> return controller
            }
        if (base.manufacturer != null && base.manufacturer != manufacturer) return controller
        val id =
            if (nxp != null) {
                val (rom, major) = nxp.destructured
                rom + "." + major.padStart(2, '0')
            } else st?.groupValues?.get(1)
        val reported = manufacturer.detect(id, configurations, secureElements)
        if (nfcControllerName(properties) != null) return controller
        if (reported.models.isEmpty() && base.models.isNotEmpty()) return controller
        // For example, retain SN220T when the firmware ID matches SN220.
        val common = base.models.filter { manufacturer.modelFamily(it) in reported.models }
        val result =
            reported.copy(models = common.ifEmpty { reported.models }, firmwareVersion = version)
        if (
            manufacturer != NxpController ||
                properties[SECURE_ELEMENT_PROPERTY] == "0" ||
                !JCOP_6.containsMatchIn(properties[SECURE_ELEMENT_SOFTWARE_PROPERTY].orEmpty()) ||
                configurations.any { it.manufacturer != NxpController || it.model != null }
        )
            return result
        return NxpController.refineWithSecureElement(result, secureElements)
    }

    override fun detectSecureElements(
        properties: Map<String, String>,
        eseDeclared: Boolean?,
        configurations: List<SecureElementConfiguration>,
        omapi: OmapiInfo,
    ): SecureElementsInfo {
        val base = super.detectSecureElements(properties, eseDeclared, configurations, omapi)
        val present =
            base.present
                ?: when (properties[SECURE_ELEMENT_PROPERTY]) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
        val result = base.copy(present = present)
        if (present != true) return result
        val version =
            properties[SECURE_ELEMENT_SOFTWARE_PROPERTY]?.substringBefore('_') ?: return result
        // ro.security.ese.cosname does not include a reader ID.
        val element =
            base.instances.singleOrNull()?.takeIf { reader ->
                reader.readerPresent == true && reader.configurations.size <= 1
            } ?: return result.copy(reportedSoftwareVersion = version)
        val vendor = SecureElementVendor.of(version, element.atr)
        val identified =
            element.copy(
                softwareVersion = version,
                softwareVendor = vendor,
                hardwareVendor =
                    element.hardwareVendor ?: vendor?.takeIf { it == SecureElementVendor.NXP },
            )
        return result.copy(instances = listOf(identified))
    }
}
