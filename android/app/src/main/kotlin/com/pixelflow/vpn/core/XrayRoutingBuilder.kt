package com.pixelflow.vpn.core

import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.RoutingPreset
import com.pixelflow.vpn.model.RoutingRule
import com.pixelflow.vpn.model.RuleAction
import com.pixelflow.vpn.model.RuleMatchType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

sealed class ProxyTarget {
    data class Outbound(val tag: String) : ProxyTarget()
    data class Balancer(val tag: String) : ProxyTarget()
}

object XrayRoutingBuilder {
    val RU_DIRECT_DOMAINS = listOf(
        "geosite:category-ru",
        """regexp:.*\.ru$""",
        """regexp:.*\.xn--p1ai$""",
        """regexp:.*\.su$""",
        "domain:gosuslugi.ru",
        "domain:sberbank.ru",
        "domain:tbank.ru",
        "domain:vtb.ru",
        "domain:alfabank.ru",
        "domain:nalog.gov.ru",
        "domain:cbr.ru",
        "domain:mos.ru",
        "domain:ozon.ru",
        "domain:wildberries.ru",
        "domain:yandex.ru",
        "domain:vk.com",
    )

    fun geoDatExists(assetsDir: File): Boolean =
        File(assetsDir, "geoip.dat").isFile && File(assetsDir, "geosite.dat").isFile

    private fun applyTarget(map: MutableMap<String, JsonElement>, target: ProxyTarget) {
        when (target) {
            is ProxyTarget.Outbound -> map["outboundTag"] = JsonPrimitive(target.tag)
            is ProxyTarget.Balancer -> map["balancerTag"] = JsonPrimitive(target.tag)
        }
    }

    private fun applyAction(map: MutableMap<String, JsonElement>, action: RuleAction, target: ProxyTarget) {
        when (action) {
            RuleAction.PROXY -> applyTarget(map, target)
            RuleAction.DIRECT -> map["outboundTag"] = JsonPrimitive("direct")
            RuleAction.BLOCK -> map["outboundTag"] = JsonPrimitive("block")
        }
    }

    private fun customRuleToXray(rule: RoutingRule, target: ProxyTarget): JsonObject? {
        if (!rule.enabled || rule.values.isEmpty()) return null
        val map = linkedMapOf<String, JsonElement>(
            "type" to JsonPrimitive("field")
        )
        applyAction(map, rule.action, target)

        val valsArray = JsonArray(rule.values.map { v ->
            val formatted = when (rule.matchType) {
                RuleMatchType.DOMAIN -> "full:$v"
                RuleMatchType.DOMAIN_SUFFIX -> "domain:$v"
                RuleMatchType.DOMAIN_KEYWORD -> "keyword:$v"
                RuleMatchType.IP_CIDR, RuleMatchType.RULE_SET -> v
            }
            JsonPrimitive(formatted)
        })

        when (rule.matchType) {
            RuleMatchType.IP_CIDR -> map["ip"] = valsArray
            else -> map["domain"] = valsArray
        }
        return JsonObject(map)
    }

    fun build(
        config: AppConfig,
        assetsDir: File,
        proxyTarget: ProxyTarget,
        balancers: JsonElement? = null,
    ): JsonObject {
        val hasGeo = geoDatExists(assetsDir)
        val rules = mutableListOf<JsonElement>()

        // Block NetBIOS UDP 137-138 noise
        rules += buildJsonObject {
            put("type", "field")
            put("port", "137-138")
            put("network", "udp")
            put("outboundTag", "block")
        }

        // Hijack DNS through Xray DNS module so Split DNS + FakeIP work seamlessly
        rules += buildJsonObject {
            put("type", "field")
            put("port", "53")
            put("network", "tcp,udp")
            put("outboundTag", "dns-out")
        }

        // Private / LAN IPs always go direct
        if (hasGeo) {
            rules += buildJsonObject {
                put("type", "field")
                put("ip", buildJsonArray { add(JsonPrimitive("geoip:private")) })
                put("outboundTag", "direct")
            }
        } else {
            rules += buildJsonObject {
                put("type", "field")
                put(
                    "ip",
                    buildJsonArray {
                        listOf(
                            "127.0.0.0/8",
                            "10.0.0.0/8",
                            "172.16.0.0/12",
                            "192.168.0.0/16",
                            "::1/128",
                            "fc00::/7"
                        ).forEach { add(JsonPrimitive(it)) }
                    }
                )
                put("outboundTag", "direct")
            }
        }

        // User custom rules
        for (rule in config.customRules) {
            customRuleToXray(rule, proxyTarget)?.let { rules += it }
        }

        // Preset rules
        if (config.routingPreset == RoutingPreset.SMART_RU_DIRECT) {
            if (hasGeo) {
                rules += buildJsonObject {
                    put("type", "field")
                    put("domain", buildJsonArray { add(JsonPrimitive("geosite:category-ads-all")) })
                    put("outboundTag", "block")
                }
                rules += buildJsonObject {
                    put("type", "field")
                    put("domain", JsonArray(RU_DIRECT_DOMAINS.map { JsonPrimitive(it) }))
                    put("outboundTag", "direct")
                }
                rules += buildJsonObject {
                    put("type", "field")
                    put("ip", buildJsonArray { add(JsonPrimitive("geoip:ru")) })
                    put("outboundTag", "direct")
                }
            } else {
                val regexOnly = RU_DIRECT_DOMAINS.filterNot { it.startsWith("geosite:") }
                rules += buildJsonObject {
                    put("type", "field")
                    put("domain", JsonArray(regexOnly.map { JsonPrimitive(it) }))
                    put("outboundTag", "direct")
                }
            }
        }

        // Final catch-all rule
        val finalMap = linkedMapOf<String, JsonElement>(
            "type" to JsonPrimitive("field"),
            "network" to JsonPrimitive("tcp,udp"),
        )
        when (config.routingPreset) {
            RoutingPreset.SMART_RU_DIRECT, RoutingPreset.GLOBAL_PROXY -> applyTarget(finalMap, proxyTarget)
            RoutingPreset.TARGETED_PROXY -> finalMap["outboundTag"] = JsonPrimitive("direct")
        }
        rules += JsonObject(finalMap)

        return buildJsonObject {
            put("domainStrategy", "IPIfNonMatch")
            put("rules", JsonArray(rules))
            if (balancers != null) {
                put("balancers", balancers)
            }
        }
    }
}
