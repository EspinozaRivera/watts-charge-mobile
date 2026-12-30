package com.wattscharge.app.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.wattscharge.app.R
import com.wattscharge.app.data.ChargingPreferences

/**
 * Quick Settings tile allowing the user to enable/disable the charging wattage indicator
 * directly from the Android notification shade.
 */
class WattsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = ChargingPreferences(this)
        ChargingMonitorController.setMonitoringEnabled(this, !prefs.isMonitoringEnabled)
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val enabled = ChargingPreferences(this).isMonitoringEnabled
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        tile.updateTile()
    }
}
