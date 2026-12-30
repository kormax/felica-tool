package com.kormax.felicatool.device.android

import android.content.Context
import android.content.pm.PackageManager
import android.se.omapi.Reader
import android.se.omapi.SEService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal class SecureElementReader(
    val name: String,
    val atr: ByteArray?,
) {
    val embedded: Boolean = name.startsWith(EMBEDDED_PREFIX)

    companion object {
        const val EMBEDDED_PREFIX = "eSE"
    }
}

internal sealed interface OmapiInfo {
    data object Loading : OmapiInfo

    data object Unavailable : OmapiInfo

    data class Available(val readers: List<SecureElementReader>) : OmapiInfo

    val embeddedReaders: List<SecureElementReader>
        get() = if (this is Available) readers.filter { it.embedded } else emptyList()
}

/** The timeout applies per collector of the shared OMAPI query. */
internal class Omapi(
    private val supported: () -> Boolean,
    private val timeout: Duration = QUERY_TIMEOUT,
    private val read: suspend () -> List<SecureElementReader>,
) {
    constructor(
        context: Context,
        features: SystemFeatures,
    ) : this(
        supported = {
            features.has(PackageManager.FEATURE_SE_OMAPI_ESE) ||
                features.has(PackageManager.FEATURE_SE_OMAPI_UICC) ||
                features.has(PackageManager.FEATURE_SE_OMAPI_SD)
        },
        read = { readers(context) },
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Deferred<OmapiInfo>? = null

    val states: Flow<OmapiInfo> = flow {
        if (!supported()) {
            emit(OmapiInfo.Unavailable)
            return@flow
        }
        val query = query()
        if (!query.isCompleted) emit(OmapiInfo.Loading)
        emit(withTimeoutOrNull(timeout) { query.await() } ?: OmapiInfo.Unavailable)
    }
        .flowOn(Dispatchers.IO)

    // Cache the result only if it includes at least one eSE ATR.
    @Synchronized
    private fun query(): Deferred<OmapiInfo> =
        pending
            ?: scope
                .async(start = CoroutineStart.LAZY) {
                    val result =
                        try {
                            OmapiInfo.Available(read())
                        } catch (_: Exception) {
                            OmapiInfo.Unavailable
                        }
                    if (
                        result !is OmapiInfo.Available ||
                            result.readers.none { it.embedded && it.atr != null }
                    ) {
                        synchronized(this@Omapi) { pending = null }
                    }
                    result
                }
                .also { pending = it }

    private companion object {
        val QUERY_TIMEOUT = 5.seconds

        suspend fun readers(context: Context): List<SecureElementReader> {
            val connected = CompletableDeferred<Unit>()
            val service = SEService(context, Runnable::run) { connected.complete(Unit) }
            return try {
                withTimeout(QUERY_TIMEOUT) { connected.await() }
                service.readers.map { reader ->
                    val name = reader.name
                    val atr =
                        if (name.startsWith(SecureElementReader.EMBEDDED_PREFIX))
                            runCatching { atr(reader) }.getOrNull()
                        else null
                    SecureElementReader(name, atr)
                }
            } finally {
                service.shutdown()
            }
        }

        fun atr(reader: Reader): ByteArray? {
            val session = reader.openSession()
            return try {
                session.atr
            } finally {
                session.close()
            }
        }
    }
}
