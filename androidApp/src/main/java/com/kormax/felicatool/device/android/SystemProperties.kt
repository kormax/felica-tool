package com.kormax.felicatool.device.android

import android.os.Build
import java.io.IOException
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.asDeferred
import kotlinx.coroutines.withContext

/** Unset and unreadable properties are omitted from batch results. */
internal object SystemProperties {
    private val cache = PropertyCache(::getprop)

    operator fun get(name: String): String? = getAll(setOf(name))[name]

    fun getAll(names: Collection<String>): Map<String, String> = cache.getAll(names)

    suspend fun read(name: String): String? = readAll(setOf(name))[name]

    suspend fun readAll(names: Collection<String>): Map<String, String> = cache.readAll(names)

    private fun getprop(names: Set<String>): Map<String, String> {
        // Multiple names require a full getprop listing.
        val name = names.singleOrNull()
        val process = ProcessBuilder(listOfNotNull("/system/bin/getprop", name)).start()
        try {
            val result =
                process.inputStream.bufferedReader().use { reader ->
                    if (name == null) parse(reader.lineSequence(), names)
                    else buildMap { value(reader.readText())?.let { put(name, it) } }
                }
            if (process.waitFor() != 0) throw IOException("getprop failed")
            return result
        } finally {
            process.destroy()
        }
    }

    /** getprop output format `[name]: [value]`. */
    internal fun parse(lines: Sequence<String>, names: Set<String>): Map<String, String> =
        buildMap {
            for (line in lines) {
                val separator = line.indexOf("]: [")
                if (separator <= 1 || !line.startsWith('[') || !line.endsWith(']')) continue
                val name = line.substring(1, separator)
                if (name in names)
                    value(line.substring(separator + 4, line.lastIndex))?.let {
                        put(name, it)
                    }
            }
        }

    private fun value(text: String): String? =
        text.trim().takeUnless { it.isEmpty() || it == Build.UNKNOWN }
}

/** Concurrent requests share one future per property. */
internal class PropertyCache(private val load: (Set<String>) -> Map<String, String>) {
    private val values = mutableMapOf<String, CompletableFuture<String?>>()

    fun getAll(names: Collection<String>): Map<String, String> =
        request(names).mapNotNull { (name, result) -> result.get()?.let { name to it } }.toMap()

    suspend fun readAll(names: Collection<String>): Map<String, String> {
        val results = withContext(Dispatchers.IO) { request(names) }
        // Cancellation is local to the caller.
        return results
            .mapNotNull { (name, result) ->
                result.asDeferred().await()?.let { name to it }
            }
            .toMap()
    }

    private fun request(names: Collection<String>): Map<String, CompletableFuture<String?>> {
        val missing = mutableMapOf<String, CompletableFuture<String?>>()
        val results =
            synchronized(values) {
                names.associateWith { name ->
                    values.getOrPut(name) {
                        CompletableFuture<String?>().also { missing[name] = it }
                    }
                }
            }
        if (missing.isEmpty()) return results

        try {
            val loaded = load(missing.keys)
            missing.forEach { (name, result) -> result.complete(loaded[name]) }
        } catch (failure: Throwable) {
            synchronized(values) { values.keys.removeAll(missing.keys) }
            for (result in missing.values) {
                if (failure is IOException) result.complete(null)
                else result.completeExceptionally(failure)
            }
            if (failure !is IOException) throw failure
        }
        return results
    }
}
