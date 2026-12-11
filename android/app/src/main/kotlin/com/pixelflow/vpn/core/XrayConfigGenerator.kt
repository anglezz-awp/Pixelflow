package com.pixelflow.vpn.core

import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.ProtocolType
import com.pixelflow.vpn.model.RoutingPreset
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.TlsSecurity
import com.pixelflow.vpn.model.TransportType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

object XrayConfigGenerator {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun generateJsonString(
        config: AppConfig,
        node: ServerNode,
        assetsDir: File,
        pretty: Boolean = false,
    ): String {
        val obj = generate(config, node, assetsDir)
        return if (pretty) {
            json.encodeToString(JsonObject.serializer(), obj)
        } else {
            Json.encodeToString(JsonObject.serializer(), obj)
        }
    }

    fun generate(
        config: AppConfig,
        node: ServerNode,
        assetsDir: File,
    ): JsonObject {
        val log = buildJsonObject {
            put("loglevel", config.logLevel)
        }
        val stats = buildJsonObject {}
        val policy = buildJsonObject {
            put(
                "levels",
                buildJsonObject {
                    put(
                        "0",
                        buildJsonObject {
                            put("statsUserUplink", true)
                            put("statsUserDownlink", true)
                        }
                    )
                }
            )
            put(
                "system",
                buildJsonObject {
                    put("statsInboundUplink", true)
                    put("statsInboundDownlink", true)
                    put("statsOutboundUplink", true)
                    put("statsOutboundDownlink", true)
                }
            )
        }

        val inbounds = buildInbounds(config)

        val outbounds = mutableListOf<JsonElement>()
        val rawOutbounds = node.rawOutboundsJson?.let { raw ->
            runCatching { Json.parseToJsonElement(raw).jsonArray.toList() }.getOrNull()
        }
        if (!rawOutbounds.isNullOrEmpty()) {
            outbounds.addAll(rawOutbounds)
        } else {
            outbounds.add(buildProxyOutbound(node))
        }

        fun hasTag(tag: String): Boolean = outbounds.any { el ->
            (el as? JsonObject)?.get("tag")?.let { it as? JsonPrimitive }?.content == tag
        }

        if (!hasTag("direct")) {
            outbounds += buildJsonObject {
                put("tag", "direct")
                put("protocol", "freedom")
                put("settings", buildJsonObject {})
                put(
                    "streamSettings",
                    buildJsonObject {
                        put(
                            "sockopt",
                            buildJsonObject {
                                put("domainStrategy", if (config.enableIpv6) "UseIP" else "UseIPv4")
                            }
                        )
                    }
                )
            }
        }
        if (!hasTag("block")) {
            outbounds += buildJsonObject {
                put("tag", "block")
                put("protocol", "blackhole")
                put("settings", buildJsonObject {})
            }
        }
        if (!hasTag("dns-out")) {
            outbounds += buildJsonObject {
                put("tag", "dns-out")
                put("protocol", "dns")
            }
        }

        val rawBalancer = node.rawBalancerJson?.let { raw ->
            runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        }
        val rawObservatory = node.rawObservatoryJson?.let { raw ->
            runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        }

        val targetTag = node.primaryOutboundTag ?: "proxy"
        val isBalancer = (rawBalancer as? JsonArray)?.any { item ->
            (item as? JsonObject)?.get("tag")?.jsonPrimitive?.content == targetTag
        } == true
        val proxyTarget = if (isBalancer) {
            ProxyTarget.Balancer(targetTag)
        } else {
            ProxyTarget.Outbound(targetTag)
        }

        val dns = buildDns(config, assetsDir)
        val routing = XrayRoutingBuilder.build(config, assetsDir, proxyTarget, rawBalancer)

        val root = linkedMapOf<String, JsonElement>(
            "log" to log,
            "stats" to stats,
            "policy" to policy,
            "dns" to dns,
        )
        if (rawObservatory != null) {
            root["observatory"] = rawObservatory
        }
        if (config.dns.enableFakeIp) {
            root["fakedns"] = buildJsonArray {
                add(
                    buildJsonObject {
                        put("ipPool", config.dns.fakeIpInet4Range)
                        put("poolSize", 65535)
                    }
                )
            }
        }
        root["inbounds"] = inbounds
        root["outbounds"] = JsonArray(outbounds)
        root["routing"] = routing

        return JsonObject(root)
    }

    private fun buildInbounds(config: AppConfig): JsonArray {
        val destOverride = buildJsonArray {
            add(JsonPrimitive("http"))
            add(JsonPrimitive("tls"))
            add(JsonPrimitive("quic"))
            if (config.dns.enableFakeIp) {
                add(JsonPrimitive("fakedns"))
            }
        }
        val listen = if (config.allowLan) "0.0.0.0" else "127.0.0.1"

        return buildJsonArray {
            add(
                buildJsonObject {
                    put("tag", "socks-in")
                    put("listen", listen)
                    put("port", config.mixedPort)
                    put("protocol", "socks")
                    put(
                        "settings",
                        buildJsonObject {
                            put("auth", "noauth")
                            put("udp", true)
                        }
                    )
                    put(
                        "sniffing",
                        buildJsonObject {
                            put("enabled", true)
                            put("destOverride", destOverride)
                        }
                    )
                }
            )
            add(
                buildJsonObject {
                    put("tag", "http-in")
                    put("listen", listen)
                    put("port", config.httpPort)
                    put("protocol", "http")
                    put(
                        "sniffing",
                        buildJsonObject {
                            put("enabled", true)
                            put(
                                "destOverride",
                                buildJsonArray {
                                    add(JsonPrimitive("http"))
                                    add(JsonPrimitive("tls"))
                                    add(JsonPrimitive("quic"))
                                }
                            )
                        }
                    )
                }
            )
        }
    }

    private fun buildDns(config: AppConfig, assetsDir: File): JsonObject {
        val hasGeo = XrayRoutingBuilder.geoDatExists(assetsDir)
        val servers = mutableListOf<JsonElement>()

        if (config.dns.enableFakeIp) {
            servers += JsonPrimitive("fakedns")
        }
        servers += JsonPrimitive(config.dns.remoteDns)

        if (config.routingPreset == RoutingPreset.SMART_RU_DIRECT) {
            val ruDomains = if (hasGeo) {
                XrayRoutingBuilder.RU_DIRECT_DOMAINS
            } else {
                XrayRoutingBuilder.RU_DIRECT_DOMAINS.filterNot { it.startsWith("geosite:") }
            }
            servers += buildJsonObject {
                put("address", config.dns.directDns)
                put("domains", JsonArray(ruDomains.map { JsonPrimitive(it) }))
            }
        }
        servers += JsonPrimitive(config.dns.bootstrapDns)

        val queryStrategy = if (!config.enableIpv6 || config.dns.strategy == "ipv4_only") {
            "UseIPv4"
        } else {
            "UseIP"
        }

        return buildJsonObject {
            put("servers", JsonArray(servers))
            put("queryStrategy", queryStrategy)
        }
    }

    private fun buildStreamSettings(node: ServerNode): JsonObject {
        val map = linkedMapOf<String, JsonElement>()
        val network = when (node.transport.type) {
            TransportType.TCP -> "raw"
            TransportType.WS -> "ws"
            TransportType.GRPC -> "grpc"
            TransportType.HTTP_UPGRADE -> "httpupgrade"
            TransportType.XHTTP -> "xhttp"
            TransportType.QUIC -> "quic"
        }
        map["network"] = JsonPrimitive(network)

        when (node.transport.type) {
            TransportType.WS -> {
                map["wsSettings"] = buildJsonObject {
                    node.transport.path?.let { put("path", it) }
                    node.transport.host?.let { put("host", it) }
                }
            }
            TransportType.GRPC -> {
                map["grpcSettings"] = buildJsonObject {
                    node.transport.serviceName?.let { put("serviceName", it) }
                }
            }
            TransportType.HTTP_UPGRADE -> {
                map["httpupgradeSettings"] = buildJsonObject {
                    node.transport.path?.let { put("path", it) }
                    node.transport.host?.let { put("host", it) }
                }
            }
            TransportType.XHTTP -> {
                map["xhttpSettings"] = buildJsonObject {
                    node.transport.path?.let { put("path", it) }
                    node.transport.host?.let { put("host", it) }
                }
            }
            TransportType.TCP, TransportType.QUIC -> Unit
        }

        when (node.tls.security) {
            TlsSecurity.NONE -> map["security"] = JsonPrimitive("none")
            TlsSecurity.TLS -> {
                map["security"] = JsonPrimitive("tls")
                map["tlsSettings"] = buildJsonObject {
                    node.tls.serverName?.let { put("serverName", it) }
                    if (node.tls.insecure) put("allowInsecure", true)
                    node.tls.alpn?.let { list ->
                        put("alpn", JsonArray(list.map { JsonPrimitive(it) }))
                    }
                    node.tls.fingerprint?.let { put("fingerprint", it) }
                }
            }
            TlsSecurity.REALITY -> {
                map["security"] = JsonPrimitive("reality")
                map["realitySettings"] = buildJsonObject {
                    node.tls.serverName?.let { put("serverName", it) }
                    put("fingerprint", node.tls.fingerprint ?: "chrome")
                    node.tls.realityPublicKey?.let { put("publicKey", it) }
                    node.tls.realityShortId?.let { put("shortId", it) }
                }
            }
        }

        return JsonObject(map)
    }

    private fun buildProxyOutbound(node: ServerNode): JsonObject {
        val map = linkedMapOf<String, JsonElement>(
            "tag" to JsonPrimitive("proxy")
        )

        when (node.protocol) {
            ProtocolType.VLESS -> {
                val uuid = node.uuid ?: error("Отсутствует UUID для VLESS")
                map["protocol"] = JsonPrimitive("vless")
                map["settings"] = buildJsonObject {
                    put(
                        "vnext",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("address", node.address)
                                    put("port", node.port)
                                    put(
                                        "users",
                                        buildJsonArray {
                                            add(
                                                buildJsonObject {
                                                    put("id", uuid)
                                                    put("encryption", "none")
                                                    node.flow?.let { put("flow", it) }
                                                }
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
                map["streamSettings"] = buildStreamSettings(node)
            }
            ProtocolType.VMESS -> {
                val uuid = node.uuid ?: error("Отсутствует UUID для VMess")
                map["protocol"] = JsonPrimitive("vmess")
                map["settings"] = buildJsonObject {
                    put(
                        "vnext",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("address", node.address)
                                    put("port", node.port)
                                    put(
                                        "users",
                                        buildJsonArray {
                                            add(
                                                buildJsonObject {
                                                    put("id", uuid)
                                                    put("alterId", node.alterId ?: 0)
                                                    put("security", node.method ?: "auto")
                                                }
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
                map["streamSettings"] = buildStreamSettings(node)
            }
            ProtocolType.TROJAN -> {
                val pw = node.password ?: error("Отсутствует пароль для Trojan")
                map["protocol"] = JsonPrimitive("trojan")
                map["settings"] = buildJsonObject {
                    put(
                        "servers",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("address", node.address)
                                    put("port", node.port)
                                    put("password", pw)
                                }
                            )
                        }
                    )
                }
                map["streamSettings"] = buildStreamSettings(node)
            }
            ProtocolType.SHADOWSOCKS -> {
                val method = node.method ?: error("Отсутствует метод шифрования для Shadowsocks")
                val pw = node.password ?: error("Отсутствует пароль для Shadowsocks")
                map["protocol"] = JsonPrimitive("shadowsocks")
                map["settings"] = buildJsonObject {
                    put(
                        "servers",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("address", node.address)
                                    put("port", node.port)
                                    put("method", method)
                                    put("password", pw)
                                }
                            )
                        }
                    )
                }
                map["streamSettings"] = buildStreamSettings(node)
            }
            ProtocolType.WIREGUARD -> {
                val priv = node.wgPrivateKey ?: error("Отсутствует privateKey для WireGuard")
                val pub = node.wgPeerPublicKey ?: error("Отсутствует publicKey для WireGuard")
                map["protocol"] = JsonPrimitive("wireguard")
                map["settings"] = buildJsonObject {
                    put("secretKey", priv)
                    put(
                        "address",
                        JsonArray((node.wgLocalAddress ?: listOf("10.0.0.2/32")).map { JsonPrimitive(it) })
                    )
                    put(
                        "peers",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("endpoint", "${node.address}:${node.port}")
                                    put("publicKey", pub)
                                    node.wgPresharedKey?.let { put("preSharedKey", it) }
                                }
                            )
                        }
                    )
                    put("mtu", node.wgMtu ?: 1420)
                    node.wgReserved?.let { res ->
                        put("reserved", JsonArray(res.map { JsonPrimitive(it) }))
                    }
                }
            }
            ProtocolType.HYSTERIA2, ProtocolType.TUIC -> {
                error("Протокол ${node.protocol.displayName()} пока не поддерживается встроенным Xray-core")
            }
        }

        if (node.mux?.enabled == true) {
            map["mux"] = buildJsonObject {
                put("enabled", true)
                put("concurrency", node.mux.maxConnections ?: 8)
            }
        }

        return JsonObject(map)
    }
}
