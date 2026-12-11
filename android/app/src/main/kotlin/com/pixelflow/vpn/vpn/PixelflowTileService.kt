package com.pixelflow.vpn.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixelflow.vpn.MainActivity
import com.pixelflow.vpn.PixelflowApp
import com.pixelflow.vpn.model.CoreState

class PixelflowTileService : TileService() {

    companion object {
        fun requestTileRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, PixelflowTileService::class.java),
                )
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val state = PixelflowVpnService.status.value.state
        if (state == CoreState.CONNECTED || state == CoreState.CONNECTING) {
            PixelflowVpnService.stopVpn(this)
        } else {
            val prepare = VpnService.prepare(this)
            val app = application as PixelflowApp
            if (prepare != null || app.repository.getActiveServer() == null) {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(
                        android.app.PendingIntent.getActivity(
                            this,
                            0,
                            launch,
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
                        )
                    )
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(launch)
                }
            } else {
                PixelflowVpnService.startVpn(this)
            }
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val status = PixelflowVpnService.status.value
        val activeNode = (application as PixelflowApp).repository.getActiveServer()
        tile.state = when (status.state) {
            CoreState.CONNECTED, CoreState.CONNECTING -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "Pixelflow"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (status.state) {
                CoreState.CONNECTED -> activeNode?.name ?: "Защищено"
                CoreState.CONNECTING -> "Подключение..."
                else -> activeNode?.name ?: "Отключено"
            }
        }
        tile.updateTile()
    }
}
