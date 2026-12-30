package com.kormax.felicatool.device.android

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

internal interface AndroidDeviceInfo {
    val app: AppInfo
    val build: BuildInfo
    val packages: Packages
    val files: FileSystem
    val nfcAdapter: NfcAdapterInfo
    val omapi: Flow<OmapiInfo>

    fun hasFeature(name: String): Boolean

    suspend fun readProperties(names: Collection<String>): Map<String, String>

    companion object {
        @Volatile private var instance: AndroidDeviceInfo? = null

        fun of(context: Context): AndroidDeviceInfo =
            instance
                ?: synchronized(this) {
                    instance
                        ?: CachedAndroidDeviceInfo(context.applicationContext).also {
                            instance = it
                        }
                }
    }
}

private class CachedAndroidDeviceInfo(context: Context) : AndroidDeviceInfo {
    private val features = SystemFeatures(context.packageManager)
    override val app = AppInfo.of(context)
    override val build = BuildInfo.current
    override val packages = AndroidPackages(context.packageManager)
    override val files = AndroidFileSystem
    override val nfcAdapter by lazy { NfcAdapterInfo.of(context) }
    override val omapi = Omapi(context, features).states

    override fun hasFeature(name: String) = features.has(name)

    override suspend fun readProperties(names: Collection<String>) = SystemProperties.readAll(names)
}

internal inline fun <T> readOrNull(read: () -> T): T? =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

// Accessing omapi can throw before collection starts.
internal fun AndroidDeviceInfo.omapiStates(): Flow<OmapiInfo> = flow {
    emitAll(omapi)
}
    .catch { error ->
        if (error !is Exception || error is CancellationException) throw error
        emit(OmapiInfo.Unavailable)
    }
