package com.pixelflow.vpn.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.pixelflow.vpn.core.ServerParser
import com.pixelflow.vpn.model.DeviceSpoofConfig
import com.pixelflow.vpn.model.IpCheckResult
import com.pixelflow.vpn.model.PingMethod
import com.pixelflow.vpn.model.ServerNode
import com.pixelflow.vpn.model.SubscriptionGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit

class OperatorNoticeException(message: String) : Exception(message)

class NetworkManager(private val repository: AppRepository) {

    companion object {
        const val GEOIP_DAT_URL =
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat"
        const val GEOSITE_DAT_URL =
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat"

        val FALLBACK_USER_AGENTS = listOf(
            "INCY/4.0.3",
            "Happ/2.4.1",
            "Karing/1.0.34",
            "v2rayNG/1.9.16",
            "HiddifyNext/2.5.7",
            "FlClash/0.8.80",
            "ClashMetaForAndroid/2.11.5",
            "v2rayN/7.10.5",
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val pingClient = client.newBuilder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .build()

    suspend fun fetchSubscription(
        url: String,
        subId: String,
        fallbackName: String?,
        globalSpoof: DeviceSpoofConfig,
        overrideSpoof: DeviceSpoofConfig? = null,
    ): Pair<SubscriptionGroup, List<ServerNode>> = withContext(Dispatchers.IO) {
        val spoof = overrideSpoof ?: globalSpoof
        val candidates = buildList {
            val preferred = spoof.userAgent.trim()
            if (preferred.isNotEmpty()) add(preferred)
            if (spoof.tryFallbackUserAgents) {
                for (ua in FALLBACK_USER_AGENTS) {
                    if (ua !in this) add(ua)
                }
            }
            if (isEmpty()) add("INCY/4.0.3")
        }

        val hwid = spoof.resolveHwid(repository.getSystemAndroidId())
        var lastError: Throwable? = null

        for (ua in candidates) {
            try {
                val subscriptionHost = runCatching { URI(url).host }.getOrNull() ?: "unknown host"
                LogBuffer.info(
                    "[Sub] Запрос подписки с $subscriptionHost | UA=$ua | OS=${spoof.deviceOs} ${spoof.verOs} | Model=${spoof.deviceModel}"
                )
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .header("X-HWID", hwid)
                    .header("X-Device-OS", spoof.deviceOs)
                    .header("X-Ver-OS", spoof.verOs)
                    .header("X-Device-Model", spoof.deviceModel)
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val responseText = resp.body.string()
                        extractOperatorNotice(responseText)?.let { throw OperatorNoticeException(it) }
                        throw IllegalStateException("HTTP ${resp.code} для UA=$ua")
                    }
                    val body = resp.body.string()
                    val headerUserInfo = ServerParser.parseSubscriptionUserInfo(resp.header("subscription-userinfo"))
                    val bodyUserInfo = headerUserInfo ?: extractBodyUserInfo(body)
                    val headerTitle = ServerParser.parseProfileTitle(resp.header("profile-title"))
                    val operatorNotice = extractOperatorNotice(body)

                    val parsedNodes = runCatching { ServerParser.parseImportText(body) }
                        .getOrElse { if (operatorNotice == null) throw it else emptyList() }
                        .map { it.copy(subscriptionId = subId) }

                    if (parsedNodes.isEmpty() && operatorNotice == null) {
                        throw IllegalStateException("Сервер вернул 0 узлов для UA=$ua")
                    }

                    val resolvedName = fallbackName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: headerTitle
                        ?: runCatching { URI(url).host }.getOrNull()
                        ?: "Подписка"

                    val group = SubscriptionGroup(
                        id = subId,
                        name = resolvedName,
                        url = url,
                        updatedAt = System.currentTimeMillis() / 1000L,
                        autoUpdateHours = 24,
                        userInfo = bodyUserInfo,
                        nodeIds = parsedNodes.map { it.id },
                        overrideSpoof = overrideSpoof,
                        operatorNotice = operatorNotice,
                    )
                    LogBuffer.info("[Sub] Загружено ${parsedNodes.size} серверов (${group.name})")
                    return@withContext group to parsedNodes
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                lastError = t
                LogBuffer.warn("[Sub] Попытка с UA=$ua не удалась (${t::class.simpleName})")
            }
        }

        if (lastError is OperatorNoticeException) throw lastError
        throw IllegalStateException(lastError?.message ?: "Не удалось загрузить подписку")
    }

    suspend fun pingNode(
        node: ServerNode,
        method: PingMethod = PingMethod.TCP,
    ): Int? = withContext(Dispatchers.IO) {
        when (method) {
            PingMethod.TCP -> pingTcp(node)
            // ICMP/HTTP могут быть недоступны для конкретного хоста — мягко откатываемся на TCP.
            PingMethod.ICMP -> pingIcmp(node) ?: pingTcp(node)
            PingMethod.HTTP -> pingHttp(node, useGet = false) ?: pingTcp(node)
            PingMethod.HTTP_GET -> pingHttp(node, useGet = true) ?: pingTcp(node)
        }
    }

    suspend fun pingAll(
        nodes: List<ServerNode>,
        method: PingMethod = PingMethod.TCP,
    ): Map<String, Int?> = coroutineScope {
        nodes.map { node ->
            async(Dispatchers.IO) {
                node.id to pingNode(node, method)
            }
        }.awaitAll().toMap()
    }

    private fun pingTcp(node: ServerNode): Int? = runCatching {
        val start = System.nanoTime()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(node.address.trim().trim('[', ']'), node.port), 3500)
        }
        ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
    }.getOrNull()

    private fun pingIcmp(node: ServerNode): Int? = runCatching {
        val start = System.nanoTime()
        val address = InetAddress.getByName(node.address.trim().trim('[', ']'))
        if (address.isReachable(3500)) {
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } else {
            null
        }
    }.getOrNull()

    private fun pingHttp(node: ServerNode, useGet: Boolean): Int? = runCatching {
        val host = node.address.trim().trim('[', ']')
        val formattedHost = if (host.contains(':')) "[$host]" else host
        val scheme = if (node.port == 443 || node.port == 8443) "https" else "http"
        val request = Request.Builder()
            .url("$scheme://$formattedHost:${node.port}/")
            .header("User-Agent", "Pixelflow/1.0 (ping)")
            .apply { if (useGet) get() else head() }
            .build()
        val start = System.nanoTime()
        pingClient.newCall(request).execute().use { response ->
            // Любой HTTP-ответ (включая 4xx/5xx) означает, что хост доступен.
            response.code
        }
        ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
    }.getOrNull()

    suspend fun checkExternalIp(isConnected: Boolean, httpPort: Int): IpCheckResult =
        withContext(Dispatchers.IO) {
            // A pooled CONNECT tunnel can survive a local proxy server restart and keep
            // reporting the previous server's exit IP. Give each check an isolated pool.
            val checkClient = client.newBuilder()
                .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
                .retryOnConnectionFailure(false)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .callTimeout(7, TimeUnit.SECONDS)
                .apply {
                    if (isConnected) {
                        proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort)))
                    }
                }
                .build()
            val endpoints = listOf(
                "https://ipwho.is/" to true,
                "https://ipapi.co/json/" to true,
                "https://api.ipify.org" to false,
            )
            var lastError: Throwable? = null
            for ((url, jsonResponse) in endpoints) {
                try {
                    val freshUrl = "$url${if ('?' in url) '&' else '?'}_pixelflow=${System.nanoTime()}"
                    val req = Request.Builder().url(freshUrl)
                        .header("User-Agent", "Pixelflow/1.0")
                        .header("Cache-Control", "no-cache, no-store")
                        .header("Pragma", "no-cache")
                        .header("Connection", "close")
                        .get().build()
                    checkClient.newCall(req).execute().use { resp ->
                        check(resp.isSuccessful) { "HTTP ${resp.code}" }
                        val body = resp.body.string().trim()
                        val obj = if (jsonResponse) Json.parseToJsonElement(body).jsonObject else null
                        val ip = (obj?.get("ip")?.jsonPrimitive?.contentOrNull ?: body)
                            .takeIf { it.isNotBlank() && it != "null" }
                            ?: error("Сервис не вернул IP")
                        val country = obj?.get("country")?.jsonPrimitive?.contentOrNull
                            ?: obj?.get("country_name")?.jsonPrimitive?.contentOrNull
                            ?: "Unknown"
                        val countryCode = obj?.get("country_code")?.jsonPrimitive?.contentOrNull
                            ?: ""
                        return@withContext IpCheckResult(ip, country, countryCode)
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    lastError = t
                }
            }
            throw IllegalStateException("Не удалось определить внешний IP", lastError)
        }

    suspend fun downloadGeoAssets(onStatus: (String, Float) -> Unit) = withContext(Dispatchers.IO) {
        val items = listOf("geoip.dat" to GEOIP_DAT_URL, "geosite.dat" to GEOSITE_DAT_URL)
        for ((name, url) in items) {
            onStatus(name, 0f)
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Ошибка скачивания $name: HTTP ${resp.code}")
                val body = resp.body
                val total = body.contentLength()
                val tmpFile = File(repository.assetsDir, "$name.tmp")
                val destFile = File(repository.assetsDir, name)
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        var readTotal = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            output.write(buf, 0, r)
                            readTotal += r
                            if (total > 0) {
                                onStatus(name, (readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (destFile.exists()) destFile.delete()
                tmpFile.renameTo(destFile)
                onStatus(name, 1f)
            }
        }
    }

    suspend fun decodeQrFromImageUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: throw IllegalArgumentException("Не удалось открыть изображение")

        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()

        val source = RGBLuminanceSource(width, height, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val result = runCatching { MultiFormatReader().decode(binary) }
            .getOrElse { throw IllegalArgumentException("QR-код на изображении не найден") }
        result.text
    }

    private fun extractBodyUserInfo(rawBody: String): com.pixelflow.vpn.model.SubscriptionUserInfo? {
        val text = runCatching {
            val decoded = ServerParser.decodeBase64Str(rawBody)
            if (decoded.contains("upload=", ignoreCase = true) || decoded.contains("://")) decoded else rawBody
        }.getOrDefault(rawBody)

        for (line in text.lineSequence()) {
            val cleaned = line.trim().trimStart('#', '/').trim()
            if (cleaned.startsWith("subscription-userinfo:", ignoreCase = true)) {
                val parsed = ServerParser.parseSubscriptionUserInfo(cleaned.substringAfter(':'))
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun extractOperatorNotice(rawBody: String): String? {
        fun findNotice(candidate: String): String? {
            val trimmed = candidate.trim()
            val jsonObject = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            val source = if (jsonObject != null) {
                listOf("message", "notice", "error", "detail", "description")
                    .firstNotNullOfOrNull { key ->
                        (jsonObject[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    } ?: return null
            } else {
                // Never expose a raw JSON/YAML profile as an operator notice.
                if (trimmed.startsWith("{") || trimmed.startsWith("[") ||
                    trimmed.lineSequence().any { it.trimStart().startsWith("outbounds:") }
                ) return null
                trimmed
            }
            val text = source
                .replace(Regex("(?is)<script[^>]*>.*?</script>|<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?s)<[^>]+>"), " ")
                .replace("&nbsp;", " ", ignoreCase = true)
                .replace("&amp;", "&", ignoreCase = true)
            if (Regex(
                    "(?i)\\b(mixed-port|socks-port|redir-port|external-controller|fake-ip-range|outbounds|routing)\\s*[:=]",
                ).containsMatchIn(text)
            ) return null
            val hasDeviceTerm = Regex("device|устройств", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val hasLimitTerm = Regex(
                "limit|limited|maximum|max\\b|exceed|too many|allowed|concurrent|simultaneous|огранич|лимит|максим|превыш|количеств|одновремен",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(text)
            if (!hasDeviceTerm || !hasLimitTerm) return null
            val noticeLines = text.lineSequence()
                .map { it.trim() }
                .filter { line ->
                    line.isNotBlank() &&
                        !Regex("(?i)(vless|vmess|trojan|ss|hysteria2|tuic|wireguard)://").containsMatchIn(line) &&
                        Regex("device|устройств", RegexOption.IGNORE_CASE).containsMatchIn(line) &&
                        Regex(
                            "limit|limited|maximum|max\\b|exceed|too many|allowed|concurrent|simultaneous|огранич|лимит|максим|превыш|количеств|одновремен",
                            RegexOption.IGNORE_CASE,
                        ).containsMatchIn(line)
                }
                .toList()
            return noticeLines.joinToString(" ").replace(Regex("\\s+"), " ").take(600).ifBlank { null }
        }

        findNotice(rawBody)?.let { return it }
        val trimmed = rawBody.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return null
        val decoded = runCatching { ServerParser.decodeBase64Str(trimmed) }.getOrNull() ?: return null
        return findNotice(decoded)
    }
}
