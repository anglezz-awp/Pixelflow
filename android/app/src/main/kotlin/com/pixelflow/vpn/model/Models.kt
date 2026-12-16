package com.pixelflow.vpn.model

import android.os.Build
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ProtocolType {
    VLESS,
    VMESS,
    TROJAN,
    SHADOWSOCKS,
    HYSTERIA2,
    TUIC,
    WIREGUARD;

    fun displayName(): String = when (this) {
        VLESS -> "VLESS"
        VMESS -> "VMess"
        TROJAN -> "Trojan"
        SHADOWSOCKS -> "Shadowsocks"
        HYSTERIA2 -> "Hysteria2"
        TUIC -> "TUIC"
        WIREGUARD -> "WireGuard"
    }
}

@Serializable
enum class TransportType {
    TCP,
    WS,
    GRPC,
    HTTP_UPGRADE,
    XHTTP,
    QUIC
}

@Serializable
enum class TlsSecurity {
    NONE,
    TLS,
    REALITY;

    fun displayName(): String = when (this) {
        NONE -> "NONE"
        TLS -> "TLS"
        REALITY -> "REALITY"
    }
}

@Serializable
data class TransportConfig(
    val type: TransportType = TransportType.TCP,
    val path: String? = null,
    val host: String? = null,
    val serviceName: String? = null,
    val headers: Map<String, String>? = null,
)

@Serializable
data class TlsConfig(
    val security: TlsSecurity = TlsSecurity.NONE,
    val serverName: String? = null,
    val alpn: List<String>? = null,
    val fingerprint: String? = null,
    val insecure: Boolean = false,
    val realityPublicKey: String? = null,
    val realityShortId: String? = null,
)

@Serializable
data class MuxConfig(
    val enabled: Boolean = false,
    val protocol: String = "h2mux",
    val maxConnections: Int? = 4,
    val minStreams: Int? = null,
    val padding: Boolean = false,
)

@Serializable
data class ServerNode(
    val id: String = UUID.randomUUID().toString(),
    val subscriptionId: String? = null,
    val name: String,
    val protocol: ProtocolType,
    val address: String,
    val port: Int,
    val uuid: String? = null,
    val password: String? = null,
    val method: String? = null,
    val alterId: Int? = null,
    val flow: String? = null,
    val obfs: String? = null,
    val obfsPassword: String? = null,
    val upMbps: Int? = null,
    val downMbps: Int? = null,
    val congestionControl: String? = null,
    val wgPrivateKey: String? = null,
    val wgPeerPublicKey: String? = null,
    val wgPresharedKey: String? = null,
    val wgLocalAddress: List<String>? = null,
    val wgReserved: List<Int>? = null,
    val wgMtu: Int? = null,
    val transport: TransportConfig = TransportConfig(),
    val tls: TlsConfig = TlsConfig(),
    val mux: MuxConfig? = null,
    val rawUri: String? = null,
    val latencyMs: Int? = null,
    val rawOutboundsJson: String? = null,
    val rawBalancerJson: String? = null,
    val rawObservatoryJson: String? = null,
    val primaryOutboundTag: String? = null,
    val hasMultipleOutbounds: Boolean = false,
)

@Serializable
data class SubscriptionUserInfo(
    val upload: Long = 0,
    val download: Long = 0,
    val total: Long = 0,
    val expire: Long? = null,
)

@Serializable
enum class DeviceSpoofPreset(val label: String) {
    WINDOWS_DESKTOP("Windows 11 ПК"),
    IPHONE_IOS("iPhone (iOS)"),
    MACOS("macOS"),
    ANDROID_REAL("Android (реальный)"),
    CUSTOM("Свой профиль");

    fun defaultHeaders(): Triple<String, String, String> = when (this) {
        WINDOWS_DESKTOP -> Triple("Windows", "11", "Desktop")
        IPHONE_IOS -> Triple("iOS", "18.2", "iPhone16,2")
        MACOS -> Triple("macOS", "15.2", "MacBookPro18,1")
        ANDROID_REAL -> Triple("Android", Build.VERSION.RELEASE ?: "14", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        CUSTOM -> Triple("Windows", "11", "Desktop")
    }

    fun defaultUserAgent(): String = when (this) {
        WINDOWS_DESKTOP -> "v2rayN/7.10.5"
        IPHONE_IOS -> "Happ/2.4.1"
        MACOS -> "Karing/1.0.34"
        ANDROID_REAL -> "v2rayNG/1.9.16"
        CUSTOM -> "INCY/4.0.3"
    }
}

@Serializable
enum class HwidMode {
    SYSTEM_ANDROID_ID,
    CUSTOM
}

@Serializable
data class DeviceSpoofConfig(
    val preset: DeviceSpoofPreset = DeviceSpoofPreset.WINDOWS_DESKTOP,
    val userAgent: String = "INCY/4.0.3",
    val hwidMode: HwidMode = HwidMode.SYSTEM_ANDROID_ID,
    val customHwid: String = "",
    val deviceOs: String = "Windows",
    val verOs: String = "11",
    val deviceModel: String = "Desktop",
    val tryFallbackUserAgents: Boolean = true,
) {
    fun resolveHwid(systemAndroidId: String): String = when (hwidMode) {
        HwidMode.CUSTOM -> customHwid.trim().ifEmpty { systemAndroidId }
        HwidMode.SYSTEM_ANDROID_ID -> systemAndroidId
    }
}

@Serializable
data class SubscriptionGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val updatedAt: Long,
    val autoUpdateHours: Int = 24,
    val userInfo: SubscriptionUserInfo? = null,
    val nodeIds: List<String> = emptyList(),
    val overrideSpoof: DeviceSpoofConfig? = null,
    val operatorNotice: String? = null,
)

@Serializable
enum class RuleMatchType(val label: String) {
    DOMAIN("Точный домен"),
    DOMAIN_SUFFIX("Доменный суффикс"),
    DOMAIN_KEYWORD("Ключевое слово"),
    IP_CIDR("IP / CIDR"),
    RULE_SET("Rule-set")
}

@Serializable
enum class RuleAction(val label: String) {
    PROXY("Proxy"),
    DIRECT("Direct"),
    BLOCK("Block")
}

@Serializable
data class RoutingRule(
    val id: String = UUID.randomUUID().toString(),
    val enabled: Boolean = true,
    val matchType: RuleMatchType,
    val values: List<String>,
    val action: RuleAction,
    val comment: String? = null,
)

@Serializable
enum class RoutingPreset(val label: String) {
    SMART_RU_DIRECT("Умный обход (РФ напрямую)"),
    GLOBAL_PROXY("Глобальный прокси"),
    TARGETED_PROXY("Точечный режим")
}

@Serializable
enum class SplitTunnelMode(val label: String) {
    DISABLED("Выключено"),
    EXCLUDE_SELECTED("Исключить выбранные (Direct)"),
    INCLUDE_ONLY_SELECTED("Только выбранные (Proxy)")
}

@Serializable
data class SplitTunnelingConfig(
    val mode: SplitTunnelMode = SplitTunnelMode.DISABLED,
    val packages: List<String> = emptyList(),
)

@Serializable
enum class PingMethod(val label: String, val description: String) {
    TCP("TCP", "TCP-подключение к адресу и порту сервера"),
    ICMP("ICMP", "ICMP echo-запрос (системный ping)"),
    HTTP("HTTP", "HTTP HEAD-запрос к серверу"),
    HTTP_GET("HTTP GET", "HTTP GET-запрос к серверу"),
}

@Serializable
data class DnsConfig(
    val remoteDns: String = "https://1.1.1.1/dns-query",
    val directDns: String = "https://77.88.8.8/dns-query",
    val bootstrapDns: String = "77.88.8.8",
    val enableFakeIp: Boolean = false,
    val fakeIpInet4Range: String = "198.18.0.0/15",
    val fakeIpInet6Range: String = "fc00::/18",
    val strategy: String = "prefer_ipv4",
)

@Serializable
enum class ProxyMode(val label: String) {
    VPN_TUN("VPN (весь трафик)"),
    LOCAL_PROXY("Локальный прокси")
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("Системная"),
    LIGHT("Светлая"),
    DARK("Тёмная")
}

@Serializable
enum class ThemeStyle(val label: String) {
    TONAL_SPOT("Tonal Spot (Цветной акцент)"),
    MONOCHROME("Monochrome (Пиксельный монохром)")
}

@Serializable
data class ThemeConfig(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val style: ThemeStyle = ThemeStyle.TONAL_SPOT,
    val useDynamicColor: Boolean = true,
    val seedColorHex: String = "#6750A4",
)

@Serializable
data class AppConfig(
    val activeServerId: String? = null,
    val proxyMode: ProxyMode = ProxyMode.VPN_TUN,
    val routingPreset: RoutingPreset = RoutingPreset.SMART_RU_DIRECT,
    val customRules: List<RoutingRule> = emptyList(),
    val splitTunneling: SplitTunnelingConfig = SplitTunnelingConfig(),
    val dns: DnsConfig = DnsConfig(),
    val theme: ThemeConfig = ThemeConfig(),
    val mixedPort: Int = 2080,
    val httpPort: Int = 2081,
    val allowLan: Boolean = false,
    val enableIpv6: Boolean = false,
    val tunMtu: Int = 1500,
    val autoConnectOnBoot: Boolean = false,
    val logLevel: String = "warning",
    val deviceSpoof: DeviceSpoofConfig = DeviceSpoofConfig(),
    val autoUpdateSubHours: Int = 0,
    val batterySaverStatsOnlyForeground: Boolean = true,
    val pingMethod: PingMethod = PingMethod.TCP,
)

@Serializable
data class PersistedStore(
    val config: AppConfig = AppConfig(),
    val servers: List<ServerNode> = emptyList(),
    val subscriptions: List<SubscriptionGroup> = emptyList(),
)

enum class CoreState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class CoreStatus(
    val state: CoreState = CoreState.DISCONNECTED,
    val activeServerId: String? = null,
    val proxyMode: ProxyMode = ProxyMode.VPN_TUN,
    val coreVersion: String? = null,
    val startedAtEpochSec: Long? = null,
    val lastError: String? = null,
)

data class TrafficStats(
    val upBytesPerSec: Long = 0,
    val downBytesPerSec: Long = 0,
    val totalUpBytes: Long = 0,
    val totalDownBytes: Long = 0,
)

data class TrafficPoint(
    val up: Long,
    val down: Long,
)

data class LogEntry(
    val timestamp: String,
    val level: String,
    val message: String,
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

data class IpCheckResult(
    val ip: String,
    val country: String,
    val countryCode: String,
)

data class CoreAssetsStatus(
    val xrayVersion: String?,
    val geoIpInstalled: Boolean,
    val geoSiteInstalled: Boolean,
)

enum class NavTab(val label: String) {
    HOME("Главная"),
    SERVERS("Серверы"),
    ROUTING("Маршруты"),
    SETTINGS("Настройки")
}
