package com.kormax.felicatool.device.controller

import com.kormax.felicatool.device.NfcControllerConfiguration
import com.kormax.felicatool.device.NfcControllerInfo
import com.kormax.felicatool.device.SecureElementInfo
import com.kormax.felicatool.device.SecureElementVendor
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.containsSequence
import java.util.Locale

internal class NfcControllerModel(
    val name: String,
    /** Model names from firmware filenames or IDs from the running firmware. */
    val firmwareIdentifiers: Set<String>,
    /** Hex sequences in the eSE ATR specific to this model. */
    secureElementIdentifiers: List<String> = emptyList(),
) {
    private val secureElementIdentifiers = secureElementIdentifiers.map(String::hexToByteArray)

    val hasAtrIdentifiers: Boolean
        get() = secureElementIdentifiers.isNotEmpty()

    fun isIdentifiedBy(atr: ByteArray): Boolean =
        secureElementIdentifiers.any(atr::containsSequence)
}

internal sealed class NfcControllerManufacturer(
    val label: String,
    configurationName: String,
    private val firmwareKey: String,
    /** Capture group 1 is the model name. */
    private val firmwareFilePattern: Regex,
    private val modelPattern: Regex,
    val secureElementVendor: SecureElementVendor? = null,
) {
    private val configurationPattern = Regex("^libnfc-(?:hal-)?$configurationName(?![a-z])")

    open val properties: List<String>
        get() = emptyList()

    protected open val models: List<NfcControllerModel>
        get() = emptyList()

    open fun isConfiguration(fileName: String): Boolean =
        configurationPattern.containsMatchIn(fileName)

    open fun settingsDirectory(content: String): String? = null

    open fun firmwareFile(content: String?, settingsFiles: List<String>): String? = content?.let {
        value(it, firmwareKey)
    }

    fun firmwareModel(firmwareFile: String): String? =
        firmwareFilePattern.find(firmwareFile.substringAfterLast('/'))?.let {
            it.groupValues[1].uppercase(Locale.ROOT).takeIf(::makes)
        }

    open fun statedName(properties: Map<String, String>): String? = null

    fun makes(model: String): Boolean = modelPattern.matches(model)

    open fun modelFamily(model: String): String = model

    open fun integratesSecureElement(model: String): Boolean = false

    // Fallback for a single eSE without a HAL configuration.
    open fun associatedElement(secureElements: SecureElementsInfo): SecureElementInfo? =
        secureElements.instances.singleOrNull()?.takeIf {
            it.readerPresent == true &&
                it.configurations.isEmpty() &&
                (it.hardwareVendor == null || it.hardwareVendor == secureElementVendor)
        }

    open fun detect(
        identifier: String?,
        configurations: List<NfcControllerConfiguration>,
        secureElements: SecureElementsInfo,
    ): NfcControllerInfo {
        val candidates = models.filter { identifier in it.firmwareIdentifiers }
        val names =
            candidates.map { it.name }.ifEmpty { listOfNotNull(identifier?.takeIf(::makes)) }
        val canUseAtr = candidates.size > 1 && candidates.any { it.hasAtrIdentifiers }
        val atr = associatedElement(secureElements)?.atr
        val matches =
            if (canUseAtr && atr != null)
                candidates.filter { it.isIdentifiedBy(atr) }.map { it.name }
            else emptyList()
        return NfcControllerInfo(
            configurations = configurations,
            manufacturer = this,
            models = matches.ifEmpty { names },
            isComplete = !canUseAtr || secureElements.isComplete,
        )
    }

    protected fun value(content: String, key: String): String? =
        content
            .lineSequence()
            .map { it.substringBefore('#').split('=', limit = 2) }
            .firstOrNull { it.size == 2 && it[0].trim() == key }
            ?.let { it[1].trim().trim('"') }

    companion object {
        val entries: List<NfcControllerManufacturer> by lazy {
            listOf(NxpController, SamsungController, StController)
        }

        val properties: List<String>
            get() = entries.flatMap { it.properties }

        fun statedName(properties: Map<String, String>): String? = entries.firstNotNullOfOrNull {
            it.statedName(properties)
        }

        fun ofModel(model: String): NfcControllerManufacturer? = entries.firstOrNull {
            it.makes(model)
        }

        fun of(configurationFile: String): NfcControllerManufacturer? = entries.firstOrNull {
            it.isConfiguration(configurationFile)
        }
    }
}
