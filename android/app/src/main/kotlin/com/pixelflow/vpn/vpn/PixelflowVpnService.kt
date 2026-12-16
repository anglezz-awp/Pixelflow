package com.pixelflow.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.pixelflow.vpn.MainActivity
import com.pixelflow.vpn.PixelflowApp
import com.pixelflow.vpn.R
import com.pixelflow.vpn.core.XrayConfigGenerator
import com.pixelflow.vpn.data.LogBuffer
import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.CoreState
import com.pixelflow.vpn.model.CoreStatus
import com.pixelflow.vpn.model.ProxyMode
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.SplitTunnelMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.amnezia.awg.hevtunnel.TProxyService
import java.io.File

class PixelflowVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.pixelflow.vpn.ACTION_START"
        const val ACTION_STOP = "com.pixelflow.vpn.ACTION_STOP"
        private const val CHANNEL_ID = "pixelflow_vpn_channel"
        private const val NOTIFICATION_ID = 1001

        private val _status = MutableStateFlow(CoreStatus())
        val status: StateFlow<CoreStatus> = _status.asStateFlow()

        @Volatile
        private var activeController: CoreController? = null

        fun startVpn(context: Context) {
            val intent = Intent(context, PixelflowVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopVpn(context: Context) {
            val intent = Intent(context, PixelflowVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        /**
         * Queried ONLY when HomeScreen is visible in foreground to save battery.
         * Returns Pair(upDeltaBytes, downDeltaBytes) since last call.
         */
        fun queryTrafficDelta(): Pair<Long, Long> {
            val ctrl = activeController ?: return 0L to 0L
            if (!ctrl.isRunning) return 0L to 0L
            val raw = runCatching { ctrl.queryAllOutboundTrafficStats() }.getOrNull().orEmpty()
            if (raw.isBlank()) return 0L to 0L
            var up = 0L
            var down = 0L
            for (part in raw.split(';')) {
                if (part.isBlank()) continue
                val cols = part.split(',')
                if (cols.size >= 3) {
                    val tag = cols[0]
                    if (tag == "direct" || tag == "block" || tag == "dns-out") continue
                    val dir = cols[1]
                    val value = cols[2].toLongOrNull() ?: 0L
                    if (dir == "uplink") up += value
                    else if (dir == "downlink") down += value
                }
            }
            return up to down
        }

        fun updateErrorStatus(message: String) {
            _status.value = _status.value.copy(
                state = CoreState.ERROR,
                lastError = message,
                startedAtEpochSec = null,
            )
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startStopJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunRunning = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                startStopJob?.cancel()
                startStopJob = serviceScope.launch {
                    stopCoreInternal()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val repo = (application as PixelflowApp).repository
                val store = repo.getCurrentStore()
                val node = repo.getActiveServer()
                if (node == null) {
                    LogBuffer.error("Нет выбранного сервера для подключения")
                    updateErrorStatus("Выберите сервер перед подключением")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat(buildNotification("Подключение к ${node.name}..."))
                startStopJob?.cancel()
                startStopJob = serviceScope.launch {
                    startCoreInternal(store.config, node)
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        LogBuffer.warn("Системное разрешение VPN отозвано")
        serviceScope.launch {
            stopCoreInternal()
            stopSelf()
        }
    }

    override fun onDestroy() {
        startStopJob?.cancel()
        stopCoreSyncBestEffort()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun startCoreInternal(config: AppConfig, node: ServerNode) {
        stopCoreInternal(resetStatus = false)

        val repo = (application as PixelflowApp).repository
        repo.seedBundledGeoAssetsIfNeeded()
        val version = runCatching { Libv2ray.checkVersionX() }.getOrNull()

        _status.value = CoreStatus(
            state = CoreState.CONNECTING,
            activeServerId = node.id,
            proxyMode = config.proxyMode,
            coreVersion = version,
            startedAtEpochSec = null,
            lastError = null,
        )

        try {
            Libv2ray.initCoreEnv(repo.assetsDir.absolutePath, "")
            val xrayConfigJson = XrayConfigGenerator.generateJsonString(config, node, repo.assetsDir)
            LogBuffer.info("[Core] Запуск Xray-core (${node.protocol.displayName()} • ${node.name})")

            val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long {
                    LogBuffer.info("[Core] Xray-core запущен")
                    return 0L
                }

                override fun shutdown(): Long {
                    LogBuffer.info("[Core] Xray-core остановлен")
                    return 0L
                }

                override fun onEmitStatus(p0: Long, p1: String?): Long {
                    if (!p1.isNullOrBlank()) {
                        LogBuffer.info("[Core] $p1")
                    }
                    return 0L
                }
            })

            activeController = controller
            controller.startLoop(xrayConfigJson, 0)

            if (config.proxyMode == ProxyMode.VPN_TUN) {
                val fd = establishTunInterface(config)
                tunInterface = fd
                val ymlFile = writeHevTunConfig(config)
                TProxyService.TProxyStartService(ymlFile.absolutePath, fd.fd)
                tunRunning = true
                LogBuffer.info("[TUN] Интерфейс активен (MTU=${config.tunMtu})")
            } else {
                LogBuffer.info("[Proxy] Локальный прокси SOCKS5:${config.mixedPort} HTTP:${config.httpPort}")
            }

            _status.value = CoreStatus(
                state = CoreState.CONNECTED,
                activeServerId = node.id,
                proxyMode = config.proxyMode,
                coreVersion = version,
                startedAtEpochSec = System.currentTimeMillis() / 1000L,
                lastError = null,
            )
            updateNotification("Защищено • ${node.name}")
            PixelflowTileService.requestTileRefresh(this)
        } catch (t: Throwable) {
            val msg = t.message ?: "Неизвестная ошибка запуска"
            LogBuffer.error("[Core] Ошибка: $msg")
            stopCoreSyncBestEffort()
            _status.value = CoreStatus(
                state = CoreState.ERROR,
                activeServerId = node.id,
                proxyMode = config.proxyMode,
                coreVersion = version,
                startedAtEpochSec = null,
                lastError = msg,
            )
            PixelflowTileService.requestTileRefresh(this)
            stopSelf()
        }
    }

    private fun establishTunInterface(config: AppConfig): ParcelFileDescriptor {
        val builder = Builder()
            .setSession("Pixelflow")
            .setMtu(config.tunMtu)
            .addAddress("172.19.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")

        if (config.enableIpv6) {
            builder.addAddress("fdfe:dcba:9876::1", 126)
            builder.addRoute("::", 0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        applySplitTunneling(builder, config)

        return builder.establish()
            ?: throw IllegalStateException("Не удалось создать TUN-интерфейс (разрешение не выдано)")
    }

    private fun applySplitTunneling(builder: Builder, config: AppConfig) {
        val st = config.splitTunneling
        val ownPackage = packageName
        // Чистим дубли, пустые значения, собственный пакет и уже удалённые приложения:
        // addAllowedApplication/addDisallowedApplication бросают NameNotFoundException для неизвестных пакетов.
        val selected = st.packages.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != ownPackage }
            .distinct()
            .filter { isPackageInstalled(it) }
            .toList()

        when (st.mode) {
            SplitTunnelMode.DISABLED -> {
                // Собственное приложение всегда вне туннеля, чтобы не зациклить трафик.
                runCatching { builder.addDisallowedApplication(ownPackage) }
                    .onFailure { LogBuffer.warn("[SplitTunnel] Не удалось исключить $ownPackage: ${it.message}") }
                LogBuffer.info("[SplitTunnel] Выключен: VPN для всех приложений")
            }
            SplitTunnelMode.EXCLUDE_SELECTED -> {
                // Чёрный список: выбранные приложения идут в обход VPN.
                // Используется только addDisallowedApplication (не смешиваем с addAllowedApplication).
                runCatching { builder.addDisallowedApplication(ownPackage) }
                selected.forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                        .onFailure { LogBuffer.warn("[SplitTunnel] Не удалось исключить $pkg: ${it.message}") }
                }
                LogBuffer.info("[SplitTunnel] Чёрный список: ${selected.size} прил. в обход VPN")
            }
            SplitTunnelMode.INCLUDE_ONLY_SELECTED -> {
                // Белый список: только выбранные приложения идут через VPN.
                if (selected.isEmpty()) {
                    runCatching { builder.addDisallowedApplication(ownPackage) }
                    LogBuffer.warn("[SplitTunnel] Белый список пуст — VPN применяется ко всем приложениям")
                } else {
                    selected.forEach { pkg ->
                        runCatching { builder.addAllowedApplication(pkg) }
                            .onFailure { LogBuffer.warn("[SplitTunnel] Не удалось добавить $pkg в белый список: ${it.message}") }
                    }
                    LogBuffer.info("[SplitTunnel] Белый список: ${selected.size} прил. через VPN")
                }
            }
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean = runCatching {
        packageManager.getApplicationInfo(pkg, 0)
        true
    }.getOrDefault(false)

    private fun writeHevTunConfig(config: AppConfig): File {
        val yml = buildString {
            appendLine("tunnel:")
            appendLine("  name: tun0")
            appendLine("  mtu: ${config.tunMtu}")
            appendLine("  multi-queue: false")
            appendLine("  ipv4: 172.19.0.1")
            if (config.enableIpv6) {
                appendLine("  ipv6: 'fdfe:dcba:9876::1'")
            }
            appendLine("socks5:")
            appendLine("  port: ${config.mixedPort}")
            appendLine("  address: 127.0.0.1")
            appendLine("  udp: 'udp'")
            appendLine("misc:")
            appendLine("  task-stack-size: 81920")
            appendLine("  log-level: warn")
        }
        return File(filesDir, "hev_tun.yml").apply { writeText(yml) }
    }

    private fun stopCoreInternal(resetStatus: Boolean = true) {
        if (resetStatus) {
            _status.value = _status.value.copy(state = CoreState.DISCONNECTING)
        }
        stopCoreSyncBestEffort()
        if (resetStatus) {
            _status.value = CoreStatus(
                state = CoreState.DISCONNECTED,
                activeServerId = _status.value.activeServerId,
                proxyMode = _status.value.proxyMode,
                coreVersion = _status.value.coreVersion,
                startedAtEpochSec = null,
                lastError = null,
            )
            PixelflowTileService.requestTileRefresh(this)
        }
    }

    private fun stopCoreSyncBestEffort() {
        if (tunRunning) {
            runCatching { TProxyService.TProxyStopService() }
            tunRunning = false
        }
        runCatching { tunInterface?.close() }
        tunInterface = null

        val ctrl = activeController
        activeController = null
        if (ctrl != null) {
            runCatching {
                if (ctrl.isRunning) ctrl.stopLoop()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pixelflow VPN",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Статус VPN-подключения Pixelflow"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PixelflowVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_shield)
            .setContentTitle("Pixelflow")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "Отключить", stopIntent)
            .build()
    }
}
