package com.jonas.goanime

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CancellableResultTest {
    @Test
    fun ordinaryFailureIsReturnedAsFailure() = runBlocking {
        val result = runCatchingCancellable<Int> {
            throw IOException("offline")
        }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun cancellationIsRethrown() = runBlocking {
        val cancellation = CancellationException("cancelled")
        val thrown = try {
            runCatchingCancellable<Int> { throw cancellation }
            null
        } catch (error: CancellationException) {
            error
        }

        assertSame(cancellation, thrown)
    }
}
