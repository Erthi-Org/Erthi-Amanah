package com.erthi.amanah.data.security

/** Uses Android elapsed time supplied by the caller. Process recreation starts a new instance. */
internal class SessionExpiry(private val timeoutMs: Long) {
    private var deadline: Long? = null

    fun start(now: Long) {
        deadline = now + timeoutMs
    }

    fun remaining(now: Long): Long = (deadline?.minus(now) ?: 0L).coerceAtLeast(0L)

    fun renew(now: Long): Boolean {
        if (remaining(now) == 0L) return false
        start(now)
        return true
    }

    fun clear() {
        deadline = null
    }
}
