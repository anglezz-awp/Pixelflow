package com.pixelflow.vpn.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image as ComposeImage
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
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

private fun createSubscriptionQr(url: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 640, 640)
    Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565).also { bitmap ->
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
    }
}.getOrNull()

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
    var collapsedSubs by remember { mutableStateOf<Set<String>>(emptySet()) }

    val subscriptions = store.subscriptions
    // Группируем серверы по подпискам (с фолбэком по nodeIds для старых сохранённых данных),
    // чтобы серверы подписок не терялись при фильтре "Все".
    val nodesBySub = remember(store.servers, subscriptions) {
        val claimed = mutableSetOf<String>()
        subscriptions.associate { sub ->
            val direct = store.servers.filter { it.subscriptionId == sub.id }
            val candidates = if (direct.isNotEmpty()) {
                direct
            } else {
                store.servers.filter { it.subscriptionId == null && it.id in sub.nodeIds }
            }
            val nodes = candidates.filter { it.id !in claimed }
            claimed += nodes.map { it.id }
            sub.id to nodes
        }
    }
    val claimedIds = nodesBySub.values.flatten().mapTo(mutableSetOf()) { it.id }
    val unclaimedServers = store.servers.filter { it.id !in claimedIds }
    val manualServers = store.servers.filter { it.subscriptionId == null }
    val activeSub = subscriptions.firstOrNull { it.id == selectedFilter }
    val allMode = selectedFilter == "all"

    val filtered: List<ServerNode> = when {
        allMode -> store.servers
        activeSub != null -> nodesBySub[activeSub.id].orEmpty()
        selectedFilter == "manual" -> manualServers
        else -> emptyList()
    }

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
                    val count = nodesBySub[sub.id]?.size ?: sub.nodeIds.size
                    FilterChip(
                        selected = selectedFilter == sub.id,
                        onClick = { onSelectFilter(sub.id) },
                        label = { Text("${sub.name} ($count)") },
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

        fun LazyListScope.serverCard(node: ServerNode, keyPrefix: String) {
            item(key = "${keyPrefix}_${node.id}") {
                ServerCardItem(
                    node = node,
                    isActive = node.id == store.config.activeServerId,
                    onClick = { onSelectServer(node.id) },
                    onPing = { onPingServer(node.id) },
                    onDelete = { onDeleteServer(node.id) },
                )
            }
        }

        fun LazyListScope.emptyServersCard(key: String) {
            item(key = key) {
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
        }

        if (allMode) {
            // "Все серверы": карточка каждой подписки + её серверы (аккордеон).
            subscriptions.forEach { sub ->
                val nodes = nodesBySub[sub.id].orEmpty()
                val expanded = sub.id !in collapsedSubs
                item(key = "sub_${sub.id}") {
                    SubscriptionInfoCard(
                        sub = sub,
                        nodeCount = nodes.size,
                        globalSpoof = store.config.deviceSpoof,
                        showToggle = true,
                        expanded = expanded,
                        onToggle = {
                            collapsedSubs = if (expanded) collapsedSubs + sub.id else collapsedSubs - sub.id
                        },
                        onUpdate = { onUpdateSubscription(sub.id) },
                        onSpoof = { spoofDialogSub = sub },
                        onDelete = { onDeleteSubscription(sub.id) },
                    )
                }
                if (expanded) {
                    if (nodes.isEmpty()) {
                        item(key = "sub_empty_${sub.id}") {
                            Text(
                                text = "Серверы подписки «${sub.name}» не загружены. Нажмите «Обновить».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        nodes.forEach { node -> serverCard(node, "sub_${sub.id}") }
                    }
                }
            }

            if (unclaimedServers.isNotEmpty()) {
                item(key = "unclaimed_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Добавленные вручную", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${unclaimedServers.size} узел.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                unclaimedServers.forEach { node -> serverCard(node, "unclaimed") }
            }

            if (store.servers.isEmpty()) {
                emptyServersCard("empty_all")
            }
        } else {
            if (activeSub != null) {
                val nodes = nodesBySub[activeSub.id].orEmpty()
                item(key = "sub_${activeSub.id}") {
                    SubscriptionInfoCard(
                        sub = activeSub,
                        nodeCount = nodes.size,
                        globalSpoof = store.config.deviceSpoof,
                        showToggle = false,
                        expanded = true,
                        onToggle = {},
                        onUpdate = { onUpdateSubscription(activeSub.id) },
                        onSpoof = { spoofDialogSub = activeSub },
                        onDelete = { onDeleteSubscription(activeSub.id) },
                    )
                }
                if (nodes.isEmpty()) {
                    emptyServersCard("empty_sub_${activeSub.id}")
                } else {
                    nodes.forEach { node -> serverCard(node, "sub_${activeSub.id}") }
                }
            } else if (filtered.isEmpty()) {
                emptyServersCard("empty_filtered")
            } else {
                filtered.forEach { node -> serverCard(node, "filtered") }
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
private fun SubscriptionInfoCard(
    sub: SubscriptionGroup,
    nodeCount: Int,
    globalSpoof: DeviceSpoofConfig,
    showToggle: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onUpdate: () -> Unit,
    onSpoof: () -> Unit,
    onDelete: () -> Unit,
) {
    var showShareDialog by remember(sub.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val qrBitmap = remember(sub.url) { createSubscriptionQr(sub.url) }
    val ui = sub.userInfo
    val used = ui?.let { it.upload + it.download } ?: 0L
    val total = ui?.total ?: 0L
    val remaining = if (total > 0L) (total - used).coerceAtLeast(0L) else 0L
    val ratio = if (total > 0L) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val activeSpoof = sub.overrideSpoof ?: globalSpoof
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sub.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$nodeCount узел.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                if (showToggle) {
                    IconButton(
                        onClick = onToggle,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "Свернуть серверы подписки" else "Развернуть серверы подписки",
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            sub.operatorNotice?.let { notice ->
                Text(
                    text = "Сообщение оператора: $notice",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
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
                OutlinedButton(onClick = { showShareDialog = true }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Поделиться")
                }
                FilledTonalButton(onClick = onUpdate) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Обновить")
                }
                OutlinedButton(onClick = onSpoof) {
                    Icon(Icons.Rounded.DevicesOther, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Маскировка")
                }
                TextButton(onClick = onDelete) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Поделиться подпиской") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Ссылка даёт доступ к подписке. Отправляйте её только тем, кому доверяете.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (qrBitmap != null) {
                        ComposeImage(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR-код подписки ${sub.name}",
                            modifier = Modifier.size(220.dp),
                        )
                    } else {
                        Text("Не удалось создать QR-код")
                    }
                    Text(
                        text = sub.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, sub.url)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Поделиться подпиской"))
                    showShareDialog = false
                }) {
                    Text("Отправить ссылку")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText(sub.name, sub.url))
                        android.widget.Toast.makeText(context, "Ссылка скопирована", android.widget.Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Копировать")
                    }
                    TextButton(onClick = { showShareDialog = false }) {
                        Text("Закрыть")
                    }
                }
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
