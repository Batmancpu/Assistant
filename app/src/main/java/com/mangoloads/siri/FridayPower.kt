package com.mangoloads.siri

import android.content.Context
import android.content.SharedPreferences
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

internal class FridayPower(context: Context) {
    private val preferences = context.getSharedPreferences("friday-power", Context.MODE_PRIVATE)
    val enabled: Boolean get() = preferences.getBoolean("manual-enabled", true)

    fun setEnabled(enabled: Boolean): Boolean =
        preferences.edit().putBoolean("manual-enabled", enabled).commit()

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.registerOnSharedPreferenceChangeListener(listener)

    fun stopListening(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
}

class FridayTileService : TileService() {
    private val power by lazy { FridayPower(this) }

    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        if (power.enabled) {
            update(power.setEnabled(false))
        } else if (isLocked) {
            unlockAndRun { update(power.setEnabled(true)) }
        } else {
            update(power.setEnabled(true))
        }
    }

    private fun update(persisted: Boolean = true) {
        qsTile?.apply {
            label = "Friday"
            subtitle = when {
                !persisted -> "Could not save state"
                power.enabled -> "Manual listening allowed"
                else -> "Off"
            }
            state = if (power.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
