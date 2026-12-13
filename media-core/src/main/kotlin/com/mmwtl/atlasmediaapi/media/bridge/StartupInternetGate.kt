package com.mmwtl.atlasmediaapi.media.bridge

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The first probe and all retries share the same startup deadline. */
object StartupInternetGate {
    const val POLL_INTERVAL_MS = 1_000L

    suspend fun await(
        timeoutMs: Long,
        pollIntervalMs: Long = POLL_INTERVAL_MS,
        hasInternet: suspend () -> Boolean,
    ): Boolean = withTimeoutOrNull(timeoutMs) {
        while (!hasInternet()) {
            delay(pollIntervalMs.coerceAtLeast(1L))
        }
        true
    } == true
}
