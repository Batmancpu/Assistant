package com.mangoloads.siri

/** Foreground operations require an unlocked Android device, not an app credential. */
internal object ForegroundAccess {
    fun allowed(visible: Boolean, deviceLocked: Boolean?): Boolean = visible && deviceLocked == false
}
