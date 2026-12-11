package com.pixelflow.vpn.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.pixelflow.vpn.PixelflowApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? PixelflowApp ?: return
        val store = app.repository.getCurrentStore()
        if (!store.config.autoConnectOnBoot) return
        if (app.repository.getActiveServer() == null) return
        if (VpnService.prepare(context) == null) {
            PixelflowVpnService.startVpn(context)
        }
    }
}
