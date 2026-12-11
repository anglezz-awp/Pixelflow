package com.pixelflow.vpn

import android.app.Application
import com.pixelflow.vpn.data.AppRepository
import com.pixelflow.vpn.data.NetworkManager

class PixelflowApp : Application() {
    lateinit var repository: AppRepository
        private set
    lateinit var networkManager: NetworkManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        networkManager = NetworkManager(repository)
    }
}
