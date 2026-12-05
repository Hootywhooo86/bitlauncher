package com.hootywhooo86.bitlauncher

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** A Quick Settings tile for "All sounds": mute or unmute bitlauncher from anywhere. */
class SoundTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        show()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        val on = !Toggles.on(prefs, Toggles.SOUND)
        prefs.setToggle(Toggles.SOUND, on)
        if (!on) Sounds.stopAll()
        prefs.touch()
        show()
    }

    private fun show() {
        val tile = qsTile ?: return
        val on = Toggles.on(Prefs(this), Toggles.SOUND)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Launcher sounds"
        if (android.os.Build.VERSION.SDK_INT >= 29) tile.subtitle = if (on) "On" else "Off"
        tile.updateTile()
    }

    companion object {
        /** Settings changed the switch: ask Android to redraw the tile. */
        fun refresh(context: Context) {
            try {
                requestListeningState(context, ComponentName(context, SoundTile::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
