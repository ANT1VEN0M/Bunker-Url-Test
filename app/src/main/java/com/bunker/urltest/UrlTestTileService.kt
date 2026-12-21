package com.bunker.urltest

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class UrlTestTileService : TileService() {

    override fun onClick() {
        super.onClick()
        val active = UrlTestMonitorService.isMonitoring(this)
        if (active) {
            UrlTestMonitorService.setMonitoring(this, false)
            UrlTestMonitorService.stop(this)
        } else {
            UrlTestMonitorService.start(this)
        }
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val active = UrlTestMonitorService.isMonitoring(this)
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (active) getString(R.string.tile_active) else getString(R.string.tile_label)
            updateTile()
        }
    }
}
