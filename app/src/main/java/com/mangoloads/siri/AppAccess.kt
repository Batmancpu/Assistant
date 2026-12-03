package com.mangoloads.siri

/** Activity-local biometric state. Never persisted across Activity instances. */
internal class AppAccess {
    private var pending: Any? = null
    var unlocked = false
        private set

    fun begin(): Any? {
        if (unlocked || pending != null) return null
        return Any().also { pending = it }
    }

    fun finish(attempt: Any, success: Boolean): Boolean {
        if (attempt !== pending) return false
        pending = null
        unlocked = success
        return true
    }

    fun lock() {
        pending = null
        unlocked = false
    }
}
