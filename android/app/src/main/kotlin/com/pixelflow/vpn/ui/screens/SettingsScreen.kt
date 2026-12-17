package com.pixelflow.vpn.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.pixelflow.vpn.model.CoreAssetsStatus
import com.pixelflow.vpn.model.DeviceSpoofConfig
import com.pixelflow.vpn.model.DeviceSpoofPreset
import com.pixelflow.vpn.model.HwidMode
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.PingMethod
import com.pixelflow.vpn.model.ThemeConfig
import com.pixelflow.vpn.model.ThemeMode
import com.pixelflow.vpn.model.ThemeStyle
import com.pixelflow.vpn.ui.theme.parseHexColorOrDefault

private val SEED_PRESETS = listOf(
    "#6750A4", // Material Purple
    "#0B57D0", // Google Blue
    "#006A6A", // Teal
    "#146C2E", // Pixel Green
    "#B3261E", // Crimson
    "#984061", // Rose
)

private val UA_PRESETS = listOf(
    "INCY" to "INCY/4.0.3",
    "Happ" to "Happ/2.4.1",
    "Karing" to "Karing/1.0.34",
    "v2rayNG" to "v2rayNG/1.9.16",
    "HiddifyNext" to "HiddifyNext/2.5.7",
    "FlClash" to "FlClash/0.8.80",
    "ClashMeta" to "ClashMetaForAndroid/2.11.5",
    "v2rayN" to "v2rayN/7.10.5",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    store: PersistedStore,
    assetsStatus: CoreAssetsStatus,
    systemAndroidId: String,
    onUpdateTheme: ((ThemeConfig) -> ThemeConfig) -> Unit,
    onUpdateSpoof: ((DeviceSpoofConfig) -> DeviceSpoofConfig) -> Unit,
    onApplySpoofPreset: (DeviceSpoofPreset) -> Unit,
    onGenerateRandomHwid: () -> String,
    onCopyText: (String, String) -> Unit,
    onUpdateGeoAssets: () -> Unit,
    onUpdateAutoSubHours: (Int) -> Unit,
    onUpdateAutoConnectOnBoot: (Boolean) -> Unit,
    onUpdateLogLevel: (String) -> Unit,
    onSetPingMethod: (PingMethod) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val cfg = store.config
    val spoof = cfg.deviceSpoof

    var uaText by remember(spoof.userAgent) { mutableStateOf(spoof.userAgent) }
    var customHwidText by remember(spoof.customHwid) { mutableStateOf(spoof.customHwid) }
    var deviceOsText by remember(spoof.deviceOs) { mutableStateOf(spoof.deviceOs) }
    var verOsText by remember(spoof.verOs) { mutableStateOf(spoof.verOs) }
    var deviceModelText by remember(spoof.deviceModel) { mutableStateOf(spoof.deviceModel) }
    var hexInput by remember(cfg.theme.seedColorHex) { mutableStateOf(cfg.theme.seedColorHex) }
    var selectedCategory by rememberSaveable { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Настройки", style = MaterialTheme.typography.headlineSmall)
        Text("Настройте внешний вид, подписки и подключение", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PrimaryScrollableTabRow(selectedTabIndex = selectedCategory, edgePadding = 0.dp) {
            listOf("Оформление", "Подписки", "Пинг", "Поведение", "Система").forEachIndexed { index, title ->
                Tab(selected = selectedCategory == index, onClick = { selectedCategory = index }, text = { Text(title) })
            }
        }

        // Device Spoofing for Subscriptions
        if (selectedCategory == 1) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.DevicesOther, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Маскировка устройства для подписок", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Позволяет подписке видеть ваш телефон как ПК, iPhone или другое устройство",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text("Быстрый пресет устройства:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DeviceSpoofPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = spoof.preset == preset,
                            onClick = { onApplySpoofPreset(preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }

                Text("User-Agent для подписок:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UA_PRESETS.forEach { (label, ua) ->
                        FilterChip(
                            selected = spoof.userAgent == ua,
                            onClick = {
                                onUpdateSpoof { it.copy(userAgent = ua) }
                                onShowMessage("User-Agent: $ua")
                            },
                            label = { Text(label) },
                        )
                    }
                }

                OutlinedTextField(
                    value = uaText,
                    onValueChange = { uaText = it },
                    label = { Text("Кастомный User-Agent") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Идентификатор устройства (X-HWID):", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = spoof.hwidMode == HwidMode.SYSTEM_ANDROID_ID,
                        onClick = { onUpdateSpoof { it.copy(hwidMode = HwidMode.SYSTEM_ANDROID_ID) } },
                        label = { Text("Системный Android ID") },
                    )
                    FilterChip(
                        selected = spoof.hwidMode == HwidMode.CUSTOM,
                        onClick = { onUpdateSpoof { it.copy(hwidMode = HwidMode.CUSTOM) } },
                        label = { Text("Свой / Подменённый HWID") },
                    )
                }

                if (spoof.hwidMode == HwidMode.CUSTOM) {
                    OutlinedTextField(
                        value = customHwidText,
                        onValueChange = { customHwidText = it },
                        label = { Text("Кастомный X-HWID (или сгенерируйте)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        "Текущий Android ID: $systemAndroidId",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val generated = onGenerateRandomHwid()
                            customHwidText = generated
                            onUpdateSpoof { it.copy(hwidMode = HwidMode.CUSTOM, customHwid = generated) }
                            onShowMessage("Сгенерирован новый HWID")
                        }
                    ) {
                        Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Случайный HWID")
                    }
                    OutlinedButton(
                        onClick = {
                            val activeHwid = spoof.resolveHwid(systemAndroidId)
                            onCopyText(activeHwid, "X-HWID скопирован: $activeHwid")
                        }
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Копировать HWID")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = deviceOsText,
                        onValueChange = { deviceOsText = it },
                        label = { Text("X-Device-OS") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = verOsText,
                        onValueChange = { verOsText = it },
                        label = { Text("X-Ver-OS") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f),
                    )
                }
                OutlinedTextField(
                    value = deviceModelText,
                    onValueChange = { deviceModelText = it },
                    label = { Text("X-Device-Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Автоподбор User-Agent", style = MaterialTheme.typography.bodyMedium)
                        Text("При ошибке пробовать другие клиенты", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = spoof.tryFallbackUserAgents,
                        onCheckedChange = { v -> onUpdateSpoof { it.copy(tryFallbackUserAgents = v) } },
                    )
                }

                FilledTonalButton(
                    onClick = {
                        onUpdateSpoof {
                            it.copy(
                                preset = DeviceSpoofPreset.CUSTOM,
                                userAgent = uaText.trim().ifEmpty { "INCY/4.0.3" },
                                customHwid = customHwidText.trim(),
                                deviceOs = deviceOsText.trim().ifEmpty { "Windows" },
                                verOs = verOsText.trim().ifEmpty { "11" },
                                deviceModel = deviceModelText.trim().ifEmpty { "Desktop" },
                            )
                        }
                        onShowMessage("Профиль устройства сохранён")
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Сохранить профиль устройства")
                }
            }
        }
        }

        // Ping / latency check method
        if (selectedCategory == 2) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Метод проверки пинга", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Используется при проверке и сортировке серверов",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PingMethod.entries.forEach { method ->
                        FilterChip(
                            selected = cfg.pingMethod == method,
                            onClick = { onSetPingMethod(method) },
                            label = { Text(method.label) },
                        )
                    }
                }

                Text(
                    cfg.pingMethod.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        }

        // Material You Theme
        if (selectedCategory == 0) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Оформление", style = MaterialTheme.typography.titleLarge)
                Text("Тема и источник акцентных цветов", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = cfg.theme.mode == mode,
                            onClick = { onUpdateTheme { it.copy(mode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeStyle.entries.forEach { style ->
                        FilterChip(
                            selected = cfg.theme.style == style,
                            onClick = { onUpdateTheme { it.copy(style = style) } },
                            label = { Text(style.label) },
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Динамический цвет системы (Material You)", style = MaterialTheme.typography.bodyMedium)
                            Text("Брать акцент из обоев Android", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = cfg.theme.useDynamicColor,
                            onCheckedChange = { v -> onUpdateTheme { it.copy(useDynamicColor = v) } },
                        )
                    }
                }

                if (cfg.theme.style != ThemeStyle.MONOCHROME) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SEED_PRESETS.forEach { hex ->
                            val selected = cfg.theme.seedColorHex.equals(hex, ignoreCase = true) && !cfg.theme.useDynamicColor
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColorOrDefault(hex))
                                    .border(
                                        width = if (selected) 2.5.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        hexInput = hex
                                        onUpdateTheme { it.copy(useDynamicColor = false, seedColorHex = hex) }
                                    },
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { hexInput = it },
                            label = { Text("Seed HEX") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = {
                                onUpdateTheme { it.copy(useDynamicColor = false, seedColorHex = hexInput.trim()) }
                            }
                        ) { Text("Применить") }
                    }
                }
            }
        }
        }

        // Core & Geo-databases
        if (selectedCategory == 4) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Компоненты приложения", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${assetsStatus.xrayVersion ?: "Xray-core"} • geoip: ${if (assetsStatus.geoIpInstalled) "OK" else "нет"} • geosite: ${if (assetsStatus.geoSiteInstalled) "OK" else "нет"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = onUpdateGeoAssets) {
                    Text("Обновить гео-базы (.dat)")
                }
            }
        }
        }

        // Behavior & Battery Saving
        if (selectedCategory == 3) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.BatterySaver, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Запуск и энергосбережение", style = MaterialTheme.typography.titleLarge)
                }

                Text(
                    "Телеметрия скорости и памяти отключается автоматически при сворачивании приложения или выключении экрана — никаких фоновых таймеров.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text("Автообновление подписок (WorkManager):", style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0 to "Выкл", 6 to "6 ч", 12 to "12 ч", 24 to "24 ч").forEach { (hours, label) ->
                        FilterChip(
                            selected = cfg.autoUpdateSubHours == hours,
                            onClick = { onUpdateAutoSubHours(hours) },
                            label = { Text(label) },
                        )
                    }
                }

                Text("Уровень логов ядра (warning экономит заряд):", style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("error", "warning", "info", "debug").forEach { lvl ->
                        FilterChip(
                            selected = cfg.logLevel == lvl,
                            onClick = { onUpdateLogLevel(lvl) },
                            label = { Text(lvl) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Автоподключение при включении телефона", style = MaterialTheme.typography.bodyMedium)
                        Text("Запускать VPN после перезагрузки (если выдано разрешение)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = cfg.autoConnectOnBoot,
                        onCheckedChange = onUpdateAutoConnectOnBoot,
                    )
                }
            }
        }
        }
    }
}
