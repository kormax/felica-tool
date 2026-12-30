package com.kormax.felicatool.device.controller

import com.kormax.felicatool.device.NfcControllerInfo
import com.kormax.felicatool.device.SecureElementInfo
import com.kormax.felicatool.device.SecureElementVendor
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.hal.NxpHal

internal data object NxpController :
    NfcControllerManufacturer(
        label = "NXP",
        configurationName = "nxp",
        firmwareKey = "NXP_FW_NAME",
        firmwareFilePattern = Regex("^(?:lib)?([a-z0-9]+)_fw"),
        secureElementVendor = SecureElementVendor.NXP,
        modelPattern = Regex("(?:PN|SN)[0-9]{3}[A-Z0-9]*"),
    ) {
    /** NXP firmware IDs use the ROM and major version. */
    override val models =
        listOf(
            NfcControllerModel("PN557", setOf("12.01", "12.21")),
            NfcControllerModel("SN100", setOf("1.10")),
            NfcControllerModel("SN110", setOf("1.10")),
            NfcControllerModel("SN220", setOf("1.01")),
            NfcControllerModel("PN560", setOf("1.01")),
            NfcControllerModel("SN300", setOf("2.20")),
        )

    private val variant = Regex("((?:PN|SN)[0-9]{3})[A-Z]")

    override fun modelFamily(model: String): String {
        val family = variant.matchEntire(model)?.groupValues?.get(1) ?: return model
        return if (models.any { it.name == family }) family else model
    }

    /** For ID 1.01 (SN220 or PN560), an NXP SPI reader suggests SN220. */
    fun refineWithSecureElement(
        controller: NfcControllerInfo,
        secureElements: SecureElementsInfo,
    ): NfcControllerInfo {
        if (controller.models.toSet() != setOf("SN220", "PN560")) return controller
        val element = secureElements.instances.singleOrNull() ?: return controller
        if (element.configurations.singleOrNull()?.hal != NxpHal) return controller
        if (!secureElements.isComplete) return controller.copy(isComplete = false)
        if (element.readerPresent != true || element.hardwareVendor != SecureElementVendor.NXP)
            return controller
        return controller.copy(models = listOf("SN220"))
    }

    override fun associatedElement(secureElements: SecureElementsInfo): SecureElementInfo? =
        secureElements.instances.singleOrNull {
            it.readerPresent == true &&
                it.configurations.singleOrNull()?.hal == NxpHal &&
                it.hardwareVendor == SecureElementVendor.NXP
        } ?: super.associatedElement(secureElements)

    // _RF files contain antenna settings.
    override fun isConfiguration(fileName: String): Boolean =
        "_RF" !in fileName && super.isConfiguration(fileName)

    override fun integratesSecureElement(model: String): Boolean = model.startsWith("SN")
}
