package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.FileSystem
import com.kormax.felicatool.device.android.SecureElementReader
import com.kormax.felicatool.device.android.readOrNull

internal enum class OsaifuKeitaiStatus(val label: String) {
    CHECKING("Checking"),
    NO_FELICA_CONFIGURATION("Not supported"),
    NO_SECURE_ELEMENT("No Secure Element"),
    BLOCKED_MODEL_CODE("Blocked for this model"),
    SUPPORTED_IN_JAPAN("Supported in Japan"),
    SUPPORTED("Supported"),
    UNKNOWN("Unknown"),
}

internal data class OsaifuKeitaiInfo(
    /** A null value indicates an unreadable file. */
    val configurationFiles: Map<String, ByteArray?>,
    val status: OsaifuKeitaiStatus,
    /** Presence of common.cfg, regardless of readability. */
    val requiredConfigurationFilesPresent: Boolean,
    val requiredSecureElement: String?,
    /** Null if no eSE is required or its presence is unknown. */
    val requiredSecureElementPresent: Boolean?,
)

internal object OsaifuKeitai {
    private val keyPattern = Regex("[0-9A-Fa-f]{8}")
    private const val SECURE_ELEMENT_KEY = "00000011"
    private val directories =
        listOf("/product/etc", "/vendor/etc", "/system/etc", "/odm/etc", "/system_ext/etc", "/etc")
            .let { roots ->
                roots.map { "$it/felica" } + roots.flatMap { listOf(it, "$it/nfc") } + "/data/nfc"
            }
    private val configurationNames = listOf("common.cfg", "mfm.cfg", "mfs.cfg")

    fun configurationFiles(files: FileSystem): Map<String, ByteArray?> =
        directories
            .flatMap { directory -> configurationNames.map { "$directory/$it" } }
            .filter { path -> readOrNull { files.isFile(path) } == true }
            .associateWith { path -> readOrNull { files.read(path) } }

    /** Null if no files were found, empty if no common.cfg had usable entries. */
    fun configuration(files: Map<String, ByteArray?>): Map<String, String>? =
        if (files.isEmpty()) null
        else
            files
                .asSequence()
                .filter { it.key.endsWith("/common.cfg") }
                .mapNotNull { it.value }
                .map { parse(it.decodeToString()) }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()

    private fun parse(config: String): Map<String, String> =
        config
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.isBlank() || it.startsWith('#') }
            .mapNotNull { line ->
                val parts = line.split(',', limit = 2)
                val key = parts.first().trim()
                val value = parts.getOrNull(1)?.trim()
                if (keyPattern.matches(key) && !value.isNullOrEmpty()) key to value else null
            }
            .toMap()

    fun detect(
        files: Map<String, ByteArray?>,
        configuration: Map<String, String>?,
        secureElements: SecureElementsInfo,
    ): OsaifuKeitaiInfo {
        val reader =
            configuration?.get(SECURE_ELEMENT_KEY)?.takeIf {
                it.startsWith(SecureElementReader.EMBEDDED_PREFIX)
            }
        val observed = secureElements.instances.filter { it.readerPresent == true }
        val present =
            when {
                reader == null -> null
                secureElements.present != true ->
                    if (secureElements.declarationFailed) null else false
                observed.isEmpty() -> null
                else ->
                    reader == SecureElementReader.EMBEDDED_PREFIX ||
                        observed.any { it.name == reader }
            }
        val status =
            when {
                configuration == null -> OsaifuKeitaiStatus.NO_FELICA_CONFIGURATION
                configuration.isEmpty() -> OsaifuKeitaiStatus.UNKNOWN
                // Configurations for dedicated FeliCa chips may omit the eSE entry.
                reader == null -> OsaifuKeitaiStatus.SUPPORTED
                present == false -> OsaifuKeitaiStatus.NO_SECURE_ELEMENT
                !secureElements.isComplete -> OsaifuKeitaiStatus.CHECKING
                present == null -> OsaifuKeitaiStatus.UNKNOWN
                else -> OsaifuKeitaiStatus.SUPPORTED
            }
        return OsaifuKeitaiInfo(
            configurationFiles = files,
            status = status,
            requiredConfigurationFilesPresent = files.keys.any { it.endsWith("/common.cfg") },
            requiredSecureElement = reader,
            requiredSecureElementPresent = present,
        )
    }
}
