package com.kormax.felicatool.device.controller

import com.kormax.felicatool.device.NfcControllerConfiguration
import com.kormax.felicatool.device.NfcControllerInfo
import com.kormax.felicatool.device.SecureElement
import com.kormax.felicatool.device.SecureElementInfo
import com.kormax.felicatool.device.SecureElementVendor
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.hal.ThalesHal

internal data object StController :
    NfcControllerManufacturer(
        label = "ST",
        configurationName = "st",
        firmwareKey = "STNFC_FW_BIN_NAME",
        firmwareFilePattern = Regex("^([a-z0-9]+)_(?:fw|conf)"),
        secureElementVendor = SecureElementVendor.ST,
        modelPattern = Regex("ST[0-9]{2}[A-Z0-9]*"),
    ) {
    private const val SETTINGS_DIRECTORY_KEY = "STNFC_FW_CONF_STORAGE"
    private const val PART_NUMBER_PROPERTY = "persist.nfc_cfg.mode_name"
    private val NAME_IN_PART_NUMBER = Regex("^ST(?:54|21NFC)[A-Z]")

    override val properties = listOf(PART_NUMBER_PROPERTY)

    /** Numeric values are ST hardware IDs. */
    override val models =
        listOf(
            NfcControllerModel("ST54J", setOf("ST54J", "05")),
            NfcControllerModel("ST54K", setOf("ST54J", "05"), listOf("D0023F1524", "D0023F1546")),
            NfcControllerModel("ST54L", setOf("ST54L", "06")),
            NfcControllerModel("ST21NFCL", setOf("ST54L", "07")),
        )

    private fun configuredElement(secureElements: SecureElementsInfo) =
        secureElements.instances.singleOrNull { it.deviceNode == SecureElement.ST54_DEVICE }

    override fun associatedElement(secureElements: SecureElementsInfo): SecureElementInfo? {
        configuredElement(secureElements)?.let {
            return it.takeIf { it.readerPresent == true }
        }
        val element = secureElements.instances.singleOrNull() ?: return null
        if (element.configurations.isEmpty()) return super.associatedElement(secureElements)

        // Generic paths such as /dev/gto do not identify the chip.
        val connection = element.configurations.singleOrNull() ?: return null
        if (connection.hal != ThalesHal || element.hardwareVendor != null) return null
        val atr = element.atr ?: return null
        return element.takeIf {
            it.readerPresent == true && models.any { model -> model.isIdentifiedBy(atr) }
        }
    }

    override fun detect(
        identifier: String?,
        configurations: List<NfcControllerConfiguration>,
        secureElements: SecureElementsInfo,
    ): NfcControllerInfo {
        val base = super.detect(identifier, configurations, secureElements)
        if ("ST54L" !in base.models || "ST21NFCL" !in base.models) return base
        val configured = configuredElement(secureElements) ?: return base
        if (!secureElements.isComplete) return base.copy(isComplete = false)
        return if (configured.readerPresent == true) base.copy(models = listOf("ST54L")) else base
    }

    override fun settingsDirectory(content: String): String? =
        value(content, SETTINGS_DIRECTORY_KEY)

    override fun firmwareFile(content: String?, settingsFiles: List<String>): String? =
        super.firmwareFile(content, settingsFiles)
            ?: settingsFiles.singleOrNull { it.substringBefore('.').endsWith("_conf") }

    override fun statedName(properties: Map<String, String>): String? =
        properties[PART_NUMBER_PROPERTY]?.let(::name)

    /** Extracts ST54K from a part number such as ST54K1ATEFL9CQJ9. */
    fun name(partNumber: String): String? = NAME_IN_PART_NUMBER.find(partNumber)?.value

    override fun integratesSecureElement(model: String): Boolean = model.startsWith("ST54")
}
