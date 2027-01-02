package com.jonas.goanime

import kotlinx.coroutines.CancellationException

internal suspend fun <T> runCatchingCancellable(
    block: suspend () -> T,
): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
