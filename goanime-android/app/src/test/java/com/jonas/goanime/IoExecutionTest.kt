package com.jonas.goanime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotSame
import org.junit.Test

class IoExecutionTest {
    @Test
    fun ioBlockRunsOffTheCallingThread() = runBlocking {
        val callerThread = Thread.currentThread()
        val ioThread = withIo { Thread.currentThread() }

        assertNotSame(callerThread, ioThread)
    }
}
