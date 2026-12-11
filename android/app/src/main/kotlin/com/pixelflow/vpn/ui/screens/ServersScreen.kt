package com.pixelflow.vpn.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelflow.vpn.model.DeviceSpoofConfig
import com.pixelflow.vpn.model.DeviceSpoofPreset
import com.pixelflow.vpn.model.HwidMode
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.SubscriptionGroup
import com.pixelflow.vpn.ui.components.CountryFlag
import com.pixelflow.vpn.ui.components.extractCountryCode
import com.pixelflow.vpn.ui.components.formatBytes
import com.pixelflow.vpn.ui.components.stripFlagEmoji
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatExpireDetails(expireSec: Long?): Pair<String, String> {
    if (expireSec == null || expireSec <= 0L) return "Бессрочно" to "Без ограничений по времени"
    val fmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    val dateStr = fmt.format(Date(expireSec * 1000L))
    val diffMs = expireSec * 1000L - System.currentTimeMillis()
    val days = (diffMs / 86_400_000L).toInt()
    val status = when {
        diffMs <= 0L -> "Истекла"
        days == 0 -> "Истекает сегодня"
        else -> "Осталось $days дн."
    }
    return dateStr to status
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServersScreen(
    store: PersistedStore,
    selectedFilter: String,
    pingingAll: Boolean,
    systemAndroidId: String,
    onSelectFilter: (String) -> Unit,
    onSelectServer: (String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onPingServer: (String) -> Unit,
    onPingAll: () -> Unit,
    onSortByPing: () -> Unit,
    onImportClipboard: () -> Unit,
    onImportQrCamera: () -> Unit,
    onImportQrGallery: () -> Unit,
    onAddSubscription: (url: String, name: String?, spoofOverride: DeviceSpoofConfig?) -> Unit,
    onUpdateSubscription: (String) -> Unit,
    onUpdateSubSpoof: (String, DeviceSpoofConfig?) -> Unit,
    onDeleteSubscription: (String) -> Unit,
    onGenerateRandomHwid: () -> String,
) {
    var showAddSubDialog by remember { mutableStateOf(false) }
    var spoofDialogSub by remember { mutableStateOf<SubscriptionGroup?>(null) }

    val filtered = remember(store.servers, selectedFilter) {
        store.servers.filter {
            when (selectedFilter) {
                "all" -> true
                "manual" -> it.subscriptionId == null
                else -> it.subscriptionId == selectedFilter
            }
        }
    }
    val activeSub = store.subscriptions.firstOrNull { it.id == selectedFilter }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            Text("Серверы и подписки", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { showAddSubDialog = true }) {
                    Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Подписка URL")
                }
                FilledTonalButton(onClick = onImportClipboard) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Из буфера")
                }
                OutlinedButton(onClick = onImportQrCamera) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("QR камерой")
                }
                OutlinedButton(onClick = onImportQrGallery) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("QR из файла")
                }
            }
        }

        // Filter Chips + Ping / Sort actions
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedFilter == "all",
                    onClick = { onSelectFilter("all") },
                    label = { Text("Все (${store.servers.size})") },
                )
                FilterChip(
                    selected = selectedFilter == "manual",
                    onClick = { onSelectFilter("manual") },
                    label = { Text("Вручную") },
                )
                store.subscriptions.forEach { sub ->
                    FilterChip(
                        selected = selectedFilter == sub.id,
                        onClick = { onSelectFilter(sub.id) },
                        label = { Text("${sub.name} (${sub.nodeIds.size})") },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = onPingAll, enabled = !pingingAll) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (pingingAll) "Пингуем..." else "Пинг всех")
                }
                OutlinedButton(onClick = onSortByPing) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("По пингу")
                }
            }
        }

        // Subscription Info Cards (shown both in "Все" and when a specific subscription filter is active)
        val visibleSubs = when {
            activeSub != null -> listOf(activeSub)
            selectedFilter == "all" -> store.subscriptions
            else -> emptyList()
        }
        items(visibleSubs, key = { "sub_${it.id}" }) { sub ->
            val ui = sub.userInfo
            val used = ui?.let { it.upload + it.download } ?: 0L
            val total = ui?.total ?: 0L
            val remaining = if (total > 0L) (total - used).coerceAtLeast(0L) else 0L
            val ratio = if (total > 0L) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
            val activeSpoof = sub.overrideSpoof ?: store.config.deviceSpoof
            val (expireDate, expireStatus) = if (ui != null) {
                formatExpireDetails(ui.expire)
            } else {
                "Нет данных" to "Нажмите «Обновить»"
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                        Text(sub.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${sub.nodeIds.size} узел.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Срок подписки", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(expireDate, style = MaterialTheme.typography.titleSmall)
                                Text(expireStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Лимит трафика", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = if (ui == null) "Нет данных" else if (total > 0L) formatBytes(total) else "Безлимит",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = when {
                                        ui == null -> "Нет заголовка"
                                        total > 0L -> "Ост: ${formatBytes(remaining)}"
                                        else -> "Расход: ${formatBytes(used)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (ui != null && total > 0L) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            Text(
                                text = "Использовано ${formatBytes(used)} из ${formatBytes(total)} (${(ratio * 100).toInt()}%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Text(
                        text = "Устройство: ${activeSpoof.deviceOs} (${activeSpoof.deviceModel}) • UA: ${activeSpoof.userAgent}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = { onUpdateSubscription(sub.id) }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Обновить")
                        }
                        OutlinedButton(onClick = { spoofDialogSub = sub }) {
                            Icon(Icons.Rounded.DevicesOther, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Маскировка")
                        }
                        TextButton(onClick = { onDeleteSubscription(sub.id) }) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Список серверов пуст. Вставьте ссылку из буфера, добавьте подписку или отсканируйте QR-код.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(28.dp),
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { node ->
                ServerCardItem(
                    node = node,
                    isActive = node.id == store.config.activeServerId,
                    onClick = { onSelectServer(node.id) },
                    onPing = { onPingServer(node.id) },
                    onDelete = { onDeleteServer(node.id) },
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddSubDialog) {
        AddSubscriptionDialog(
            defaultSpoof = store.config.deviceSpoof,
            systemAndroidId = systemAndroidId,
            onGenerateRandomHwid = onGenerateRandomHwid,
            onDismiss = { showAddSubDialog = false },
            onConfirm = { url, name, override ->
                showAddSubDialog = false
                onAddSubscription(url, name, override)
            },
        )
    }

    spoofDialogSub?.let { sub ->
        SubscriptionSpoofDialog(
            subName = sub.name,
            initialOverride = sub.overrideSpoof,
            globalSpoof = store.config.deviceSpoof,
            systemAndroidId = systemAndroidId,
            onGenerateRandomHwid = onGenerateRandomHwid,
            onDismiss = { spoofDialogSub = null },
            onConfirm = { override ->
                spoofDialogSub = null
                onUpdateSubSpoof(sub.id, override)
            },
        )
    }
}

@Composable
private fun ServerCardItem(
    node: ServerNode,
    isActive: Boolean,
    onClick: () -> Unit,
    onPing: () -> Unit,
    onDelete: () -> Unit,
) {
    val bg = if (isActive) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.surfaceContainer
    val fg = if (isActive) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onSurface
    val cleanName = stripFlagEmoji(node.name).ifEmpty { node.name }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = bg,
        contentColor = fg,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isActive) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    CountryFlag(extractCountryCode(node.name), width = 20.dp)
                    Text(
                        text = cleanName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (node.hasMultipleOutbounds) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Text(
                                text = "Fallback",
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = "${node.protocol.displayName()} • ${node.tls.security.displayName()} • ${node.address}:${node.port}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = fg.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Text(
                        text = node.latencyMs?.let { "$it ms" } ?: "—",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
                IconButton(onClick = onPing) {
                    Icon(Icons.Rounded.Speed, contentDescription = "Пинг", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Удалить", modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddSubscriptionDialog(
    defaultSpoof: DeviceSpoofConfig,
    systemAndroidId: String,
    onGenerateRandomHwid: () -> String,
    onDismiss: () -> Unit,
    onConfirm: (url: String, name: String?, spoofOverride: DeviceSpoofConfig?) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var useCustomDevice by remember { mutableStateOf(false) }
    var spoof by remember { mutableStateOf(defaultSpoof) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить подписку") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL подписки") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название (опционально)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Своё устройство для этой подписки", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = useCustomDevice, onCheckedChange = { useCustomDevice = it })
                }
                if (useCustomDevice) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DeviceSpoofPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = spoof.preset == preset,
                                onClick = {
                                    val (os, ver, model) = preset.defaultHeaders()
                                    spoof = spoof.copy(
                                        preset = preset,
                                        userAgent = preset.defaultUserAgent(),
                                        deviceOs = os,
                                        verOs = ver,
                                        deviceModel = model,
                                    )
                                },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = if (spoof.hwidMode == HwidMode.CUSTOM) spoof.customHwid else systemAndroidId,
                        onValueChange = {
                            spoof = spoof.copy(hwidMode = HwidMode.CUSTOM, customHwid = it)
                        },
                        label = { Text("X-HWID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        spoof = spoof.copy(hwidMode = HwidMode.CUSTOM, customHwid = onGenerateRandomHwid())
                    }) {
                        Text("Сгенерировать случайный HWID")
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = { onConfirm(url, name.ifBlank { null }, if (useCustomDevice) spoof else null) },
                enabled = url.isNotBlank(),
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubscriptionSpoofDialog(
    subName: String,
    initialOverride: DeviceSpoofConfig?,
    globalSpoof: DeviceSpoofConfig,
    systemAndroidId: String,
    onGenerateRandomHwid: () -> String,
    onDismiss: () -> Unit,
    onConfirm: (DeviceSpoofConfig?) -> Unit,
) {
    var useOverride by remember { mutableStateOf(initialOverride != null) }
    var spoof by remember { mutableStateOf(initialOverride ?: globalSpoof) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Устройство для «$subName»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Отдельный профиль устройства", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = useOverride, onCheckedChange = { useOverride = it })
                }
                if (useOverride) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DeviceSpoofPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = spoof.preset == preset,
                                onClick = {
                                    val (os, ver, model) = preset.defaultHeaders()
                                    spoof = spoof.copy(
                                        preset = preset,
                                        userAgent = preset.defaultUserAgent(),
                                        deviceOs = os,
                                        verOs = ver,
                                        deviceModel = model,
                                    )
                                },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = spoof.userAgent,
                        onValueChange = { spoof = spoof.copy(userAgent = it) },
                        label = { Text("User-Agent") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = if (spoof.hwidMode == HwidMode.CUSTOM) spoof.customHwid else systemAndroidId,
                        onValueChange = { spoof = spoof.copy(hwidMode = HwidMode.CUSTOM, customHwid = it) },
                        label = { Text("X-HWID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        spoof = spoof.copy(hwidMode = HwidMode.CUSTOM, customHwid = onGenerateRandomHwid())
                    }) {
                        Text("Новый случайный HWID")
                    }
                } else {
                    Text(
                        "Используется глобальный профиль из Настроек (${globalSpoof.deviceOs} • ${globalSpoof.deviceModel}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { onConfirm(if (useOverride) spoof else null) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
