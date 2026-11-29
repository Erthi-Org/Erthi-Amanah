package com.erthi.amanah.data.backup

import java.io.DataInputStream
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException

/** A cancellation request before commit must win or lose atomically. */
internal class RestoreCancellation {
    private enum class State { ACTIVE, REQUESTED, COMMITTING }

    private val state = AtomicReference(State.ACTIVE)

    fun request() {
        state.compareAndSet(State.ACTIVE, State.REQUESTED)
    }

    fun check() {
        if (state.get() == State.REQUESTED) throw RestoreCancelled()
    }

    fun beginCommit() {
        if (!state.compareAndSet(State.ACTIVE, State.COMMITTING)) throw RestoreCancelled()
    }

    fun reading(input: DataInputStream): DataInputStream = DataInputStream(object : FilterInputStream(input) {
        override fun read(): Int {
            check()
            return super.read()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check()
            return super.read(buffer, offset, length)
        }
    })
}

internal class RestoreCancelled : CancellationException("Restore cancelled before commit")
