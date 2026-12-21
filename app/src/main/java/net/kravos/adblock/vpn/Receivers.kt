package net.kravos.adblock.vpn

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import net.kravos.adblock.App
import net.kravos.adblock.ui.MainActivity

/** Restores the shield after boot or after the app is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext as App
        val wanted = app.prefs.vpnWanted.value
        val consent = VpnService.prepare(ctx) == null
        android.util.Log.i(net.kravos.adblock.data.Http.TAG, "boot: action=${intent.action} autoStart=${app.prefs.autoStart.value} wanted=$wanted consent=$consent")
        if (!app.prefs.autoStart.value || !wanted) return
        if (!consent) { askToReenable(ctx); return }
        runCatching { ShieldService.start(ctx) }.onFailure { android.util.Log.w(net.kravos.adblock.data.Http.TAG, "boot start failed", it) }
    }
}

/** The system forgot the VPN permission (rare, e.g. after a hard power-off): ask the user with one tap. */
private fun askToReenable(ctx: Context) {
    val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("restore") == null) {
        nm.createNotificationChannel(android.app.NotificationChannel("restore", "Ponovno uključivanje", android.app.NotificationManager.IMPORTANCE_DEFAULT))
    }
    val pi = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
    val n = android.app.Notification.Builder(ctx, "restore")
        .setSmallIcon(net.kravos.adblock.R.drawable.ic_tile)
        .setContentTitle("Štit je isključen")
        .setContentText("Dodirni da ponovo uključiš blokiranje reklama.")
        .setContentIntent(pi).setAutoCancel(true).build()
    runCatching { nm.notify(7, n) }
}

/** Quick Settings tile (phones/tablets). */
class ShieldTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (ShieldService.running.value) {
            ShieldService.stop(this)
        } else if (VpnService.prepare(this) == null) {
            ShieldService.start(this)
        } else {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(i)
            }
        }
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (ShieldService.running.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Štit"
        t.updateTile()
    }
}
