package com.jonas.goanime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun <T> withIo(block: () -> T): T = withContext(Dispatchers.IO) {
    block()
}
