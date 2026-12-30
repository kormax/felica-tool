package com.kormax.felicatool.device.android

import java.io.File

internal interface FileSystem {
    fun list(directory: String): List<String>

    fun isFile(path: String): Boolean

    fun read(path: String): ByteArray?
}

internal object AndroidFileSystem : FileSystem {
    private const val MAXIMUM_FILE_SIZE = 256 * 1024
    private val names = mutableMapOf<String, List<String>>()
    private val files = mutableMapOf<String, Boolean>()
    private val contents = mutableMapOf<String, ByteArray?>()

    /** Sorted entry names, or an empty list if listing fails. */
    @Synchronized
    override fun list(directory: String): List<String> =
        names.getOrPut(directory) { File(directory).list().orEmpty().sorted() }

    @Synchronized
    override fun isFile(path: String): Boolean = files.getOrPut(path) { File(path).isFile }

    /** Null if the file is unreadable or exceeds 256 KiB. */
    @Synchronized
    override fun read(path: String): ByteArray? {
        if (path !in contents)
            contents[path] =
                runCatching {
                    File(path).takeIf { it.length() <= MAXIMUM_FILE_SIZE }?.readBytes()
                }
                    .getOrNull()
        return contents[path]
    }
}
