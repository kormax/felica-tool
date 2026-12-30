package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.hal.NxpHal
import com.kormax.felicatool.device.hal.SecureElementConfiguration
import java.util.Collections

internal enum class SecureElementVendor(
    val label: String,
    private val softwarePrefix: String? = null,
    /** Prefixes of the card issuer data in the ATR, including tag and length. */
    atrIdentifiers: List<String> = emptyList(),
) {
    NXP("NXP", "JCOP"),
    THALES("Thales", "UT", listOf("65D002", "66D002")),
    ST("ST");

    private val atrIdentifiers = atrIdentifiers.map(String::hexToByteArray)

    companion object {
        fun of(softwareVersion: String?, atr: ByteArray?): SecureElementVendor? {
            val software = entries.firstOrNull {
                it.softwarePrefix != null && softwareVersion?.startsWith(it.softwarePrefix) == true
            }
            if (software != null || atr == null) return software
            return entries.firstOrNull { it.atrIdentifiers.any(atr::containsSequence) }
        }
    }
}

internal fun ByteArray.containsSequence(bytes: ByteArray): Boolean =
    Collections.indexOfSubList(asList(), bytes.asList()) >= 0

/** Android may report eSE support even when OMAPI lists no eSE readers. */
internal data class SecureElementsInfo(
    val present: Boolean?,
    val instances: List<SecureElementInfo>,
    val isComplete: Boolean,
    val readersAvailable: Boolean,
    val declarationFailed: Boolean,
    /** OS version from a system property with no reader ID. */
    val reportedSoftwareVersion: String? = null,
    val integratedHardware: IntegratedHardware? = null,
)

internal data class IntegratedHardware(val vendor: SecureElementVendor, val models: List<String>)

internal data class SecureElementInfo(
    val name: String,
    /** Whether OMAPI listed this reader, or null if the reader list is unavailable. */
    val readerPresent: Boolean?,
    val configurations: List<SecureElementConfiguration>,
    val atr: ByteArray?,
    val hardwareVendor: SecureElementVendor?,
    val models: List<String> = emptyList(),
    val softwareVendor: SecureElementVendor?,
    val softwareVersion: String? = null,
) {
    val deviceNode: String?
        get() = configurations.singleOrNull()?.deviceNode
}

internal object SecureElement {
    const val ST54_DEVICE = "/dev/st54spi"
    private const val ST33_DEVICE = "/dev/st33spi"

    /** Matches HAL configurations to OMAPI readers by name. */
    fun detect(
        omapi: OmapiInfo,
        configurations: List<SecureElementConfiguration>,
    ): List<SecureElementInfo> {
        val readers = omapi.embeddedReaders.associateBy { it.name }
        val files = configurations.groupBy { it.readerName }
        return (readers.keys + files.keys).map { name ->
            val reader = readers[name]
            val assigned = files[name].orEmpty()
            val connection = assigned.singleOrNull()?.takeIf { reader != null }
            val family =
                when (connection?.deviceNode) {
                    ST54_DEVICE -> "ST54"
                    ST33_DEVICE -> "ST33"
                    else -> null
                }
            SecureElementInfo(
                name = name,
                readerPresent = if (omapi is OmapiInfo.Available) reader != null else null,
                configurations = assigned,
                atr = reader?.atr,
                hardwareVendor =
                    when {
                        family != null -> SecureElementVendor.ST
                        connection?.hal == NxpHal -> SecureElementVendor.NXP
                        else -> null
                    },
                models = listOfNotNull(family),
                softwareVendor = SecureElementVendor.of(null, reader?.atr),
            )
        }
    }
}
