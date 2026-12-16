package com.pixelflow.vpn.core

import android.util.Base64
import com.pixelflow.vpn.model.MuxConfig
import com.pixelflow.vpn.model.ProtocolType
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.SubscriptionUserInfo
import com.pixelflow.vpn.model.TlsConfig
import com.pixelflow.vpn.model.TlsSecurity
import com.pixelflow.vpn.model.TransportConfig
import com.pixelflow.vpn.model.TransportType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.yaml.snakeyaml.Yaml
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object ServerParser {
    private val json = Json { ignoreUnknownKeys = true }

    private val KNOWN_SCHEMES = listOf(
        "vless://",
        "vmess://",
        "trojan://",
        "ss://",
        "hysteria2://",
        "hy2://",
        "tuic://",
        "wireguard://",
        "wg://",
    )

    fun decodeBase64Bytes(input: String): ByteArray {
        val cleaned = input.filterNot { it.isWhitespace() }
        require(cleaned.isNotEmpty()) { "Пустая Base64 строка" }
        val normalized = cleaned.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return Base64.decode(padded, Base64.DEFAULT)
    }

    fun decodeBase64Str(input: String): String =
        String(decodeBase64Bytes(input), StandardCharsets.UTF_8)

    fun parseSubscriptionUserInfo(header: String?): SubscriptionUserInfo? {
        if (header.isNullOrBlank()) return null
        var upload = 0L
        var download = 0L
        var total = 0L
        var expire: Long? = null
        var found = false

        for (part in header.split(';')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx).trim().lowercase()
            val value = part.substring(idx + 1).trim()
            when (key) {
                "upload" -> value.toLongOrNull()?.let { upload = it; found = true }
                "download" -> value.toLongOrNull()?.let { download = it; found = true }
                "total" -> value.toLongOrNull()?.let { total = it; found = true }
                "expire" -> value.toLongOrNull()?.let { expire = it; found = true }
            }
        }
        return if (found) SubscriptionUserInfo(upload, download, total, expire) else null
    }

    fun parseProfileTitle(header: String?): String? {
        val trimmed = header?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("base64:", ignoreCase = true)) {
            val encoded = trimmed.substring(7)
            runCatching { decodeBase64Str(encoded).trim() }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        return percentDecode(trimmed)
    }

    fun isPlaceholderNode(node: ServerNode): Boolean {
        val addr = node.address.trim()
        return addr == "0.0.0.0" || addr == "127.0.0.1" || node.port <= 1
    }

    fun parseImportText(raw: String): List<ServerNode> {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Пустой ввод" }

        val directLines = trimmed.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && hasKnownScheme(it) }

        if (directLines.isNotEmpty()) {
            val nodes = mutableListOf<ServerNode>()
            var lastErr: Throwable? = null
            for (line in directLines) {
                runCatching { parseSingleUri(line) }
                    .onSuccess { if (!isPlaceholderNode(it)) nodes += it }
                    .onFailure { lastErr = it }
            }
            if (nodes.isNotEmpty()) return nodes.distinctBy { it.rawUri?.trim() }
            throw IllegalArgumentException(lastErr?.message ?: "Не найдено рабочих серверов")
        }

        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            runCatching { parseXrayJsonProfiles(trimmed) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
            val wrappedNodes = runCatching {
                parseWrappedSubscriptionJson(json.parseToJsonElement(trimmed))
            }.getOrDefault(emptyList())
            if (wrappedNodes.isNotEmpty()) return wrappedNodes.distinctBy { it.id }
            throw IllegalArgumentException("В JSON-ответе не найдено серверов или ссылок подписки")
        }

        if (looksLikeClashYaml(trimmed)) {
            return parseClashYaml(trimmed)
        }

        val decoded = runCatching { decodeBase64Str(trimmed).trim() }.getOrNull()
        if (!decoded.isNullOrEmpty()) {
            if (decoded.startsWith("[") || decoded.startsWith("{")) {
                runCatching { parseXrayJsonProfiles(decoded) }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { return it }
                val wrappedNodes = runCatching {
                    parseWrappedSubscriptionJson(json.parseToJsonElement(decoded))
                }.getOrDefault(emptyList())
                if (wrappedNodes.isNotEmpty()) return wrappedNodes.distinctBy { it.id }
            }
            if (looksLikeClashYaml(decoded)) {
                return parseClashYaml(decoded)
            }
            val nodes = mutableListOf<ServerNode>()
            for (line in decoded.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
                if (hasKnownScheme(line)) {
                    runCatching { parseSingleUri(line) }
                        .getOrNull()
                        ?.takeIf { !isPlaceholderNode(it) }
                        ?.let { nodes += it }
                }
            }
            if (nodes.isNotEmpty()) return nodes.distinctBy { it.rawUri?.trim() }
        }

        throw IllegalArgumentException("Нераспознанный формат данных")
    }

    private fun parseWrappedSubscriptionJson(element: JsonElement): List<ServerNode> = when (element) {
        is JsonPrimitive -> {
            val value = element.contentOrNull?.trim().orEmpty()
            if (value.isEmpty()) emptyList()
            else runCatching { parseImportText(value) }.getOrDefault(emptyList())
        }
        is JsonArray -> {
            val strings = element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            if (strings.isNotEmpty() && strings.size == element.size) {
                strings.flatMap { value -> runCatching { parseImportText(value) }.getOrDefault(emptyList()) }
            } else {
                element.flatMap { parseWrappedSubscriptionJson(it) }
            }
        }
        is JsonObject -> {
            val clashNodes = runCatching {
                parseClashYaml(Json.encodeToString(JsonElement.serializer(), element))
            }.getOrNull()
            if (!clashNodes.isNullOrEmpty()) clashNodes
            else {
                val profileNodes = parseXrayProfileNodes(element)
                if (profileNodes.isNotEmpty()) profileNodes
                else listOf(
                    "data", "content", "subscription", "config", "message", "text", "result",
                    "response", "payload", "items", "configs", "servers", "proxies",
                )
                    .mapNotNull { element[it] }
                    .flatMap { parseWrappedSubscriptionJson(it) }
            }
        }
        else -> emptyList()
    }

    fun parseSingleUri(uri: String): ServerNode {
        val trimmed = uri.trim()
        val lower = trimmed.lowercase()
        val node = when {
            lower.startsWith("vless://") -> parseVless(trimmed)
            lower.startsWith("vmess://") -> parseVmess(trimmed)
            lower.startsWith("trojan://") -> parseTrojan(trimmed)
            lower.startsWith("ss://") -> parseShadowsocks(trimmed)
            lower.startsWith("hysteria2://") || lower.startsWith("hy2://") -> parseHysteria2(trimmed)
            lower.startsWith("tuic://") -> parseTuic(trimmed)
            lower.startsWith("wireguard://") || lower.startsWith("wg://") -> parseWireguard(trimmed)
            else -> throw IllegalArgumentException("Неподдерживаемая схема: ${trimmed.substringBefore("://")}")
        }
        require(node.address.isNotBlank() && node.address.none { it.isWhitespace() }) { "Некорректный хост" }
        require(node.port in 1..65535) { "Некорректный порт" }
        return node
    }

    private fun hasKnownScheme(line: String): Boolean {
        val lower = line.lowercase()
        return KNOWN_SCHEMES.any { lower.startsWith(it) }
    }

    private fun looksLikeClashYaml(text: String): Boolean =
        text.lines().any { it.trimStart().startsWith("proxies:") }

    private fun percentDecode(s: String): String = runCatching {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(s)

    private fun parseQueryMap(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = percentDecode(pair.substring(0, idx))
                val v = percentDecode(pair.substring(idx + 1))
                map[k] = v
            } else {
                map[percentDecode(pair)] = ""
            }
        }
        return map
    }

    private fun isTruthy(v: String?): Boolean =
        v?.lowercase() in listOf("1", "true", "yes")

    private fun parseAlpn(v: String?): List<String>? =
        v?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }

    private fun parseTransportType(s: String?): TransportType = when (s?.lowercase()) {
        "ws", "websocket" -> TransportType.WS
        "grpc" -> TransportType.GRPC
        "httpupgrade" -> TransportType.HTTP_UPGRADE
        "xhttp", "splithttp" -> TransportType.XHTTP
        "quic" -> TransportType.QUIC
        else -> TransportType.TCP
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        val trimmed = hostPort.trim()
        if (trimmed.startsWith("[")) {
            val endBracket = trimmed.indexOf(']')
            require(endBracket > 0) { "Некорректный IPv6 адрес" }
            val host = trimmed.substring(1, endBracket)
            val portPart = trimmed.substring(endBracket + 1).removePrefix(":")
            val port = portPart.toIntOrNull() ?: throw IllegalArgumentException("Некорректный порт")
            return host to port
        }
        val colon = trimmed.lastIndexOf(':')
        require(colon > 0) { "Отсутствует порт в $trimmed" }
        val host = trimmed.substring(0, colon)
        val port = trimmed.substring(colon + 1).toIntOrNull()
            ?: throw IllegalArgumentException("Некорректный порт")
        return host to port
    }

    private fun parseUrlParts(raw: String): URI = URI(raw)

    private fun decodeFragmentName(uri: URI, fallbackHost: String, fallbackPort: Int): String =
        uri.rawFragment?.let { percentDecode(it) }?.trim()?.takeIf { it.isNotEmpty() }
            ?: "$fallbackHost:$fallbackPort"

    private fun parseVless(uri: String): ServerNode {
        val parsed = parseUrlParts(uri)
        val address = parsed.host?.trim('[', ']') ?: throw IllegalArgumentException("Нет хоста в VLESS")
        val port = if (parsed.port > 0) parsed.port else 443
        val uuid = parsed.userInfo?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Нет UUID в VLESS")
        val q = parseQueryMap(parsed.rawQuery)

        val sec = when (q["security"]?.lowercase()) {
            "reality" -> TlsSecurity.REALITY
            "tls" -> TlsSecurity.TLS
            else -> TlsSecurity.NONE
        }

        return ServerNode(
            name = decodeFragmentName(parsed, address, port),
            protocol = ProtocolType.VLESS,
            address = address,
            port = port,
            uuid = uuid,
            flow = q["flow"]?.takeIf { it.isNotEmpty() },
            transport = TransportConfig(
                type = parseTransportType(q["type"]),
                path = q["path"]?.takeIf { it.isNotEmpty() },
                host = q["host"]?.takeIf { it.isNotEmpty() },
                serviceName = q["serviceName"]?.takeIf { it.isNotEmpty() },
            ),
            tls = TlsConfig(
                security = sec,
                serverName = q["sni"]?.takeIf { it.isNotEmpty() },
                alpn = parseAlpn(q["alpn"]),
                fingerprint = q["fp"]?.takeIf { it.isNotEmpty() },
                insecure = isTruthy(q["allowInsecure"] ?: q["insecure"]),
                realityPublicKey = q["pbk"]?.takeIf { it.isNotEmpty() },
                realityShortId = q["sid"]?.takeIf { it.isNotEmpty() },
            ),
            rawUri = uri,
        )
    }

    private fun parseVmess(uri: String): ServerNode {
        val payload = uri.substring(8)
        val jsonStr = decodeBase64Str(payload)
        val obj = json.parseToJsonElement(jsonStr).jsonObject

        fun jStr(key: String): String? =
            obj[key]?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotEmpty() }

        fun jInt(key: String): Int? =
            obj[key]?.let { (it as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() }

        val address = jStr("add") ?: throw IllegalArgumentException("Нет add в VMess")
        val port = jInt("port") ?: throw IllegalArgumentException("Нет port в VMess")
        val uuid = jStr("id") ?: throw IllegalArgumentException("Нет id в VMess")
        val name = jStr("ps")?.trim()?.takeIf { it.isNotEmpty() } ?: "$address:$port"
        val sec = if (jStr("tls").equals("tls", ignoreCase = true)) TlsSecurity.TLS else TlsSecurity.NONE

        return ServerNode(
            name = name,
            protocol = ProtocolType.VMESS,
            address = address,
            port = port,
            uuid = uuid,
            alterId = jInt("aid") ?: 0,
            method = jStr("scy") ?: "auto",
            transport = TransportConfig(
                type = parseTransportType(jStr("net")),
                path = jStr("path"),
                host = jStr("host"),
            ),
            tls = TlsConfig(
                security = sec,
                serverName = jStr("sni"),
                alpn = parseAlpn(jStr("alpn")),
                fingerprint = jStr("fp"),
            ),
            rawUri = uri,
        )
    }

    private fun parseTrojan(uri: String): ServerNode {
        val parsed = parseUrlParts(uri)
        val address = parsed.host?.trim('[', ']') ?: throw IllegalArgumentException("Нет хоста в Trojan")
        val port = if (parsed.port > 0) parsed.port else 443
        val password = parsed.rawUserInfo?.let { percentDecode(it) }?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Нет пароля в Trojan")
        val q = parseQueryMap(parsed.rawQuery)

        val sec = when (q["security"]?.lowercase()) {
            "none" -> TlsSecurity.NONE
            "reality" -> TlsSecurity.REALITY
            else -> TlsSecurity.TLS
        }

        return ServerNode(
            name = decodeFragmentName(parsed, address, port),
            protocol = ProtocolType.TROJAN,
            address = address,
            port = port,
            password = password,
            transport = TransportConfig(
                type = parseTransportType(q["type"]),
                path = q["path"]?.takeIf { it.isNotEmpty() },
                host = q["host"]?.takeIf { it.isNotEmpty() },
                serviceName = q["serviceName"]?.takeIf { it.isNotEmpty() },
            ),
            tls = TlsConfig(
                security = sec,
                serverName = q["sni"]?.takeIf { it.isNotEmpty() },
                alpn = parseAlpn(q["alpn"]),
                fingerprint = q["fp"]?.takeIf { it.isNotEmpty() },
                insecure = isTruthy(q["allowInsecure"] ?: q["insecure"]),
                realityPublicKey = q["pbk"]?.takeIf { it.isNotEmpty() },
                realityShortId = q["sid"]?.takeIf { it.isNotEmpty() },
            ),
            rawUri = uri,
        )
    }

    private fun parseShadowsocks(uri: String): ServerNode {
        val rest = uri.substring(5)
        val fragIdx = rest.indexOf('#')
        val withoutFrag = if (fragIdx >= 0) rest.substring(0, fragIdx) else rest
        val frag = if (fragIdx >= 0) percentDecode(rest.substring(fragIdx + 1)).trim() else ""
        val mainPart = withoutFrag.substringBefore('?')

        val (method, password, address, port) = if (mainPart.contains('@')) {
            val userinfo = mainPart.substringBefore('@')
            val hostPort = mainPart.substringAfter('@')
            val decodedUser = if (userinfo.contains(':')) percentDecode(userinfo) else decodeBase64Str(userinfo)
            val m = decodedUser.substringBefore(':')
            val p = decodedUser.substringAfter(':')
            val (h, pt) = splitHostPort(hostPort)
            listOf(m, p, h, pt.toString())
        } else {
            val decoded = decodeBase64Str(mainPart)
            val atIdx = decoded.lastIndexOf('@')
            require(atIdx > 0) { "Некорректная SS ссылка" }
            val userinfo = decoded.substring(0, atIdx)
            val hostPort = decoded.substring(atIdx + 1)
            val m = userinfo.substringBefore(':')
            val p = userinfo.substringAfter(':')
            val (h, pt) = splitHostPort(hostPort)
            listOf(m, p, h, pt.toString())
        }

        val portInt = port.toInt()
        return ServerNode(
            name = frag.ifEmpty { "$address:$portInt" },
            protocol = ProtocolType.SHADOWSOCKS,
            address = address,
            port = portInt,
            method = method,
            password = password,
            rawUri = uri,
        )
    }

    private fun parseHysteria2(uri: String): ServerNode {
        val normalized = if (uri.lowercase().startsWith("hy2://")) {
            "hysteria2://${uri.substring(6)}"
        } else uri
        val parsed = parseUrlParts(normalized)
        val address = parsed.host?.trim('[', ']') ?: throw IllegalArgumentException("Нет хоста в Hysteria2")
        val port = if (parsed.port > 0) parsed.port else 443
        val password = parsed.rawUserInfo?.let { percentDecode(it) }?.takeIf { it.isNotEmpty() }
        val q = parseQueryMap(parsed.rawQuery)

        return ServerNode(
            name = decodeFragmentName(parsed, address, port),
            protocol = ProtocolType.HYSTERIA2,
            address = address,
            port = port,
            password = password,
            obfs = q["obfs"]?.takeIf { it.isNotEmpty() },
            obfsPassword = q["obfs-password"]?.takeIf { it.isNotEmpty() },
            upMbps = q["upmbps"]?.toIntOrNull(),
            downMbps = q["downmbps"]?.toIntOrNull(),
            tls = TlsConfig(
                security = TlsSecurity.TLS,
                serverName = q["sni"]?.takeIf { it.isNotEmpty() },
                alpn = parseAlpn(q["alpn"]),
                fingerprint = q["fp"]?.takeIf { it.isNotEmpty() },
                insecure = isTruthy(q["insecure"] ?: q["allowInsecure"]),
            ),
            rawUri = uri,
        )
    }

    private fun parseTuic(uri: String): ServerNode {
        val parsed = parseUrlParts(uri)
        val address = parsed.host?.trim('[', ']') ?: throw IllegalArgumentException("Нет хоста в TUIC")
        val port = if (parsed.port > 0) parsed.port else 443
        val ui = parsed.rawUserInfo ?: throw IllegalArgumentException("Нет UUID в TUIC")
        val uuid = ui.substringBefore(':')
        val password = if (ui.contains(':')) percentDecode(ui.substringAfter(':')) else null
        val q = parseQueryMap(parsed.rawQuery)

        return ServerNode(
            name = decodeFragmentName(parsed, address, port),
            protocol = ProtocolType.TUIC,
            address = address,
            port = port,
            uuid = uuid,
            password = password,
            congestionControl = q["congestion_control"]?.takeIf { it.isNotEmpty() } ?: "bbr",
            tls = TlsConfig(
                security = TlsSecurity.TLS,
                serverName = q["sni"]?.takeIf { it.isNotEmpty() },
                alpn = parseAlpn(q["alpn"]),
                insecure = isTruthy(q["allow_insecure"] ?: q["insecure"]),
            ),
            rawUri = uri,
        )
    }

    private fun parseWireguard(uri: String): ServerNode {
        val normalized = if (uri.lowercase().startsWith("wg://")) {
            "wireguard://${uri.substring(5)}"
        } else uri
        val parsed = parseUrlParts(normalized)
        val address = parsed.host?.trim('[', ']') ?: throw IllegalArgumentException("Нет хоста в WireGuard")
        val port = if (parsed.port > 0) parsed.port else 51820
        val q = parseQueryMap(parsed.rawQuery)
        val privKey = parsed.rawUserInfo?.let { percentDecode(it) }?.takeIf { it.isNotEmpty() }
            ?: q["privatekey"]

        return ServerNode(
            name = decodeFragmentName(parsed, address, port),
            protocol = ProtocolType.WIREGUARD,
            address = address,
            port = port,
            wgPrivateKey = privKey,
            wgPeerPublicKey = q["publickey"]?.takeIf { it.isNotEmpty() },
            wgPresharedKey = q["presharedkey"]?.takeIf { it.isNotEmpty() },
            wgLocalAddress = q["address"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() },
            wgMtu = q["mtu"]?.toIntOrNull(),
            wgReserved = q["reserved"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() },
            rawUri = uri,
        )
    }

    @Suppress("UNCHECKED_CAST")
    fun parseClashYaml(yamlStr: String): List<ServerNode> {
        val yaml = Yaml()
        val root = yaml.load<Any?>(yamlStr) as? Map<String, Any?>
            ?: throw IllegalArgumentException("Некорректный Clash YAML")
        val proxies = root["proxies"] as? List<Map<String, Any?>>
            ?: throw IllegalArgumentException("Отсутствует список proxies:")

        val nodes = mutableListOf<ServerNode>()
        for (item in proxies) {
            val typeStr = (item["type"] as? String)?.lowercase() ?: continue
            val protocol = when (typeStr) {
                "vless" -> ProtocolType.VLESS
                "vmess" -> ProtocolType.VMESS
                "trojan" -> ProtocolType.TROJAN
                "ss", "shadowsocks" -> ProtocolType.SHADOWSOCKS
                "hysteria2" -> ProtocolType.HYSTERIA2
                "tuic" -> ProtocolType.TUIC
                "wireguard" -> ProtocolType.WIREGUARD
                else -> continue
            }
            val server = item["server"]?.toString() ?: continue
            val port = (item["port"] as? Number)?.toInt() ?: item["port"]?.toString()?.toIntOrNull() ?: continue
            val name = item["name"]?.toString() ?: "$server:$port"

            val wsOpts = item["ws-opts"] as? Map<String, Any?>
            val wsHeaders = (wsOpts?.get("headers") as? Map<String, Any?>)?.entries
                ?.associate { it.key to (it.value?.toString() ?: "") }
            val grpcOpts = item["grpc-opts"] as? Map<String, Any?>
            val realityOpts = item["reality-opts"] as? Map<String, Any?>
            val forceTls = protocol in listOf(ProtocolType.TROJAN, ProtocolType.HYSTERIA2, ProtocolType.TUIC)
            val tlsEnabled = (item["tls"] as? Boolean) == true || forceTls
            val security = when {
                realityOpts != null -> TlsSecurity.REALITY
                tlsEnabled -> TlsSecurity.TLS
                else -> TlsSecurity.NONE
            }
            val alpnList = (item["alpn"] as? List<Any?>)?.mapNotNull { it?.toString() }?.takeIf { it.isNotEmpty() }
            val smux = item["smux"] as? Map<String, Any?>
            val muxConfig = if ((smux?.get("enabled") as? Boolean) == true) {
                MuxConfig(
                    enabled = true,
                    protocol = smux["protocol"]?.toString() ?: "h2mux",
                    maxConnections = (smux["max-connections"] as? Number)?.toInt(),
                    minStreams = (smux["min-streams"] as? Number)?.toInt(),
                    padding = (smux["padding"] as? Boolean) == true,
                )
            } else null

            val node = ServerNode(
                name = name,
                protocol = protocol,
                address = server,
                port = port,
                uuid = item["uuid"]?.toString(),
                password = item["password"]?.toString(),
                method = item["cipher"]?.toString(),
                alterId = (item["alterId"] as? Number)?.toInt(),
                flow = item["flow"]?.toString(),
                obfs = item["obfs"]?.toString(),
                obfsPassword = item["obfs-password"]?.toString(),
                congestionControl = item["congestion-controller"]?.toString(),
                wgPrivateKey = item["private-key"]?.toString(),
                wgPeerPublicKey = item["public-key"]?.toString(),
                wgPresharedKey = item["pre-shared-key"]?.toString(),
                wgLocalAddress = item["ip"]?.toString()?.let { listOf(it) },
                wgMtu = (item["mtu"] as? Number)?.toInt(),
                transport = TransportConfig(
                    type = parseTransportType(item["network"]?.toString()),
                    path = wsOpts?.get("path")?.toString(),
                    host = wsHeaders?.entries?.firstOrNull { it.key.equals("host", ignoreCase = true) }?.value,
                    serviceName = grpcOpts?.get("grpc-service-name")?.toString(),
                    headers = wsHeaders?.takeIf { it.isNotEmpty() },
                ),
                tls = TlsConfig(
                    security = security,
                    serverName = (item["servername"] ?: item["sni"])?.toString(),
                    alpn = alpnList,
                    fingerprint = item["client-fingerprint"]?.toString(),
                    insecure = (item["skip-cert-verify"] as? Boolean) == true,
                    realityPublicKey = realityOpts?.get("public-key")?.toString(),
                    realityShortId = realityOpts?.get("short-id")?.toString(),
                ),
                mux = muxConfig,
            )
            if (!isPlaceholderNode(node)) nodes += node
        }

        require(nodes.isNotEmpty()) { "В Clash YAML не найдено рабочих серверов" }
        return nodes
    }

    fun parseXrayJsonProfiles(raw: String): List<ServerNode> {
        val root = json.parseToJsonElement(raw)
        val profiles: List<JsonObject> = when (root) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(root)
            else -> throw IllegalArgumentException("JSON не является объектом или массивом")
        }
        val nodes = profiles.flatMap { parseXrayProfileNodes(it) }
            .filterNot { isPlaceholderNode(it) }
        require(nodes.isNotEmpty()) { "В Xray JSON не найдено рабочих серверов" }
        return nodes
    }

    private fun parseXrayProfileNodes(profile: JsonObject): List<ServerNode> {
        val outbounds = profile["outbounds"] as? JsonArray ?: return emptyList()
        val proxyOutbounds = outbounds.filter { element ->
            val protocol = (element as? JsonObject)?.get("protocol")?.jsonPrimitive?.contentOrNull
            protocol in setOf("vless", "vmess", "trojan", "shadowsocks", "wireguard")
        }
        val balancers = ((profile["routing"] as? JsonObject)?.get("balancers") as? JsonArray)
            .orEmpty()

        // A load-balanced profile is one logical server. Otherwise, subscription JSON
        // often groups several separately named proxy outbounds in one config object.
        if (proxyOutbounds.size <= 1 || balancers.isNotEmpty()) {
            return listOfNotNull(parseSingleXrayProfile(profile))
        }

        return proxyOutbounds.mapNotNull { outbound ->
            parseSingleXrayProfile(JsonObject(profile + ("outbounds" to JsonArray(listOf(outbound)))))
        }
    }

    private fun parseSingleXrayProfile(profile: JsonObject): ServerNode? {
        val outbounds = profile["outbounds"] as? JsonArray ?: return null
        val proxyOutbounds = outbounds.mapNotNull { it as? JsonObject }.filter { ob ->
            ob["protocol"]?.jsonPrimitive?.contentOrNull in setOf(
                "vless", "vmess", "trojan", "shadowsocks", "wireguard"
            )
        }
        val proxyOb = proxyOutbounds.firstOrNull() ?: return null
        val protoStr = proxyOb["protocol"]?.jsonPrimitive?.contentOrNull ?: return null
        val settings = proxyOb["settings"] as? JsonObject ?: return null
        val remarks = profile["remarks"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: proxyOb["tag"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        var baseNode = when (protoStr) {
            "vless" -> {
                val vnext = settings["vnext"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                val addr = vnext["address"]?.jsonPrimitive?.contentOrNull ?: return null
                val port = vnext["port"]?.jsonPrimitive?.intOrNull ?: return null
                val user = vnext["users"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                ServerNode(
                    name = remarks ?: "$addr:$port",
                    protocol = ProtocolType.VLESS,
                    address = addr,
                    port = port,
                    uuid = user["id"]?.jsonPrimitive?.contentOrNull,
                    flow = user["flow"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
                )
            }
            "vmess" -> {
                val vnext = settings["vnext"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                val addr = vnext["address"]?.jsonPrimitive?.contentOrNull ?: return null
                val port = vnext["port"]?.jsonPrimitive?.intOrNull ?: return null
                val user = vnext["users"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                ServerNode(
                    name = remarks ?: "$addr:$port",
                    protocol = ProtocolType.VMESS,
                    address = addr,
                    port = port,
                    uuid = user["id"]?.jsonPrimitive?.contentOrNull,
                    alterId = user["alterId"]?.jsonPrimitive?.intOrNull,
                    method = user["security"]?.jsonPrimitive?.contentOrNull,
                )
            }
            "trojan" -> {
                val srv = settings["servers"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                val addr = srv["address"]?.jsonPrimitive?.contentOrNull ?: return null
                val port = srv["port"]?.jsonPrimitive?.intOrNull ?: return null
                ServerNode(
                    name = remarks ?: "$addr:$port",
                    protocol = ProtocolType.TROJAN,
                    address = addr,
                    port = port,
                    password = srv["password"]?.jsonPrimitive?.contentOrNull,
                )
            }
            "shadowsocks" -> {
                val srv = settings["servers"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                val addr = srv["address"]?.jsonPrimitive?.contentOrNull ?: return null
                val port = srv["port"]?.jsonPrimitive?.intOrNull ?: return null
                ServerNode(
                    name = remarks ?: "$addr:$port",
                    protocol = ProtocolType.SHADOWSOCKS,
                    address = addr,
                    port = port,
                    method = srv["method"]?.jsonPrimitive?.contentOrNull,
                    password = srv["password"]?.jsonPrimitive?.contentOrNull,
                )
            }
            "wireguard" -> {
                val peer = settings["peers"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
                val endpoint = peer["endpoint"]?.jsonPrimitive?.contentOrNull ?: return null
                val (addr, port) = runCatching { splitHostPort(endpoint) }.getOrNull() ?: return null
                ServerNode(
                    name = remarks ?: "$addr:$port",
                    protocol = ProtocolType.WIREGUARD,
                    address = addr,
                    port = port,
                    wgPrivateKey = settings["secretKey"]?.jsonPrimitive?.contentOrNull,
                    wgPeerPublicKey = peer["publicKey"]?.jsonPrimitive?.contentOrNull,
                    wgPresharedKey = peer["preSharedKey"]?.jsonPrimitive?.contentOrNull,
                    wgMtu = settings["mtu"]?.jsonPrimitive?.intOrNull,
                )
            }
            else -> return null
        }

        val (transport, tls) = parseXrayStream(proxyOb["streamSettings"] as? JsonObject)
        val proxyTags = proxyOutbounds.mapNotNull { it["tag"]?.jsonPrimitive?.contentOrNull }
        val rawBalancer = (profile["routing"] as? JsonObject)?.get("balancers")
        val balancerTags = (rawBalancer as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("tag")?.jsonPrimitive?.contentOrNull
        }.orEmpty()

        val ruleTarget = ((profile["routing"] as? JsonObject)?.get("rules") as? JsonArray)
            ?.reversed()
            ?.firstNotNullOfOrNull { el ->
                val obj = el as? JsonObject ?: return@firstNotNullOfOrNull null
                val bt = obj["balancerTag"]?.jsonPrimitive?.contentOrNull
                if (bt != null && bt in balancerTags) return@firstNotNullOfOrNull bt
                val ot = obj["outboundTag"]?.jsonPrimitive?.contentOrNull
                if (ot != null && ot in proxyTags) return@firstNotNullOfOrNull ot
                null
            }

        val rawObservatory = profile["observatory"] ?: profile["burstObservatory"]

        return baseNode.copy(
            transport = transport,
            tls = tls,
            primaryOutboundTag = ruleTarget ?: proxyTags.firstOrNull(),
            rawOutboundsJson = Json.encodeToString(JsonArray.serializer(), JsonArray(proxyOutbounds)),
            rawBalancerJson = rawBalancer?.let { Json.encodeToString(JsonElement.serializer(), it) },
            rawObservatoryJson = rawObservatory?.let { Json.encodeToString(JsonElement.serializer(), it) },
            hasMultipleOutbounds = proxyOutbounds.size > 1 || rawBalancer != null,
        )
    }

    private fun parseXrayStream(s: JsonObject?): Pair<TransportConfig, TlsConfig> {
        if (s == null) return TransportConfig() to TlsConfig()
        val tType = parseTransportType(s["network"]?.jsonPrimitive?.contentOrNull)
        val ws = s["wsSettings"] as? JsonObject
        val grpc = s["grpcSettings"] as? JsonObject
        val hu = s["httpupgradeSettings"] as? JsonObject
        val xh = (s["xhttpSettings"] ?: s["splithttpSettings"]) as? JsonObject

        val path = (ws ?: hu ?: xh)?.get("path")?.jsonPrimitive?.contentOrNull
        val host = ws?.get("host")?.jsonPrimitive?.contentOrNull
            ?: ((ws?.get("headers") as? JsonObject)?.let { h ->
                (h["Host"] ?: h["host"])?.jsonPrimitive?.contentOrNull
            })
            ?: (hu ?: xh)?.get("host")?.jsonPrimitive?.contentOrNull

        val transport = TransportConfig(
            type = tType,
            path = path,
            host = host,
            serviceName = grpc?.get("serviceName")?.jsonPrimitive?.contentOrNull,
        )

        val security = when (s["security"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
            "reality" -> TlsSecurity.REALITY
            "tls" -> TlsSecurity.TLS
            else -> TlsSecurity.NONE
        }
        val tlsObj = (if (security == TlsSecurity.REALITY) s["realitySettings"] else s["tlsSettings"]) as? JsonObject
        val alpn = (tlsObj?.get("alpn") as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.takeIf { it.isNotEmpty() }

        val tls = TlsConfig(
            security = security,
            serverName = tlsObj?.get("serverName")?.jsonPrimitive?.contentOrNull,
            alpn = alpn,
            fingerprint = tlsObj?.get("fingerprint")?.jsonPrimitive?.contentOrNull,
            insecure = tlsObj?.get("allowInsecure")?.jsonPrimitive?.booleanOrNull == true,
            realityPublicKey = tlsObj?.get("publicKey")?.jsonPrimitive?.contentOrNull,
            realityShortId = tlsObj?.get("shortId")?.jsonPrimitive?.contentOrNull,
        )
        return transport to tls
    }
}
