package com.pixelflow.vpn

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.pixelflow.vpn.data.LogBuffer
import com.pixelflow.vpn.model.CoreState
import com.pixelflow.vpn.model.NavTab
import com.pixelflow.vpn.model.ProxyMode
import com.pixelflow.vpn.ui.MainViewModel
import com.pixelflow.vpn.ui.screens.HomeScreen
import com.pixelflow.vpn.ui.screens.LogsScreen
import com.pixelflow.vpn.ui.screens.RoutingScreen
import com.pixelflow.vpn.ui.screens.ServersScreen
import com.pixelflow.vpn.ui.screens.SettingsScreen
import com.pixelflow.vpn.ui.theme.PixelflowTheme
import com.pixelflow.vpn.vpn.PixelflowVpnService

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixelflowRootScreen(viewModel = viewModel)
        }
    }
}

@Composable
private fun PixelflowRootScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val store by viewModel.store.collectAsStateWithLifecycle()
    val status by viewModel.vpnStatus.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val subFilter by viewModel.selectedSubFilter.collectAsStateWithLifecycle()
    val traffic by viewModel.trafficStats.collectAsStateWithLifecycle()
    val trafficHistory by viewModel.trafficHistory.collectAsStateWithLifecycle()
    val sessionSec by viewModel.sessionSec.collectAsStateWithLifecycle()
    val memoryMetrics by viewModel.memoryMetrics.collectAsStateWithLifecycle()
    val ipInfo by viewModel.ipInfo.collectAsStateWithLifecycle()
    val ipChecking by viewModel.ipChecking.collectAsStateWithLifecycle()
    val pingingAll by viewModel.pingingAll.collectAsStateWithLifecycle()
    val pingingActive by viewModel.pingingActive.collectAsStateWithLifecycle()
    val assetsStatus by viewModel.assetsStatus.collectAsStateWithLifecycle()
    val geoDownload by viewModel.geoDownload.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val loadingApps by viewModel.loadingApps.collectAsStateWithLifecycle()
    val configPreview by viewModel.configPreview.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbar.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Battery-friendly lifecycle observer: pause telemetry whenever app goes background
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setForegroundActive(true)
                Lifecycle.Event.ON_STOP -> viewModel.setForegroundActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setForegroundActive(false)
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.resetTrafficCounters()
            PixelflowVpnService.startVpn(context)
        } else {
            viewModel.showMessage("Для работы VPN нужно разрешить создание туннеля")
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val qrScannerLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            viewModel.importFromText(contents)
        }
    }

    val qrGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.importQrFromGallery(uri)
        }
    }

    fun startOrStopVpn() {
        val st = status.state
        if (st == CoreState.CONNECTED || st == CoreState.CONNECTING) {
            PixelflowVpnService.stopVpn(context)
            return
        }
        val active = store.servers.firstOrNull { it.id == store.config.activeServerId }
            ?: store.servers.firstOrNull()
        if (active == null) {
            viewModel.showMessage("Сначала добавьте хотя бы один сервер")
            viewModel.selectTab(NavTab.SERVERS)
            return
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
            return
        }
        viewModel.resetTrafficCounters()
        PixelflowVpnService.startVpn(context)
    }

    fun copyToClipboard(text: String, toast: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Pixelflow", text))
        viewModel.showMessage(toast)
    }

    fun readClipboardAndImport() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val txt = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
        if (txt.isNullOrEmpty()) {
            viewModel.showMessage("Буфер обмена пуст")
        } else {
            viewModel.importFromText(txt)
        }
    }

    val useNavRail = LocalConfiguration.current.screenWidthDp >= 600
    val systemAndroidId = remember { viewModel.getSystemAndroidId() }

    PixelflowTheme(themeConfig = store.config.theme) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        NavTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        NavTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    when (activeTab) {
                        NavTab.HOME -> HomeScreen(
                            store = store,
                            status = status,
                            traffic = traffic,
                            trafficHistory = trafficHistory,
                            sessionSec = sessionSec,
                            memoryMetrics = memoryMetrics,
                            ipInfo = ipInfo,
                            ipChecking = ipChecking,
                            pingingActive = pingingActive,
                            geoDownload = geoDownload,
                            onConnectClick = ::startOrStopVpn,
                            onActiveServerClick = { viewModel.selectTab(NavTab.SERVERS) },
                            onPingActiveClick = viewModel::pingActiveServer,
                            onCheckIpClick = viewModel::checkExternalIp,
                        )

                        NavTab.SERVERS -> ServersScreen(
                            store = store,
                            selectedFilter = subFilter,
                            pingingAll = pingingAll,
                            systemAndroidId = systemAndroidId,
                            onSelectFilter = viewModel::selectSubFilter,
                            onSelectServer = viewModel::selectServer,
                            onDeleteServer = viewModel::deleteServer,
                            onPingServer = viewModel::pingServer,
                            onPingAll = viewModel::pingAllServers,
                            onSortByPing = viewModel::sortServersByPing,
                            onImportClipboard = ::readClipboardAndImport,
                            onImportQrCamera = {
                                val opts = ScanOptions().apply {
                                    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    setPrompt("Наведите камеру на QR-код сервера или подписки")
                                    setBeepEnabled(false)
                                    setOrientationLocked(true)
                                }
                                qrScannerLauncher.launch(opts)
                            },
                            onImportQrGallery = { qrGalleryLauncher.launch("image/*") },
                            onAddSubscription = viewModel::importSubscriptionUrl,
                            onUpdateSubscription = viewModel::updateSubscription,
                            onUpdateSubSpoof = viewModel::updateSubscriptionSpoof,
                            onDeleteSubscription = viewModel::deleteSubscription,
                            onGenerateRandomHwid = viewModel::generateRandomHwid,
                        )

                        NavTab.ROUTING -> RoutingScreen(
                            store = store,
                            installedApps = installedApps,
                            loadingApps = loadingApps,
                            configPreview = configPreview,
                            onSaveNetwork = viewModel::saveNetworkSettings,
                            onSetTunMtu = viewModel::setTunMtu,
                            onSetPreset = viewModel::setRoutingPreset,
                            onSetSplitMode = viewModel::setSplitTunnelMode,
                            onOpenAppPicker = viewModel::loadInstalledApps,
                            onToggleAppPackage = viewModel::toggleSplitPackage,
                            onAddRule = viewModel::addCustomRule,
                            onToggleRule = viewModel::toggleCustomRule,
                            onDeleteRule = viewModel::deleteCustomRule,
                            onSaveDns = viewModel::saveDnsSettings,
                            onGenerateConfig = viewModel::generateConfigPreview,
                            onCopyConfig = { json -> copyToClipboard(json, "config.json скопирован") },
                        )

                        NavTab.LOGS -> LogsScreen(
                            logs = logs,
                            onClearLogs = LogBuffer::clear,
                        )

                        NavTab.SETTINGS -> SettingsScreen(
                            store = store,
                            assetsStatus = assetsStatus,
                            systemAndroidId = systemAndroidId,
                            onUpdateTheme = viewModel::updateTheme,
                            onUpdateSpoof = viewModel::updateDeviceSpoof,
                            onApplySpoofPreset = viewModel::applySpoofPreset,
                            onGenerateRandomHwid = viewModel::generateRandomHwid,
                            onCopyText = ::copyToClipboard,
                            onUpdateGeoAssets = viewModel::refreshGeoAssets,
                            onUpdateAutoSubHours = viewModel::updateAutoUpdateSubHours,
                            onUpdateAutoConnectOnBoot = viewModel::updateAutoConnectOnBoot,
                            onUpdateLogLevel = viewModel::updateLogLevel,
                            onShowMessage = viewModel::showMessage,
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: NavTab) = when (tab) {
    NavTab.HOME -> Icons.Rounded.Shield
    NavTab.SERVERS -> Icons.Rounded.Dns
    NavTab.ROUTING -> Icons.AutoMirrored.Rounded.AltRoute
    NavTab.LOGS -> Icons.Rounded.Terminal
    NavTab.SETTINGS -> Icons.Rounded.Settings
}
