package com.rappel.app.triggers

import android.annotation.SuppressLint
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.rappel.app.R
import com.rappel.app.capture.CaptureLauncher

/** Tuile des réglages rapides « Dicter » : on déroule le volet, on touche, on parle. */
class CaptureTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_label)
            if (Build.VERSION.SDK_INT >= 29) subtitle = getString(R.string.app_name)
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // ancienne méthode utilisée seulement avant Android 14
    override fun onClick() {
        super.onClick()
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(CaptureLauncher.pendingIntent(this, CaptureLauncher.SRC_TILE, 7))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(CaptureLauncher.intent(this, CaptureLauncher.SRC_TILE))
        }
    }
}
