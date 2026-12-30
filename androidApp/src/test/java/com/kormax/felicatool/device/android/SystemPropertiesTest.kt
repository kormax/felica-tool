package com.kormax.felicatool.device.android

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemPropertiesTest {
    @Test
    fun requestedPropertiesFromGetpropListing() {
        val lines =
            sequenceOf(
                "[other]: [unrelated]",
                "[a]: [  trimmed  ]",
                "[b]: [x]: [y]",
                "[empty]: []",
                "[unset]: [unknown]",
                "[broken]: [incomplete",
            )
        assertEquals(
            mapOf("a" to "trimmed", "b" to "x]: [y"),
            SystemProperties.parse(lines, setOf("a", "b", "empty", "unset", "broken")),
        )
    }

    @Test
    fun batchLookupForUncachedProperties() = runBlocking {
        val requests = mutableListOf<Set<String>>()
        val cache = PropertyCache { names ->
            requests.add(names.toSet())
            names.filterNot { it == "missing" }.associateWith { it.uppercase() }
        }
        assertTrue(cache.readAll(emptyList()).isEmpty())
        assertEquals(mapOf("a" to "A"), cache.getAll(listOf("a", "missing", "a")))
        assertEquals(
            mapOf("a" to "A", "b" to "B"),
            cache.readAll(listOf("missing", "b", "a")),
        )
        assertEquals(mapOf("b" to "B"), cache.getAll(listOf("b")))
        assertEquals(listOf(setOf("a", "missing"), setOf("b")), requests)
    }

    @Test
    fun retryAfterGetpropFailure() = runBlocking {
        var attempts = 0
        val cache = PropertyCache { names ->
            if (++attempts == 1) throw IOException()
            names.associateWith { it }
        }
        assertTrue(cache.readAll(listOf("a", "b")).isEmpty())
        assertEquals(mapOf("a" to "a", "b" to "b"), cache.getAll(listOf("a", "b")))
    }

    @Test
    fun overlappingBlockingAndSuspendingReads() = runBlocking {
        val reads = OverlappingReads()
        val first = async(Dispatchers.IO) { reads.cache.readAll(listOf("a", "b")) }
        try {
            reads.started.awaitSignal()
            val second = async(Dispatchers.IO) { reads.cache.getAll(listOf("b", "c")) }
            reads.otherLoaded.awaitSignal()
            reads.release.countDown()
            assertEquals(mapOf("a" to "a", "b" to "b"), first.await())
            assertEquals(mapOf("b" to "b", "c" to "c"), second.await())
        } finally {
            reads.release.countDown()
        }
    }

    @Test
    fun blockingReadAfterSuspendedCallerCancellation() = runBlocking {
        val reads = OverlappingReads()
        val first = async(Dispatchers.IO) { reads.cache.getAll(listOf("a", "b")) }
        try {
            reads.started.awaitSignal()
            val waiter = async(Dispatchers.IO) { reads.cache.readAll(listOf("b", "c")) }
            reads.otherLoaded.awaitSignal()
            waiter.cancelAndJoin()
        } finally {
            reads.release.countDown()
        }
        assertEquals(mapOf("a" to "a", "b" to "b"), first.await())
        assertEquals(mapOf("b" to "b"), reads.cache.readAll(listOf("b")))
    }

    /** The second request can load c while the first is blocked on a and b. */
    private class OverlappingReads {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val otherLoaded = CountDownLatch(1)
        val cache = PropertyCache { names ->
            when (names) {
                setOf("a", "b") -> {
                    started.countDown()
                    release.awaitSignal()
                }
                setOf("c") -> otherLoaded.countDown()
                else -> error("Unexpected read of $names")
            }
            names.associateWith { it }
        }
    }
}

private fun CountDownLatch.awaitSignal() = assertTrue(await(5, TimeUnit.SECONDS))
