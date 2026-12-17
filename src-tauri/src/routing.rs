use crate::models::{
    AppConfig, RoutingPreset, RoutingRule, RuleAction, RuleMatchType, SplitTunnelMode,
};
use serde_json::{json, Map, Value};
use std::path::Path;

pub const GEOIP_DAT_URL: &str =
    "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat";
pub const GEOSITE_DAT_URL: &str =
    "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat";

pub const RU_DIRECT_DOMAINS: &[&str] = &[
    "geosite:category-ru",
    r"regexp:.*\.ru$",
    r"regexp:.*\.xn--p1ai$",
    r"regexp:.*\.su$",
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
];

#[derive(Debug, Clone)]
pub enum ProxyTarget {
    Outbound(String),
    Balancer(String),
}

impl Default for ProxyTarget {
    fn default() -> Self {
        Self::Outbound("proxy".to_string())
    }
}

pub fn geo_dat_exists(assets_dir: &Path) -> bool {
    assets_dir.join("geoip.dat").is_file() && assets_dir.join("geosite.dat").is_file()
}

fn insert_proxy_target(rule: &mut Map<String, Value>, target: &ProxyTarget) {
    match target {
        ProxyTarget::Outbound(tag) => {
            rule.insert("outboundTag".to_string(), json!(tag));
        }
        ProxyTarget::Balancer(tag) => {
            rule.insert("balancerTag".to_string(), json!(tag));
        }
    }
}

fn apply_action(rule: &mut Map<String, Value>, action: RuleAction, target: &ProxyTarget) {
    match action {
        RuleAction::Proxy => insert_proxy_target(rule, target),
        RuleAction::Direct => {
            rule.insert("outboundTag".to_string(), json!("direct"));
        }
        RuleAction::Block => {
            rule.insert("outboundTag".to_string(), json!("block"));
        }
    }
}

fn custom_rule_to_xray(rule: &RoutingRule, target: &ProxyTarget) -> Option<Value> {
    if !rule.enabled || rule.values.is_empty() {
        return None;
    }

    let mut obj = Map::new();
    obj.insert("type".to_string(), json!("field"));
    apply_action(&mut obj, rule.action, target);

    match rule.match_type {
        RuleMatchType::Domain => {
            let domains: Vec<String> = rule.values.iter().map(|v| format!("full:{v}")).collect();
            obj.insert("domain".to_string(), json!(domains));
        }
        RuleMatchType::DomainSuffix => {
            let domains: Vec<String> = rule.values.iter().map(|v| format!("domain:{v}")).collect();
            obj.insert("domain".to_string(), json!(domains));
        }
        RuleMatchType::DomainKeyword => {
            let domains: Vec<String> = rule.values.iter().map(|v| format!("keyword:{v}")).collect();
            obj.insert("domain".to_string(), json!(domains));
        }
        RuleMatchType::IpCidr => {
            obj.insert("ip".to_string(), json!(rule.values));
        }
        RuleMatchType::RuleSet => {
            obj.insert("domain".to_string(), json!(rule.values));
        }
        RuleMatchType::ProcessName | RuleMatchType::ProcessPath => {
            obj.insert("process".to_string(), json!(rule.values));
        }
    }

    Some(Value::Object(obj))
}

fn split_tunneling_rules(config: &AppConfig, target: &ProxyTarget) -> Vec<Value> {
    let st = &config.split_tunneling;
    if st.mode == SplitTunnelMode::Disabled || st.processes.is_empty() {
        return Vec::new();
    }

    let processes: Vec<String> = st
        .processes
        .iter()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    if processes.is_empty() {
        return Vec::new();
    }

    let mut obj = Map::new();
    obj.insert("type".to_string(), json!("field"));
    obj.insert("process".to_string(), json!(processes));

    match st.mode {
        SplitTunnelMode::ExcludeSelected => {
            obj.insert("outboundTag".to_string(), json!("direct"));
        }
        SplitTunnelMode::IncludeOnlySelected => insert_proxy_target(&mut obj, target),
        SplitTunnelMode::Disabled => return Vec::new(),
    }

    vec![Value::Object(obj)]
}

/// Builds Xray-core `routing` JSON object with RU presets, Split Tunneling, and optional balancers.
pub fn build_xray_routing(
    config: &AppConfig,
    assets_dir: &Path,
    proxy_target: &ProxyTarget,
    balancers: Option<&Value>,
) -> Value {
    let has_geo = geo_dat_exists(assets_dir);
    let mut rules: Vec<Value> = vec![
        json!({
            "type": "field",
            "port": "137-138",
            "network": "udp",
            "outboundTag": "block"
        }),
        json!({
            "type": "field",
            "inboundTag": ["api-in"],
            "outboundTag": "api"
        }),
    ];

    if has_geo {
        rules.push(json!({
            "type": "field",
            "ip": ["geoip:private"],
            "outboundTag": "direct"
        }));
    } else {
        rules.push(json!({
            "type": "field",
            "ip": ["127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "::1/128", "fc00::/7"],
            "outboundTag": "direct"
        }));
    }

    rules.extend(split_tunneling_rules(config, proxy_target));

    for r in &config.custom_rules {
        if let Some(val) = custom_rule_to_xray(r, proxy_target) {
            rules.push(val);
        }
    }

    if config.routing_preset == RoutingPreset::SmartRuDirect {
        if has_geo {
            rules.push(json!({
                "type": "field",
                "domain": ["geosite:category-ads-all"],
                "outboundTag": "block"
            }));
            rules.push(json!({
                "type": "field",
                "domain": RU_DIRECT_DOMAINS,
                "outboundTag": "direct"
            }));
            rules.push(json!({
                "type": "field",
                "ip": ["geoip:ru"],
                "outboundTag": "direct"
            }));
        } else {
            let regex_only: Vec<&str> = RU_DIRECT_DOMAINS
                .iter()
                .copied()
                .filter(|d| !d.starts_with("geosite:"))
                .collect();
            rules.push(json!({
                "type": "field",
                "domain": regex_only,
                "outboundTag": "direct"
            }));
        }
    }

    let mut final_rule = Map::new();
    final_rule.insert("type".to_string(), json!("field"));
    final_rule.insert("network".to_string(), json!("tcp,udp"));
    match config.routing_preset {
        RoutingPreset::SmartRuDirect | RoutingPreset::GlobalProxy => {
            insert_proxy_target(&mut final_rule, proxy_target);
        }
        RoutingPreset::TargetedProxy => {
            final_rule.insert("outboundTag".to_string(), json!("direct"));
        }
    }
    rules.push(Value::Object(final_rule));

    let mut routing = Map::new();
    routing.insert("domainStrategy".to_string(), json!("IPIfNonMatch"));
    routing.insert("rules".to_string(), Value::Array(rules));
    if let Some(b) = balancers {
        routing.insert("balancers".to_string(), b.clone());
    }

    Value::Object(routing)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::SplitTunnelingConfig;
    use std::fs;

    #[test]
    fn test_xray_smart_ru_direct_with_geo_dat() {
        let tmp = std::env::temp_dir().join(format!("pixelflow_xray_geo_{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&tmp).unwrap();
        fs::write(tmp.join("geoip.dat"), b"dummy").unwrap();
        fs::write(tmp.join("geosite.dat"), b"dummy").unwrap();

        let cfg = AppConfig::default();
        let routing = build_xray_routing(&cfg, &tmp, &ProxyTarget::default(), None);
        let rules = routing["rules"].as_array().unwrap();

        assert_eq!(routing["domainStrategy"], "IPIfNonMatch");
        assert!(rules.iter().any(|r| r["ip"] == json!(["geoip:private"]) && r["outboundTag"] == "direct"));
        assert!(rules.iter().any(|r| r["domain"] == json!(["geosite:category-ads-all"]) && r["outboundTag"] == "block"));
        assert!(rules.iter().any(|r| r["ip"] == json!(["geoip:ru"]) && r["outboundTag"] == "direct"));
        assert_eq!(rules.last().unwrap()["outboundTag"], "proxy");

        fs::remove_dir_all(&tmp).ok();
    }

    #[test]
    fn test_xray_split_tunneling_and_targeted_preset() {
        let mut cfg = AppConfig::default();
        cfg.routing_preset = RoutingPreset::TargetedProxy;
        cfg.split_tunneling = SplitTunnelingConfig {
            mode: SplitTunnelMode::IncludeOnlySelected,
            processes: vec!["discord.exe".into(), "chrome.exe".into()],
        };

        let routing = build_xray_routing(&cfg, Path::new("nonexistent"), &ProxyTarget::default(), None);
        let rules = routing["rules"].as_array().unwrap();
        assert!(rules.iter().any(|r| r["process"] == json!(["discord.exe", "chrome.exe"]) && r["outboundTag"] == "proxy"));
        assert_eq!(rules.last().unwrap()["outboundTag"], "direct");
    }
}
