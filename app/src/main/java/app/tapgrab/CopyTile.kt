package app.tapgrab

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class CopyTile : TileService() {
    override fun onStartListening() = show()

    private fun show() {
        val ready = CopyService.instance != null
        val on = ready && Prefs(this).on
        qsTile?.apply {
            state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (on) "On" else if (ready) "Off" else "Set up"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        val s = CopyService.instance
        if (s != null) {
            val on = !Prefs(this).on
            s.setOn(on)
            show()
            if (on) s.captureBehindShade()
            return
        }
        // Not set up yet: open the setup screen.
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(i)
    }
}
