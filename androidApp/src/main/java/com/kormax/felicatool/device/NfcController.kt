package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.FileSystem
import com.kormax.felicatool.device.controller.NfcControllerManufacturer

internal class NfcControllerConfiguration(
    val path: String,
    /** Null for unreadable or oversized files. */
    val content: ByteArray?,
    settingsFiles: List<String> = emptyList(),
) {
    val manufacturer = NfcControllerManufacturer.of(path.substringAfterLast('/'))
    val firmwareFile = manufacturer?.firmwareFile(content?.decodeToString(), settingsFiles)
    val model = firmwareFile?.let { manufacturer?.firmwareModel(it) }
}

internal data class NfcControllerInfo(
    val configurations: List<NfcControllerConfiguration>,
    val manufacturer: NfcControllerManufacturer?,
    /** Possible models, or an empty list if unknown. */
    val models: List<String>,
    val firmwareVersion: String? = null,
    /** Detection can finish with more than one possible model. */
    val isComplete: Boolean = true,
)

internal object NfcController {
    private val directories =
        listOf("/odm/etc", "/vendor/etc", "/product/etc", "/system/etc").flatMap {
            listOf(it, "$it/nfc")
        }

    // SN220 + SN220T → SN220T, SN220T + SN220U → SN220.
    fun firmwareModel(configurations: List<NfcControllerConfiguration>): String? {
        val names = configurations.map { it.model ?: return null }.distinct()
        if (names.size <= 1) return names.singleOrNull()
        val manufacturer =
            configurations.map { it.manufacturer }.distinct().singleOrNull() ?: return null
        val family = names.map(manufacturer::modelFamily).distinct().singleOrNull() ?: return null
        return names.singleOrNull { it != family } ?: family
    }

    fun configurations(files: FileSystem): List<NfcControllerConfiguration> = runCatching {
        directories.flatMap { configurations(files, it) }
    }
        .getOrDefault(emptyList())

    private fun configurations(files: FileSystem, directory: String) =
        files.list(directory).mapNotNull { name ->
            val manufacturer = NfcControllerManufacturer.of(name) ?: return@mapNotNull null
            val content = files.read("$directory/$name")
            val settingsDirectory = content?.decodeToString()?.let(manufacturer::settingsDirectory)
            NfcControllerConfiguration(
                "$directory/$name",
                content,
                settingsDirectory?.let(files::list).orEmpty(),
            )
        }
}
