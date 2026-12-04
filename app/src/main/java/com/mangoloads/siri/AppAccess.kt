package com.mangoloads.siri

/** Activity-local biometric state. Never persisted across Activity instances. */
internal class AppAccess {
    private var pending: Any? = null
    private var awaySince: Long? = null
    var unlocked = false
        private set

    fun begin(): Any? {
        if (unlocked || pending != null) return null
        return Any().also { pending = it }
    }

    fun finish(attempt: Any, success: Boolean): Boolean {
        if (attempt !== pending) return false
        pending = null
        awaySince = null
        unlocked = success
        return true
    }

    // Permission dialogs and Settings temporarily take focus. No capture is authorized while away.
    fun background(now: Long) {
        pending = null
        if (unlocked && awaySince == null) awaySince = now
    }

    fun foreground(now: Long, deviceUnlocked: Boolean) {
        val away = awaySince
        if (!deviceUnlocked || away != null && (now < away || now - away >= 60_000L)) lock()
        awaySince = null
    }

    fun lock() {
        pending = null
        awaySince = null
        unlocked = false
    }
}
