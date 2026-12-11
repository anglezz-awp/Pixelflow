package com.pixelflow.vpn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelflow.vpn.model.InstalledAppInfo
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.RoutingPreset
import com.pixelflow.vpn.model.RuleAction
import com.pixelflow.vpn.model.RuleMatchType
import com.pixelflow.vpn.model.SplitTunnelMode

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun RoutingScreen(
    store: PersistedStore,
    installedApps: List<InstalledAppInfo>,
    loadingApps: Boolean,
    configPreview: String,
    onSaveNetwork: (socksPort: Int, httpPort: Int, allowLan: Boolean, enableIpv6: Boolean) -> Unit,
    onSetTunMtu: (Int) -> Unit,
    onSetPreset: (RoutingPreset) -> Unit,
    onSetSplitMode: (SplitTunnelMode) -> Unit,
    onOpenAppPicker: () -> Unit,
    onToggleAppPackage: (String) -> Unit,
    onAddRule: (RuleMatchType, String, RuleAction) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onSaveDns: (remote: String, direct: String, fakeIp: Boolean) -> Unit,
    onGenerateConfig: () -> Unit,
    onCopyConfig: (String) -> Unit,
) {
    val cfg = store.config
    var socksText by remember(cfg.mixedPort) { mutableStateOf(cfg.mixedPort.toString()) }
    var httpText by remember(cfg.httpPort) { mutableStateOf(cfg.httpPort.toString()) }
    var allowLan by remember(cfg.allowLan) { mutableStateOf(cfg.allowLan) }
    var enableIpv6 by remember(cfg.enableIpv6) { mutableStateOf(cfg.enableIpv6) }

    var remoteDns by remember(cfg.dns.remoteDns) { mutableStateOf(cfg.dns.remoteDns) }
    var directDns by remember(cfg.dns.directDns) { mutableStateOf(cfg.dns.directDns) }
    var enableFakeIp by remember(cfg.dns.enableFakeIp) { mutableStateOf(cfg.dns.enableFakeIp) }

    var ruleType by remember { mutableStateOf(RuleMatchType.DOMAIN_SUFFIX) }
    var ruleValue by remember { mutableStateOf("") }
    var ruleAction by remember { mutableStateOf(RuleAction.PROXY) }
    var typeMenuOpen by remember { mutableStateOf(false) }
    var actionMenuOpen by remember { mutableStateOf(false) }

    var showAppsModal by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Маршрутизация и сеть", style = MaterialTheme.typography.headlineSmall)

        // Network & TUN
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Сеть и параметры VPN", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(
                        onClick = {
                            onSaveNetwork(
                                socksText.toIntOrNull() ?: 2080,
                                httpText.toIntOrNull() ?: 2081,
                                allowLan,
                                enableIpv6,
                            )
                        }
                    ) { Text("Применить") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = socksText,
                        onValueChange = { socksText = it },
                        label = { Text("SOCKS5 порт") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = httpText,
                        onValueChange = { httpText = it },
                        label = { Text("HTTP порт") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow LAN (0.0.0.0)", style = MaterialTheme.typography.bodyMedium)
                        Text("Раздача прокси по Wi-Fi / точке доступа", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = allowLan, onCheckedChange = { allowLan = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Поддержка IPv6", style = MaterialTheme.typography.bodyMedium)
                        Text("Если выключено — только IPv4 (меньше утечек)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enableIpv6, onCheckedChange = { enableIpv6 = it })
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("MTU:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(1500, 1400, 1280).forEach { mtu ->
                        FilterChip(
                            selected = cfg.tunMtu == mtu,
                            onClick = { onSetTunMtu(mtu) },
                            label = { Text("$mtu") },
                        )
                    }
                }
            }
        }

        // Presets
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Пресеты маршрутизации", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RoutingPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = cfg.routingPreset == preset,
                            onClick = { onSetPreset(preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }
                Text(
                    "«Умный обход» направляет geoip:ru, geosite:category-ru, .ru/.рф/.su, банки и госсервисы напрямую, а рекламу блокирует.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Per-App Split Tunneling
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Split Tunneling (приложения)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Выбрано приложений: ${cfg.splitTunneling.packages.size} (экономит батарею)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onOpenAppPicker()
                            showAppsModal = true
                        }
                    ) {
                        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Выбрать")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SplitTunnelMode.entries.forEach { mode ->
                        FilterChip(
                            selected = cfg.splitTunneling.mode == mode,
                            onClick = { onSetSplitMode(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }

                if (cfg.splitTunneling.packages.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        cfg.splitTunneling.packages.forEach { pkg ->
                            FilterChip(
                                selected = true,
                                onClick = { onToggleAppPackage(pkg) },
                                label = { Text(pkg) },
                            )
                        }
                    }
                }
            }
        }

        // Custom Rules
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Пользовательские правила", style = MaterialTheme.typography.titleMedium)

                ExposedDropdownMenuBox(
                    expanded = typeMenuOpen,
                    onExpandedChange = { typeMenuOpen = it },
                ) {
                    OutlinedTextField(
                        value = ruleType.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Тип правила") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeMenuOpen) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = typeMenuOpen,
                        onDismissRequest = { typeMenuOpen = false },
                    ) {
                        RuleMatchType.entries.forEach { t ->
                            DropdownMenuItem(
                                text = { Text(t.label) },
                                onClick = {
                                    ruleType = t
                                    typeMenuOpen = false
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ruleValue,
                    onValueChange = { ruleValue = it },
                    label = { Text("example.com или 1.2.3.0/24") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExposedDropdownMenuBox(
                        expanded = actionMenuOpen,
                        onExpandedChange = { actionMenuOpen = it },
                        modifier = Modifier.weight(1f),
                    ) {
                        OutlinedTextField(
                            value = ruleAction.label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Действие") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = actionMenuOpen) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = actionMenuOpen,
                            onDismissRequest = { actionMenuOpen = false },
                        ) {
                            RuleAction.entries.forEach { a ->
                                DropdownMenuItem(
                                    text = { Text(a.label) },
                                    onClick = {
                                        ruleAction = a
                                        actionMenuOpen = false
                                    },
                                )
                            }
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            onAddRule(ruleType, ruleValue, ruleAction)
                            ruleValue = ""
                        },
                        enabled = ruleValue.isNotBlank(),
                    ) { Text("Добавить") }
                }

                if (cfg.customRules.isEmpty()) {
                    Text(
                        "Пользовательских правил пока нет",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    cfg.customRules.forEach { r ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Switch(
                                    checked = r.enabled,
                                    onCheckedChange = { onToggleRule(r.id) },
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp),
                                ) {
                                    Text(
                                        text = r.values.joinToString(", "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${r.matchType.label} → ${r.action.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onDeleteRule(r.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Удалить")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Split DNS
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Раздельный DNS (DoH / DoT / FakeIP)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = remoteDns,
                    onValueChange = { remoteDns = it },
                    label = { Text("Remote DNS (для Proxy)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = directDns,
                    onValueChange = { directDns = it },
                    label = { Text("Direct DNS (для РФ / Direct)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("FakeIP (198.18.0.0/15)", style = MaterialTheme.typography.bodyMedium)
                        Text("Ускоряет резолв и снижает задержки", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enableFakeIp, onCheckedChange = { enableFakeIp = it })
                }
                FilledTonalButton(
                    onClick = { onSaveDns(remoteDns, directDns, enableFakeIp) },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Применить DNS")
                }
            }
        }

        // Config.json Preview
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Итоговый config.json (Xray-core)", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onGenerateConfig) { Text("Сгенерировать") }
                    if (configPreview.isNotEmpty()) {
                        FilledTonalButton(onClick = { onCopyConfig(configPreview) }) { Text("Копировать") }
                    }
                }
                if (configPreview.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                    ) {
                        Text(
                            text = configPreview,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showAppsModal) {
        AppPickerDialog(
            apps = installedApps,
            loading = loadingApps,
            selectedPackages = cfg.splitTunneling.packages.toSet(),
            onTogglePackage = onToggleAppPackage,
            onDismiss = { showAppsModal = false },
        )
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<InstalledAppInfo>,
    loading: Boolean,
    selectedPackages: Set<String>,
    onTogglePackage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }

    val filtered = remember(apps, query, showSystem) {
        apps.filter { app ->
            (showSystem || !app.isSystem) &&
                (query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Приложения Split Tunneling") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск приложения...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Системные приложения", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = showSystem, onCheckedChange = { showSystem = it })
                }

                if (loading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val selected = app.packageName in selectedPackages
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            app.packageName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Switch(
                                        checked = selected,
                                        onCheckedChange = { onTogglePackage(app.packageName) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Готово") }
        },
    )
}
