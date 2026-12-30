package com.kormax.felicatool.device.hal

import com.kormax.felicatool.device.android.FileSystem
import com.kormax.felicatool.device.android.readOrNull

/** Reader name and device node from a HAL configuration file. */
internal data class SecureElementConfiguration(
    val hal: SecureElementHal,
    val path: String,
    val content: ByteArray,
    val readerName: String,
    val deviceNode: String,
)

internal sealed class SecureElementHal(private vararg val paths: String) {
    protected abstract fun parse(path: String, content: ByteArray): SecureElementConfiguration?

    /** Returns null for duplicate keys, even with identical values. */
    protected fun value(content: String, key: String): String? {
        val assignment =
            content
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .singleOrNull { it.substringBefore('=').trim() == key } ?: return null
        val raw = assignment.substringAfter('=', "").trim().removeSuffix(";").trim()
        return raw.removeSurrounding("\"")
    }

    protected fun node(content: String, key: String) =
        value(content, key)?.takeIf(devicePath::matches)

    private fun configurations(files: FileSystem) = paths.mapNotNull { path ->
        readOrNull { files.read(path) }?.let { parse(path, it) }
    }

    companion object {
        private val devicePath = Regex("/dev/[A-Za-z0-9_./-]+")

        fun read(files: FileSystem): List<SecureElementConfiguration> =
            listOf(ThalesHal, NxpHal).flatMap { it.configurations(files) }
    }
}
