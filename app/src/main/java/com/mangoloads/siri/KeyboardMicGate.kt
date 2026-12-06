package com.mangoloads.siri

import java.util.concurrent.CountDownLatch

/** In-process reservation for the currently running wake service.
 * No speech, user identity or persisted lease. Monotonic expiry recovers a dead keyboard.
 * An acknowledgement is possible only after the existing wake reservation is released. */
internal class KeyboardMicGate {
    data class Grant(val wakeRelease: CountDownLatch?)
    private data class Lease(val uid: Int, val token: String, val expires: Long)
    private var keyboard: Lease? = null
    private var wake: CountDownLatch? = null

    private fun active(now: Long): Lease? {
        if (keyboard?.let { now >= it.expires } == true) keyboard = null
        return keyboard
    }
    @Synchronized fun begin(uid: Int, token: String, now: Long): Grant? {
        val previous = active(now)
        if (previous != null && (previous.uid != uid || previous.token != token)) return null
        keyboard = Lease(uid, token, now + LEASE_MS)
        return Grant(wake)
    }
    @Synchronized fun renew(uid: Int, token: String, now: Long): Boolean {
        val lease = active(now) ?: return false
        if (lease.uid != uid || lease.token != token) return false
        keyboard = lease.copy(expires = now + LEASE_MS)
        return true
    }
    @Synchronized fun end(uid: Int, token: String): Boolean {
        val lease = keyboard ?: return false
        if (lease.uid != uid || lease.token != token) return false
        keyboard = null
        return true
    }
    @Synchronized fun owns(uid: Int, token: String, now: Long): Boolean =
        active(now)?.let { it.uid == uid && it.token == token } == true
    @Synchronized fun remaining(now: Long): Long = active(now)?.let { it.expires - now } ?: 0L
    @Synchronized fun reserveWake(now: Long): Boolean {
        if (active(now) != null || wake != null) return false
        wake = CountDownLatch(1)
        return true
    }
    @Synchronized fun releaseWake() {
        wake?.countDown()
        wake = null
    }
    companion object {
        const val LEASE_MS = 8_000L
        const val ACK = 210
        const val BUSY = 211
        const val DENIED = 212
        const val BOARD = "com.mangoloads.board"
        const val BEGIN = "com.mangoloads.siri.MIC_BEGIN"
        const val RENEW = "com.mangoloads.siri.MIC_RENEW"
        const val END = "com.mangoloads.siri.MIC_END"
        fun tokenValid(value: String) = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(value)
        fun fresh(issued: Long, now: Long) = issued >= 0 && now >= issued && now - issued <= 2_500L
    }
}
