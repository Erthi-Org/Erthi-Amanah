package com.erthi.amanah

import com.erthi.amanah.data.security.SessionExpiry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionExpiryTest {
    @Test
    fun interactionRenewsOnlyAnActiveSession() {
        val session = SessionExpiry(5_000)
        assertFalse(session.renew(0))
        session.start(100)
        assertTrue(session.renew(5_099))
        assertEquals(5_000L, session.remaining(5_099))
        assertFalse(session.renew(10_099))
        assertEquals(0L, session.remaining(10_100))
    }

    @Test
    fun explicitLockDiscardsTheElapsedDeadline() {
        val session = SessionExpiry(5_000)
        session.start(100)
        session.clear()
        assertFalse(session.renew(101))
    }
}
