package com.pixelflow.vpn.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.CoreAssetsStatus
import com.pixelflow.vpn.model.InstalledAppInfo
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.SubscriptionGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import libv2ray.Libv2ray
import java.io.File
import java.util.UUID

class AppRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val mutex = Mutex()
    private val storeFile = File(context.filesDir, "pixelflow_state.json")
    val assetsDir: File = File(context.filesDir, "assets").apply { mkdirs() }

    private val _store = MutableStateFlow(loadInitialStore())
    val store: StateFlow<PersistedStore> = _store.asStateFlow()

    private fun loadInitialStore(): PersistedStore {
        if (!storeFile.isFile) return PersistedStore()
        return runCatching {
            json.decodeFromString(PersistedStore.serializer(), storeFile.readText())
        }.getOrElse {
            LogBuffer.warn("Failed to read saved store, resetting defaults: ${it.message}")
            PersistedStore()
        }
    }

    suspend fun updateStore(transform: (PersistedStore) -> PersistedStore): PersistedStore {
        return mutex.withLock {
            val next = transform(_store.value)
            _store.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(context.filesDir, "pixelflow_state.json.tmp")
                tmp.writeText(json.encodeToString(PersistedStore.serializer(), next))
                tmp.renameTo(storeFile)
            }
            next
        }
    }

    suspend fun updateConfig(transform: (AppConfig) -> AppConfig): AppConfig {
        return updateStore { it.copy(config = transform(it.config)) }.config
    }

    fun getCurrentStore(): PersistedStore = _store.value

    fun getActiveServer(): ServerNode? {
        val current = _store.value
        val activeId = current.config.activeServerId
        return current.servers.firstOrNull { it.id == activeId } ?: current.servers.firstOrNull()
    }

    suspend fun seedBundledGeoAssetsIfNeeded() = withContext(Dispatchers.IO) {
        for (name in listOf("geoip.dat", "geosite.dat")) {
            val dest = File(assetsDir, name)
            if (!dest.isFile || dest.length() == 0L) {
                runCatching {
                    context.assets.open(name).use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                }.onFailure {
                    LogBuffer.warn("Failed to copy $name from assets: ${it.message}")
                }
            }
        }
    }

    fun getAssetsStatus(): CoreAssetsStatus {
        val ver = runCatching { Libv2ray.checkVersionX() }.getOrNull()
        return CoreAssetsStatus(
            xrayVersion = ver,
            geoIpInstalled = File(assetsDir, "geoip.dat").isFile,
            geoSiteInstalled = File(assetsDir, "geosite.dat").isFile,
        )
    }

    @SuppressLint("HardwareIds")
    fun getSystemAndroidId(): String {
        val aid = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        return aid.ifBlank { "pixelflow-android-device" }
    }

    fun generateRandomHwid(): String = UUID.randomUUID().toString().replace("-", "").uppercase()

    suspend fun listInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        apps.asSequence()
            .filter { it.packageName != selfPkg }
            .map { appInfo ->
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                    .getOrDefault(appInfo.packageName)
                InstalledAppInfo(
                    packageName = appInfo.packageName,
                    label = label,
                    isSystem = isSystem,
                )
            }
            .sortedWith(compareBy<InstalledAppInfo> { it.isSystem }.thenBy { it.label.lowercase() })
            .toList()
    }

    suspend fun upsertSubscription(
        group: SubscriptionGroup,
        nodes: List<ServerNode>,
    ) {
        updateStore { cur ->
            val filteredServers = cur.servers.filterNot { it.subscriptionId == group.id } + nodes
            val existingIdx = cur.subscriptions.indexOfFirst { it.id == group.id }
            val nextSubs = if (existingIdx >= 0) {
                cur.subscriptions.toMutableList().apply { set(existingIdx, group) }
            } else {
                cur.subscriptions + group
            }
            val activeId = cur.config.activeServerId?.takeIf { id ->
                filteredServers.any { it.id == id }
            } ?: filteredServers.firstOrNull()?.id
            cur.copy(
                config = cur.config.copy(activeServerId = activeId),
                servers = filteredServers,
                subscriptions = nextSubs,
            )
        }
    }
}
