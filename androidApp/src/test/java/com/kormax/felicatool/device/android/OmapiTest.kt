package com.kormax.felicatool.device.android

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmapiTest {
    private val ese = SecureElementReader("eSE1", byteArrayOf(1))

    @Test
    fun noServiceBindingWithoutOmapiSupport() = runBlocking {
        val omapi = Omapi({ false }) { error("Unexpected bind") }
        assertEquals(listOf(OmapiInfo.Unavailable), omapi.states.toList())
    }

    @Test
    fun cachedReaderListWithMissingEse2Atr() = runBlocking {
        val calls = AtomicInteger()
        val readers =
            listOf(ese, SecureElementReader("eSE2", null), SecureElementReader("SIM1", null))
        val omapi =
            Omapi({ true }) {
                calls.incrementAndGet()
                readers
            }
        val available = OmapiInfo.Available(readers)
        assertEquals(listOf(OmapiInfo.Loading, available), omapi.states.toList())
        assertEquals(listOf(available), omapi.states.toList())
        assertEquals(1, calls.get())
        assertTrue(OmapiInfo.Loading.embeddedReaders.isEmpty())
        assertEquals(readers.take(2), available.embeddedReaders)
    }

    @Test
    fun retryAfterServiceFailureAndEmptyReaderList() = runBlocking {
        val attempts = AtomicInteger()
        val omapi =
            Omapi({ true }) {
                when (attempts.incrementAndGet()) {
                    1 -> throw IOException()
                    2 -> emptyList()
                    else -> listOf(ese)
                }
            }
        for (state in
            listOf(
                OmapiInfo.Unavailable,
                OmapiInfo.Available(emptyList()),
                OmapiInfo.Available(listOf(ese)),
            )) {
            assertEquals(listOf(OmapiInfo.Loading, state), omapi.states.toList())
        }
    }

    @Test
    fun unavailableAfterQueryTimeout() = runBlocking {
        val finish = CompletableDeferred<Unit>()
        val omapi =
            Omapi({ true }, timeout = 100.milliseconds) {
                finish.await()
                listOf(ese)
            }
        try {
            val states = withTimeout(3000) { omapi.states.toList() }
            assertEquals(listOf(OmapiInfo.Loading, OmapiInfo.Unavailable), states)
        } finally {
            finish.complete(Unit)
        }
    }

    @Test
    fun sharedQueryAfterCollectorCancellation() = runBlocking {
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val joined = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val omapi =
            Omapi({ true }) {
                calls.incrementAndGet()
                started.complete(Unit)
                finish.await()
                listOf(ese)
            }
        withTimeout(3000) {
            try {
                val first = async { omapi.states.toList() }
                started.await()
                val second = async {
                    omapi.states
                        .onEach { if (it == OmapiInfo.Loading) joined.complete(Unit) }
                        .toList()
                }
                joined.await()
                first.cancelAndJoin()
                finish.complete(Unit)
                assertEquals(OmapiInfo.Available(listOf(ese)), second.await().last())
                assertEquals(1, calls.get())
            } finally {
                finish.complete(Unit)
            }
        }
    }
}
