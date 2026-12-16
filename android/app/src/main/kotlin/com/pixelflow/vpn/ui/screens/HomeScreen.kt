package com.pixelflow.vpn.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelflow.vpn.model.CoreState
import com.pixelflow.vpn.model.CoreStatus
import com.pixelflow.vpn.model.IpCheckResult
import com.pixelflow.vpn.model.PersistedStore
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.TrafficPoint
import com.pixelflow.vpn.model.TrafficStats
import com.pixelflow.vpn.ui.GeoDownloadState
import com.pixelflow.vpn.ui.MemoryMetrics
import com.pixelflow.vpn.ui.components.CountryFlag
import com.pixelflow.vpn.ui.components.TrafficChart
import com.pixelflow.vpn.ui.components.extractCountryCode
import com.pixelflow.vpn.ui.components.formatBytes
import com.pixelflow.vpn.ui.components.formatSpeed
import com.pixelflow.vpn.ui.components.stripFlagEmoji
import java.util.Locale

private fun formatElapsed(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

@Composable
fun HomeScreen(
    store: PersistedStore,
    status: CoreStatus,
    traffic: TrafficStats,
    trafficHistory: List<TrafficPoint>,
    sessionSec: Long,
    memoryMetrics: MemoryMetrics,
    ipInfo: IpCheckResult?,
    ipChecking: Boolean,
    pingingActive: Boolean,
    geoDownload: GeoDownloadState?,
    onConnectClick: () -> Unit,
    onActiveServerClick: () -> Unit,
    onPingActiveClick: () -> Unit,
    onCheckIpClick: () -> Unit,
) {
    val activeServer: ServerNode? = store.servers.firstOrNull { it.id == store.config.activeServerId }
        ?: store.servers.firstOrNull()
    val isConnected = status.state == CoreState.CONNECTED
    val isBusy = status.state == CoreState.CONNECTING || status.state == CoreState.DISCONNECTING
    var showAppMetricsOnly by remember { mutableStateOf(true) }

    val (statusTitle, statusSubtitle) = when (status.state) {
        CoreState.CONNECTED -> "Защищено" to "Трафик шифруется через Xray-core"
        CoreState.CONNECTING -> "Подключение..." to "Запуск Xray-core и поднятие туннеля"
        CoreState.DISCONNECTING -> "Отключение..." to "Остановка ядра и закрытие туннеля"
        CoreState.ERROR -> "Ошибка запуска" to (status.lastError ?: "Проверьте конфигурацию и логи")
        CoreState.DISCONNECTED -> "Не подключено" to "Готово к защищённому соединению"
    }

    val heroBg by animateColorAsState(
        targetValue = if (isConnected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = tween(300),
        label = "heroBg",
    )
    val heroFg by animateColorAsState(
        targetValue = if (isConnected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(300),
        label = "heroFg",
    )

    val fabWidth by animateDpAsState(
        targetValue = if (isBusy) 72.dp else 216.dp,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "fabWidth",
    )
    val fabRadius by animateDpAsState(
        targetValue = when {
            isBusy -> 36.dp
            isConnected -> 18.dp
            else -> 28.dp
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "fabRadius",
    )
    val fabBg by animateColorAsState(
        targetValue = when {
            isBusy -> MaterialTheme.colorScheme.secondaryContainer
            isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(300),
        label = "fabBg",
    )
    val fabFg by animateColorAsState(
        targetValue = when {
            isBusy -> MaterialTheme.colorScheme.onSecondaryContainer
            isConnected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.onPrimary
        },
        animationSpec = tween(300),
        label = "fabFg",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (geoDownload != null) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Обновление ${geoDownload.fileName}...", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { geoDownload.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Expressive Hero Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = heroBg,
            contentColor = heroFg,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (isConnected) Icons.Rounded.VerifiedUser else Icons.Rounded.GppMaybe,
                        contentDescription = null,
                        tint = if (isConnected) heroFg else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(statusTitle, style = MaterialTheme.typography.headlineSmall)
                }

                Text(
                    text = status.lastError ?: statusSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = heroFg.copy(alpha = 0.85f),
                )

                // Morphing Connect FAB centered
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(fabRadius),
                        color = fabBg,
                        contentColor = fabFg,
                        modifier = Modifier
                            .width(fabWidth)
                            .height(68.dp)
                            .clip(RoundedCornerShape(fabRadius))
                            .clickable(enabled = !isBusy) { onConnectClick() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    color = fabFg,
                                    strokeWidth = 3.dp,
                                )
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isConnected) Icons.Rounded.PowerSettingsNew else Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Text(
                                        text = if (isConnected) "Отключить" else "Подключить",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = when {
                            isConnected -> "Сессия: ${formatElapsed(sessionSec)}"
                            activeServer != null -> "${activeServer.protocol.displayName()} • ${activeServer.address}"
                            else -> "Сервер не выбран"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = heroFg.copy(alpha = 0.8f),
                    )
                }
            }
        }

        // Active Server Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .clickable { onActiveServerClick() },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Активный сервер",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (activeServer != null) {
                            CountryFlag(extractCountryCode(activeServer.name), width = 24.dp)
                            Text(
                                text = stripFlagEmoji(activeServer.name).ifEmpty { activeServer.name },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = "Нажмите, чтобы добавить сервер",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                    Text(
                        text = if (activeServer != null) {
                            "${activeServer.protocol.displayName()} • ${activeServer.tls.security.displayName()} • ${activeServer.address}:${activeServer.port}"
                        } else {
                            "Подписки, ссылки или QR-код"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (activeServer != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = !pingingActive) { onPingActiveClick() },
                        ) {
                            Text(
                                text = when {
                                    pingingActive -> "..."
                                    activeServer.latencyMs != null -> "${activeServer.latencyMs} ms"
                                    else -> "ping"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Speed & Session Stats Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Скорость (↓ / ↑)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "↓ ${formatSpeed(traffic.downBytesPerSec)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "↑ ${formatSpeed(traffic.upBytesPerSec)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "За сессию",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "↓ ${formatBytes(traffic.totalDownBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "↑ ${formatBytes(traffic.totalUpBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        // Memory + Latency + IP Check Card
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
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showAppMetricsOnly = !showAppMetricsOnly },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column {
                                Text("RAM", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = if (showAppMetricsOnly) {
                                        String.format(Locale.US, "%.0f MB", memoryMetrics.appRamMb)
                                    } else {
                                        String.format(Locale.US, "%.1f / %.1f GB", memoryMetrics.sysUsedGb, memoryMetrics.sysTotalGb)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(
                                    text = if (showAppMetricsOnly) "Pixelflow" else "Устройство",
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !pingingActive) { onPingActiveClick() },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "Пинг узла",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        pingingActive -> "..."
                                        activeServer?.latencyMs != null -> "${activeServer.latencyMs} ms"
                                        else -> "Проверить"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            if (pingingActive) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "Обновить пинг",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ipInfo != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CountryFlag(ipInfo.countryCode, width = 20.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = ipInfo.ip,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = ipInfo.country,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    FilledTonalButton(
                        onClick = onCheckIpClick,
                        enabled = !ipChecking,
                        contentPadding = ButtonDefaults.ContentPadding,
                    ) {
                        Text(if (ipChecking) "Проверка..." else "Проверить IP", maxLines = 1)
                    }
                }
            }
        }

        // Live Traffic Chart Card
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
                    Text("Трафик в реальном времени", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("● DL", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text("● UL", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
                TrafficChart(history = trafficHistory)
            }
        }
    }
}
