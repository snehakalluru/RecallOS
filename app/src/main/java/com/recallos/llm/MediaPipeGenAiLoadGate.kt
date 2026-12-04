package com.recallos.llm

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object MediaPipeGenAiLoadGate {
    private val mutex = Mutex()

    suspend fun <T> runExclusive(block: suspend () -> T): T = mutex.withLock {
        block()
    }
}
