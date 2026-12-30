package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.SecureElementVendor
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.hal.SecureElementConfiguration

internal data object Samsung : DeviceManufacturer() {
    private const val SECURE_ELEMENT_PROPERTY = "nfc.product.support.ese"
    private const val SECURE_ELEMENT_SOFTWARE_PROPERTY = "ro.security.ese.cosname"

    override val properties = listOf(SECURE_ELEMENT_PROPERTY, SECURE_ELEMENT_SOFTWARE_PROPERTY)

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
