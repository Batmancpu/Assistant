package com.mangoloads.siri

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager
import java.util.Locale

internal class NativeControls(private val activity: Activity) {
    fun request(command: NativeCommand): CommandHandoffReceipt {
        val target = when (command) {
            is NativeCommand.Communication, is NativeCommand.Cancel, is NativeCommand.Calculation,
            is NativeCommand.Timer, NativeCommand.TimerQuery, is NativeCommand.TimerEdit, is NativeCommand.Device, is NativeCommand.ReminderDraft -> null
            is NativeCommand.Launch -> resolveLauncher(command.app)
            is NativeCommand.OpenSettings -> systemSettings(when (command.destination) {
                SettingsPage.MAIN -> Settings.ACTION_SETTINGS
                SettingsPage.BATTERY -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                SettingsPage.WIFI -> Settings.ACTION_WIFI_SETTINGS
                SettingsPage.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
                SettingsPage.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
            })
            is NativeCommand.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        } ?: return CommandHandoffReceipt(HandoffState.UNAVAILABLE, "App unavailable or ambiguous")
        return try {
            activity.startActivity(target)
            CommandHandoffReceipt(HandoffState.STARTED, "Handoff requested")
        } catch (_: ActivityNotFoundException) {
            CommandHandoffReceipt(HandoffState.UNAVAILABLE, "No installed app supports this handoff")
        } catch (_: SecurityException) {
            CommandHandoffReceipt(HandoffState.DENIED, "Android denied this handoff")
        } catch (_: RuntimeException) {
            CommandHandoffReceipt(HandoffState.FAILED, "Android could not open the requested destination")
        }
    }

    private fun systemSettings(action: String): Intent? {
        val app = try {
            activity.packageManager.getApplicationInfo("com.android.settings", PackageManager.ApplicationInfoFlags.of(0))
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val trusted = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        if (app.flags and trusted == 0) return null
        return Intent(action).setPackage(app.packageName)
    }

    private fun resolveLauncher(name: String): Intent? {
        val pm = activity.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val allowedPackages = when (name) {
            "whatsapp" -> setOf("com.whatsapp")
            "files" -> setOf("com.android.documentsui", "com.google.android.documentsui")
            "phone" -> setOfNotNull(activity.getSystemService(TelecomManager::class.java)?.defaultDialerPackage)
            else -> null
        }
        val candidates = pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))
            .filter { entry ->
                val info = entry.activityInfo
                info.exported && info.enabled && if (allowedPackages != null) {
                    info.packageName in allowedPackages
                } else {
                    entry.loadLabel(pm).toString().trim().lowercase(Locale.ROOT) == name
                }
            }.map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }.distinct()
        val selected = candidates.singleOrNull()
        if (selected != null) return query.setComponent(selected)
        if (candidates.isEmpty() || candidates.size > 12) return null
        // Never silently choose between matching labels. Android presents explicit choices.
        val intents = candidates.map { Intent(query).setComponent(it) }
        return Intent.createChooser(intents.first(), "Choose app").putExtra(Intent.EXTRA_INITIAL_INTENTS, intents.drop(1).toTypedArray())
    }
}
