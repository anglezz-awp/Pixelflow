package com.pixelflow.vpn.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Debug
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pixelflow.vpn.PixelflowApp
import com.pixelflow.vpn.core.ServerParser
import com.pixelflow.vpn.core.XrayConfigGenerator
import com.pixelflow.vpn.data.LogBuffer
import com.pixelflow.vpn.data.OperatorNoticeException
import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.CoreAssetsStatus
import com.pixelflow.vpn.model.CoreState
import com.pixelflow.vpn.model.CoreStatus
import com.pixelflow.vpn.model.DeviceSpoofConfig
import com.pixelflow.vpn.model.DeviceSpoofPreset
import com.pixelflow.vpn.model.DnsConfig
import com.pixelflow.vpn.model.InstalledAppInfo
import com.pixelflow.vpn.model.IpCheckResult
import com.pixelflow.vpn.model.NavTab
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.PingMethod
import com.pixelflow.vpn.model.ProxyMode
import com.pixelflow.vpn.model.RoutingPreset
import com.pixelflow.vpn.model.RoutingRule
import com.pixelflow.vpn.model.RuleAction
import com.pixelflow.vpn.model.RuleMatchType
import com.pixelflow.vpn.model.SplitTunnelMode
import com.pixelflow.vpn.model.ThemeConfig
import com.pixelflow.vpn.model.TrafficPoint
import com.pixelflow.vpn.model.TrafficStats
import com.pixelflow.vpn.vpn.PixelflowVpnService
import com.pixelflow.vpn.vpn.SubscriptionUpdateWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class MemoryMetrics(
    val sysUsedGb: Double = 0.0,
    val sysTotalGb: Double = 0.0,
    val appRamMb: Double = 0.0,
)

data class GeoDownloadState(
    val fileName: String,
    val progress: Float,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PixelflowApp
    private val repo = app.repository
    private val net = app.networkManager

    val store: StateFlow<PersistedStore> = repo.store
    val vpnStatus: StateFlow<CoreStatus> = PixelflowVpnService.status
    val logs = LogBuffer.logs

    private val _activeTab = MutableStateFlow(NavTab.HOME)
    val activeTab: StateFlow<NavTab> = _activeTab.asStateFlow()

    private val _selectedSubFilter = MutableStateFlow("all")
    val selectedSubFilter: StateFlow<String> = _selectedSubFilter.asStateFlow()

    private val _trafficStats = MutableStateFlow(TrafficStats())
    val trafficStats: StateFlow<TrafficStats> = _trafficStats.asStateFlow()

    private val _trafficHistory = MutableStateFlow<List<TrafficPoint>>(emptyList())
    val trafficHistory: StateFlow<List<TrafficPoint>> = _trafficHistory.asStateFlow()

    private val _sessionSec = MutableStateFlow(0L)
    val sessionSec: StateFlow<Long> = _sessionSec.asStateFlow()

    private val _memoryMetrics = MutableStateFlow(MemoryMetrics())
    val memoryMetrics: StateFlow<MemoryMetrics> = _memoryMetrics.asStateFlow()

    private val _ipInfo = MutableStateFlow<IpCheckResult?>(null)
    val ipInfo: StateFlow<IpCheckResult?> = _ipInfo.asStateFlow()

    private val _ipChecking = MutableStateFlow(false)
    val ipChecking: StateFlow<Boolean> = _ipChecking.asStateFlow()

    private val _pingingAll = MutableStateFlow(false)
    val pingingAll: StateFlow<Boolean> = _pingingAll.asStateFlow()

    private val _pingingActive = MutableStateFlow(false)
    val pingingActive: StateFlow<Boolean> = _pingingActive.asStateFlow()

    private val _assetsStatus = MutableStateFlow(repo.getAssetsStatus())
    val assetsStatus: StateFlow<CoreAssetsStatus> = _assetsStatus.asStateFlow()

    private val _geoDownload = MutableStateFlow<GeoDownloadState?>(null)
    val geoDownload: StateFlow<GeoDownloadState?> = _geoDownload.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _loadingApps = MutableStateFlow(false)
    val loadingApps: StateFlow<Boolean> = _loadingApps.asStateFlow()

    private val _configPreview = MutableStateFlow("")
    val configPreview: StateFlow<String> = _configPreview.asStateFlow()

    private val _snackbar = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbar: SharedFlow<String> = _snackbar.asSharedFlow()

    private var foregroundJob: Job? = null
    private var serverIpJob: Job? = null
    private var ipRequestGeneration = 0L

    init {
        viewModelScope.launch {
            repo.seedBundledGeoAssetsIfNeeded()
            _assetsStatus.value = repo.getAssetsStatus()
        }
        viewModelScope.launch {
            vpnStatus.collect { status ->
                if (status.state == CoreState.DISCONNECTED || status.state == CoreState.DISCONNECTING || status.state == CoreState.ERROR) {
                    serverIpJob?.cancel()
                    _ipInfo.value = null
                    _ipChecking.value = false
                }
            }
        }
    }

    fun selectTab(tab: NavTab) {
        _activeTab.value = tab
    }

    fun selectSubFilter(filter: String) {
        _selectedSubFilter.value = filter
    }

    fun showMessage(msg: String) {
        _snackbar.tryEmit(msg)
    }

    fun getSystemAndroidId(): String = repo.getSystemAndroidId()

    fun generateRandomHwid(): String = repo.generateRandomHwid()

    /**
     * Runs telemetry ONLY while UI is visible in foreground so battery drain is near zero when locked/minimized.
     */
    fun setForegroundActive(active: Boolean) {
        foregroundJob?.cancel()
        foregroundJob = null
        if (!active) return

        foregroundJob = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                val st = vpnStatus.value
                if (st.state == CoreState.CONNECTED) {
                    val (up, down) = withContext(Dispatchers.IO) {
                        PixelflowVpnService.queryTrafficDelta()
                    }
                    val prev = _trafficStats.value
                    _trafficStats.value = TrafficStats(
                        upBytesPerSec = up,
                        downBytesPerSec = down,
                        totalUpBytes = prev.totalUpBytes + up,
                        totalDownBytes = prev.totalDownBytes + down,
                    )
                    val hist = (_trafficHistory.value + TrafficPoint(up, down)).takeLast(45)
                    _trafficHistory.value = hist
                    val started = st.startedAtEpochSec
                    if (started != null) {
                        _sessionSec.value = (System.currentTimeMillis() / 1000L - started).coerceAtLeast(0L)
                    }
                } else {
                    if (_trafficStats.value.upBytesPerSec != 0L || _trafficStats.value.downBytesPerSec != 0L) {
                        _trafficStats.value = TrafficStats()
                        _sessionSec.value = 0L
                    }
                }

                if (_activeTab.value == NavTab.HOME && tick % 2 == 0) {
                    _memoryMetrics.value = readMemoryMetrics()
                }
                tick++
                delay(1000L)
            }
        }
    }

    private fun readMemoryMetrics(): MemoryMetrics {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        val totalGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0)
        val usedGb = ((mi.totalMem - mi.availMem).coerceAtLeast(0L)) / (1024.0 * 1024.0 * 1024.0)
        val javaUsed = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        val nativeUsed = Debug.getNativeHeapAllocatedSize()
        val appMb = (javaUsed + nativeUsed) / (1024.0 * 1024.0)
        return MemoryMetrics(
            sysUsedGb = usedGb,
            sysTotalGb = totalGb,
            appRamMb = appMb,
        )
    }

    fun resetTrafficCounters() {
        _trafficStats.value = TrafficStats()
        _trafficHistory.value = emptyList()
        _sessionSec.value = 0L
    }

    fun selectServer(serverId: String) {
        serverIpJob?.cancel()
        val generation = ++ipRequestGeneration
        _ipInfo.value = null
        viewModelScope.launch {
            repo.updateConfig { it.copy(activeServerId = serverId) }
            if (vpnStatus.value.state == CoreState.CONNECTED || vpnStatus.value.state == CoreState.CONNECTING) {
                PixelflowVpnService.startVpn(app)
                showMessage("Переключение сервера...")
                serverIpJob = viewModelScope.launch {
                    _ipChecking.value = true
                    try {
                        val connected = withTimeoutOrNull(30_000L) {
                            while (true) {
                                val status = vpnStatus.value
                                if (status.state == CoreState.CONNECTED && status.activeServerId == serverId) break
                                if (status.state == CoreState.DISCONNECTED || status.state == CoreState.ERROR) return@withTimeoutOrNull false
                                delay(200L)
                            }
                            true
                        } ?: false
                        if (!connected || generation != ipRequestGeneration) return@launch
                        val config = repo.getCurrentStore().config
                        val result = net.checkExternalIp(true, config.httpPort)
                        if (generation == ipRequestGeneration && vpnStatus.value.let {
                                it.state == CoreState.CONNECTED && it.activeServerId == serverId
                            }) _ipInfo.value = result
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        if (generation == ipRequestGeneration) showMessage("Не удалось проверить IP: ${t.message}")
                    } finally {
                        if (generation == ipRequestGeneration) _ipChecking.value = false
                    }
                }
            }
        }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            repo.updateStore { cur ->
                val remaining = cur.servers.filterNot { it.id == serverId }
                val nextSubs = cur.subscriptions.map { sub ->
                    sub.copy(nodeIds = sub.nodeIds.filterNot { it == serverId })
                }
                val nextActive = if (cur.config.activeServerId == serverId) {
                    remaining.firstOrNull()?.id
                } else {
                    cur.config.activeServerId
                }
                cur.copy(
                    config = cur.config.copy(activeServerId = nextActive),
                    servers = remaining,
                    subscriptions = nextSubs,
                )
            }
        }
    }

    fun importFromText(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            importSubscriptionUrl(trimmed, null, null)
            return
        }
        viewModelScope.launch {
            runCatching { ServerParser.parseImportText(trimmed) }
                .onSuccess { nodes ->
                    repo.updateStore { cur ->
                        val nextActive = cur.config.activeServerId ?: nodes.firstOrNull()?.id
                        cur.copy(
                            config = cur.config.copy(activeServerId = nextActive),
                            servers = cur.servers + nodes,
                        )
                    }
                    showMessage("Импортировано серверов: ${nodes.size}")
                }
                .onFailure {
                    showMessage("Ошибка импорта: ${it.message}")
                }
        }
    }

    fun importQrFromGallery(uri: Uri) {
        viewModelScope.launch {
            runCatching { net.decodeQrFromImageUri(app, uri) }
                .onSuccess { text -> importFromText(text) }
                .onFailure { showMessage(it.message ?: "Не удалось распознать QR") }
        }
    }

    fun importSubscriptionUrl(
        url: String,
        name: String?,
        overrideSpoof: DeviceSpoofConfig? = null,
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        viewModelScope.launch {
            val subId = UUID.randomUUID().toString()
            val globalSpoof = repo.getCurrentStore().config.deviceSpoof
            runCatching {
                net.fetchSubscription(cleanUrl, subId, name, globalSpoof, overrideSpoof)
            }.onSuccess { (group, nodes) ->
                repo.upsertSubscription(group, nodes)
                _selectedSubFilter.value = group.id
                val countText = if (nodes.isEmpty()) "без серверов" else "${nodes.size} серв."
                val noticeText = group.operatorNotice?.let { " Сообщение оператора: $it" }.orEmpty()
                showMessage("Подписка «${group.name}» добавлена ($countText).$noticeText")
            }.onFailure {
                if (it is OperatorNoticeException) showMessage("Сообщение оператора: ${it.message}")
                else showMessage("Ошибка подписки: ${it.message}")
            }
        }
    }

    fun updateSubscription(subId: String) {
        viewModelScope.launch {
            val cur = repo.getCurrentStore()
            val sub = cur.subscriptions.firstOrNull { it.id == subId } ?: return@launch
            runCatching {
                net.fetchSubscription(sub.url, sub.id, sub.name, cur.config.deviceSpoof, sub.overrideSpoof)
            }.onSuccess { (group, nodes) ->
                repo.upsertSubscription(group, nodes)
                val countText = if (nodes.isEmpty()) "без серверов" else "${nodes.size} серв."
                val noticeText = group.operatorNotice?.let { " Сообщение оператора: $it" }.orEmpty()
                showMessage("Подписка «${group.name}» обновлена ($countText).$noticeText")
            }.onFailure {
                if (it is OperatorNoticeException) showMessage("Сообщение оператора: ${it.message}")
                else showMessage("Ошибка обновления: ${it.message}")
            }
        }
    }

    fun updateSubscriptionSpoof(subId: String, overrideSpoof: DeviceSpoofConfig?) {
        viewModelScope.launch {
            repo.updateStore { cur ->
                val updated = cur.subscriptions.map { sub ->
                    if (sub.id == subId) sub.copy(overrideSpoof = overrideSpoof) else sub
                }
                cur.copy(subscriptions = updated)
            }
            showMessage(
                if (overrideSpoof == null) "Подписка использует глобальный профиль устройства"
                else "Для подписки задан отдельный профиль устройства"
            )
        }
    }

    fun deleteSubscription(subId: String) {
        viewModelScope.launch {
            repo.updateStore { cur ->
                val subs = cur.subscriptions.filterNot { it.id == subId }
                val servers = cur.servers.filterNot { it.subscriptionId == subId }
                val nextActive = cur.config.activeServerId?.takeIf { id ->
                    servers.any { it.id == id }
                } ?: servers.firstOrNull()?.id
                cur.copy(
                    config = cur.config.copy(activeServerId = nextActive),
                    servers = servers,
                    subscriptions = subs,
                )
            }
            _selectedSubFilter.value = "all"
            showMessage("Подписка удалена")
        }
    }

    fun pingServer(serverId: String) {
        viewModelScope.launch {
            val store = repo.getCurrentStore()
            val node = store.servers.firstOrNull { it.id == serverId } ?: return@launch
            val ms = net.pingNode(node, store.config.pingMethod)
            repo.updateStore { cur ->
                cur.copy(
                    servers = cur.servers.map {
                        if (it.id == serverId) it.copy(latencyMs = ms) else it
                    }
                )
            }
            if (ms == null) showMessage("Сервер не отвечает")
        }
    }

    fun pingActiveServer() {
        val active = repo.getActiveServer()
        if (active == null) {
            showMessage("Сначала выберите сервер")
            return
        }
        if (_pingingActive.value) return
        viewModelScope.launch {
            _pingingActive.value = true
            try {
                val ms = net.pingNode(active, repo.getCurrentStore().config.pingMethod)
                repo.updateStore { cur ->
                    cur.copy(
                        servers = cur.servers.map {
                            if (it.id == active.id) it.copy(latencyMs = ms) else it
                        }
                    )
                }
                if (ms == null) showMessage("Сервер не отвечает")
            } finally {
                _pingingActive.value = false
            }
        }
    }

    fun pingAllServers() {
        if (_pingingAll.value) return
        viewModelScope.launch {
            _pingingAll.value = true
            try {
                val store = repo.getCurrentStore()
                val filter = _selectedSubFilter.value
                val targets = store.servers.filter {
                    when (filter) {
                        "all" -> true
                        "manual" -> it.subscriptionId == null
                        else -> it.subscriptionId == filter
                    }
                }
                val results = net.pingAll(targets, store.config.pingMethod)
                repo.updateStore { cur ->
                    cur.copy(
                        servers = cur.servers.map { node ->
                            if (node.id in results) node.copy(latencyMs = results[node.id]) else node
                        }
                    )
                }
                val alive = results.values.count { it != null }
                showMessage("Пинг завершён: $alive / ${targets.size} доступно")
            } finally {
                _pingingAll.value = false
            }
        }
    }

    fun sortServersByPing() {
        viewModelScope.launch {
            repo.updateStore { cur ->
                cur.copy(
                    servers = cur.servers.sortedBy { it.latencyMs ?: Int.MAX_VALUE }
                )
            }
            showMessage("Отсортировано по пингу")
        }
    }

    fun checkExternalIp() {
        if (_ipChecking.value) return
        serverIpJob?.cancel()
        val generation = ++ipRequestGeneration
        val serverId = vpnStatus.value.activeServerId
        serverIpJob = viewModelScope.launch {
            _ipChecking.value = true
            try {
                val connected = vpnStatus.value.state == CoreState.CONNECTED
                val httpPort = repo.getCurrentStore().config.httpPort
                val result = net.checkExternalIp(connected, httpPort)
                if (generation == ipRequestGeneration &&
                    (!connected || vpnStatus.value.let { it.state == CoreState.CONNECTED && it.activeServerId == serverId })
                ) _ipInfo.value = result
            } catch (t: Throwable) {
                if (generation == ipRequestGeneration && t !is CancellationException) {
                    showMessage("Ошибка проверки IP: ${t.message}")
                }
            } finally {
                if (generation == ipRequestGeneration) _ipChecking.value = false
            }
        }
    }

    fun setPingMethod(method: PingMethod) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(pingMethod = method) }
            showMessage("Метод проверки пинга: ${method.label}")
        }
    }

    fun setProxyMode(mode: ProxyMode) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(proxyMode = mode) }
            if (vpnStatus.value.state == CoreState.CONNECTED) {
                showMessage("Режим изменён. Переподключитесь для применения.")
            }
        }
    }

    fun setRoutingPreset(preset: RoutingPreset) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(routingPreset = preset) }
            if (vpnStatus.value.state == CoreState.CONNECTED) {
                showMessage("Пресет изменён. Переподключитесь для применения.")
            }
        }
    }

    fun setTunMtu(mtu: Int) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(tunMtu = mtu) }
            showMessage("MTU установлен: $mtu")
        }
    }

    fun saveNetworkSettings(socksPort: Int, httpPort: Int, allowLan: Boolean, enableIpv6: Boolean) {
        viewModelScope.launch {
            repo.updateConfig {
                it.copy(
                    mixedPort = socksPort.coerceIn(1024, 65535),
                    httpPort = httpPort.coerceIn(1024, 65535),
                    allowLan = allowLan,
                    enableIpv6 = enableIpv6,
                )
            }
            showMessage("Сетевые настройки сохранены")
        }
    }

    fun saveDnsSettings(remoteDns: String, directDns: String, enableFakeIp: Boolean) {
        viewModelScope.launch {
            repo.updateConfig { cur ->
                cur.copy(
                    dns = DnsConfig(
                        remoteDns = remoteDns.trim().ifEmpty { "https://1.1.1.1/dns-query" },
                        directDns = directDns.trim().ifEmpty { "https://77.88.8.8/dns-query" },
                        bootstrapDns = cur.dns.bootstrapDns,
                        enableFakeIp = enableFakeIp,
                        fakeIpInet4Range = cur.dns.fakeIpInet4Range,
                        fakeIpInet6Range = cur.dns.fakeIpInet6Range,
                        strategy = cur.dns.strategy,
                    )
                )
            }
            showMessage("Настройки DNS сохранены")
        }
    }

    fun setSplitTunnelMode(mode: SplitTunnelMode) {
        viewModelScope.launch {
            repo.updateConfig {
                it.copy(splitTunneling = it.splitTunneling.copy(mode = mode))
            }
        }
    }

    fun toggleSplitPackage(packageName: String) {
        viewModelScope.launch {
            repo.updateConfig { cur ->
                val list = cur.splitTunneling.packages
                val next = if (packageName in list) list - packageName else list + packageName
                cur.copy(splitTunneling = cur.splitTunneling.copy(packages = next))
            }
        }
    }

    fun loadInstalledApps() {
        if (_installedApps.value.isNotEmpty() || _loadingApps.value) return
        viewModelScope.launch {
            _loadingApps.value = true
            try {
                _installedApps.value = repo.listInstalledApps()
            } finally {
                _loadingApps.value = false
            }
        }
    }

    fun addCustomRule(matchType: RuleMatchType, rawValues: String, action: RuleAction) {
        val values = rawValues.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (values.isEmpty()) return
        viewModelScope.launch {
            val rule = RoutingRule(
                matchType = matchType,
                values = values,
                action = action,
            )
            repo.updateConfig { cur ->
                cur.copy(customRules = cur.customRules + rule)
            }
            showMessage("Правило добавлено")
        }
    }

    fun toggleCustomRule(ruleId: String) {
        viewModelScope.launch {
            repo.updateConfig { cur ->
                cur.copy(
                    customRules = cur.customRules.map {
                        if (it.id == ruleId) it.copy(enabled = !it.enabled) else it
                    }
                )
            }
        }
    }

    fun deleteCustomRule(ruleId: String) {
        viewModelScope.launch {
            repo.updateConfig { cur ->
                cur.copy(customRules = cur.customRules.filterNot { it.id == ruleId })
            }
        }
    }

    fun generateConfigPreview() {
        val node = repo.getActiveServer()
        if (node == null) {
            showMessage("Сначала выберите сервер")
            return
        }
        val cfg = repo.getCurrentStore().config
        runCatching {
            XrayConfigGenerator.generateJsonString(cfg, node, repo.assetsDir, pretty = true)
        }.onSuccess {
            _configPreview.value = it
        }.onFailure {
            showMessage("Ошибка генерации: ${it.message}")
        }
    }

    fun updateTheme(transform: (ThemeConfig) -> ThemeConfig) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(theme = transform(it.theme)) }
        }
    }

    fun updateDeviceSpoof(transform: (DeviceSpoofConfig) -> DeviceSpoofConfig) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(deviceSpoof = transform(it.deviceSpoof)) }
        }
    }

    fun applySpoofPreset(preset: DeviceSpoofPreset) {
        val (os, ver, model) = preset.defaultHeaders()
        val ua = preset.defaultUserAgent()
        updateDeviceSpoof { cur ->
            cur.copy(
                preset = preset,
                userAgent = ua,
                deviceOs = os,
                verOs = ver,
                deviceModel = model,
            )
        }
        showMessage("Профиль устройства: ${preset.label}")
    }

    fun updateAutoUpdateSubHours(hours: Int) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(autoUpdateSubHours = hours) }
            SubscriptionUpdateWorker.schedule(app, hours)
            showMessage(
                if (hours <= 0) "Автообновление подписок выключено"
                else "Автообновление: каждые $hours ч"
            )
        }
    }

    fun updateAutoConnectOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(autoConnectOnBoot = enabled) }
        }
    }

    fun updateLogLevel(level: String) {
        viewModelScope.launch {
            repo.updateConfig { it.copy(logLevel = level) }
            showMessage("Уровень логов: $level")
        }
    }

    fun refreshGeoAssets() {
        if (_geoDownload.value != null) return
        viewModelScope.launch {
            runCatching {
                net.downloadGeoAssets { name, pct ->
                    _geoDownload.value = GeoDownloadState(name, pct)
                }
            }.onSuccess {
                _assetsStatus.value = repo.getAssetsStatus()
                showMessage("Базы geoip.dat и geosite.dat обновлены")
            }.onFailure {
                showMessage("Ошибка обновления баз: ${it.message}")
            }
            _geoDownload.value = null
        }
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        viewModelScope.launch {
            repo.updateConfig(transform)
        }
    }
}
