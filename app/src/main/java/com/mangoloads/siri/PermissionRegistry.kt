package com.mangoloads.siri

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.voice.VoiceInteractionService

/** Permission is a prerequisite, not proof of working audio or command execution. */
internal enum class AccessState(val label: String) {
    GRANTED("Allowed"),
    REQUESTABLE("Not allowed"),
    SETTINGS_REQUIRED("Open settings"),
    INACTIVE("Selected, service inactive"),
    UNAVAILABLE("Unavailable")
}

internal enum class FridayCapability(val title: String, val optional: Boolean, val setupStep: Int) {
    MICROPHONE("Microphone", false, 1),
    ASSISTANT("Default assistant", true, 2),
    NOTIFICATIONS("Notifications", true, 3),
    EXACT_ALARMS("Precise timer alerts", true, 5),
    WRITE_SETTINGS("Device settings controls", true, 6),
    MEDIA("Media-session access", true, 7)
}

internal data class PermissionSnapshot(
    val states: Map<FridayCapability, AccessState>,
    val assistantRoleHeld: Boolean
) {
    fun granted(capability: FridayCapability) = states[capability] == AccessState.GRANTED

    fun completedSetupSteps(): Set<Int> = FridayCapability.entries
        .filter(::granted).map { it.setupStep }.toSet()

    fun summary(): String = FridayCapability.entries.joinToString("\n") {
        "${it.title}: ${states[it]?.label ?: AccessState.UNAVAILABLE.label}"
    }
}

/** Centralized live OS queries. Never persists grants or infers them from Activity result codes. */
internal class PermissionRegistry(private val activity: Activity, private val asked: (String) -> Boolean) {
    fun runtime(permission: String): AccessState = safe(AccessState.UNAVAILABLE) {
        runtimeState(activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED,
            asked(permission), activity.shouldShowRequestPermissionRationale(permission))
    }

    fun assistantRoleHeld() = safe(false) {
        activity.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
    }

    fun assistantActive() = safe(false) {
        VoiceInteractionService.isActiveService(activity, ComponentName(activity, FridayAssistantService::class.java))
    }

    fun snapshot(): PermissionSnapshot {
        val roleHeld = assistantRoleHeld()
        val active = assistantActive()
        val roleAvailable = safe(false) {
            activity.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true
        }
        return PermissionSnapshot(mapOf(
            FridayCapability.MICROPHONE to runtime(Manifest.permission.RECORD_AUDIO),
            FridayCapability.ASSISTANT to when {
                active -> AccessState.GRANTED
                roleHeld -> AccessState.INACTIVE
                roleAvailable -> AccessState.SETTINGS_REQUIRED
                // The public Settings routes may still work on an OEM without the role API.
                else -> AccessState.SETTINGS_REQUIRED
            },
            FridayCapability.NOTIFICATIONS to safe(AccessState.UNAVAILABLE) {
                val runtime = runtime(Manifest.permission.POST_NOTIFICATIONS)
                val manager = activity.getSystemService(NotificationManager::class.java)
                when {
                    manager == null -> AccessState.UNAVAILABLE
                    runtime != AccessState.GRANTED -> runtime
                    manager.areNotificationsEnabled() -> AccessState.GRANTED
                    else -> AccessState.SETTINGS_REQUIRED
                }
            },
            FridayCapability.EXACT_ALARMS to safe(AccessState.UNAVAILABLE) {
                activity.getSystemService(AlarmManager::class.java)?.let {
                    if (it.canScheduleExactAlarms()) AccessState.GRANTED else AccessState.SETTINGS_REQUIRED
                } ?: AccessState.UNAVAILABLE
            },
            FridayCapability.WRITE_SETTINGS to safe(AccessState.UNAVAILABLE) {
                if (Settings.System.canWrite(activity)) AccessState.GRANTED else AccessState.SETTINGS_REQUIRED
            },
            FridayCapability.MEDIA to safe(AccessState.UNAVAILABLE) {
                activity.getSystemService(NotificationManager::class.java)?.let {
                    if (it.isNotificationListenerAccessGranted(ComponentName(activity, FridayMediaSessionAccess::class.java)))
                        AccessState.GRANTED else AccessState.SETTINGS_REQUIRED
                } ?: AccessState.UNAVAILABLE
            }
        ), roleHeld)
    }

    private fun <T> safe(fallback: T, read: () -> T): T =
        try { read() } catch (_: RuntimeException) { fallback }

    companion object {
        fun runtimeState(granted: Boolean, asked: Boolean, rationale: Boolean): AccessState = when {
            granted -> AccessState.GRANTED
            asked && !rationale -> AccessState.SETTINGS_REQUIRED
            else -> AccessState.REQUESTABLE
        }
    }
}
