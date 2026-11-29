use crate::models::{
    AppConfig, ProtocolType, ProxyMode, RoutingPreset, ServerNode, TlsSecurity, TransportType,
};
use crate::routing::{build_xray_routing, geo_dat_exists, ProxyTarget, RU_DIRECT_DOMAINS};
use serde_json::{json, Map, Value};
use std::path::Path;
use thiserror::Error;

#[derive(Debug, Error)]
pub enum ConverterError {
    #[error("Missing required field '{0}' for protocol {1:?}")]
    MissingField(&'static str, ProtocolType),
    #[error("Protocol {0:?} is not supported by Xray-core")]
    UnsupportedProtocol(ProtocolType),
}

/// Converts `AppConfig` + selected `ServerNode` into an Xray-core v25+/v26+ JSON config.
pub fn generate_xray_config(
    config: &AppConfig,
    node: &ServerNode,
    assets_dir: &Path,
) -> Result<Value, ConverterError> {
    generate_xray_config_with_iface(config, node, assets_dir, None)
}

fn inject_sockopt_interface(outbound: &mut Value, iface_alias: &str) {
    let Some(ob_map) = outbound.as_object_mut() else {
        return;
    };
    let proto = ob_map.get("protocol").and_then(|p| p.as_str()).unwrap_or("");
    if matches!(proto, "blackhole" | "dns") {
        return;
    }

    let stream = ob_map
        .entry("streamSettings")
        .or_insert_with(|| Value::Object(Map::new()));
    if let Some(stream_map) = stream.as_object_mut() {
        let sockopt = stream_map
            .entry("sockopt")
            .or_insert_with(|| Value::Object(Map::new()));
        if let Some(sock_map) = sockopt.as_object_mut() {
            sock_map.insert("interface".to_string(), json!(iface_alias));
        }
    }
}

/// Converts `AppConfig` + `ServerNode` into Xray-core JSON, binding outbounds to `phys_interface_alias` in TUN mode.
pub fn generate_xray_config_with_iface(
    config: &AppConfig,
    node: &ServerNode,
    assets_dir: &Path,
    phys_interface_alias: Option<&str>,
) -> Result<Value, ConverterError> {
    let log = json!({
        "loglevel": config.log_level
    });

    let stats = json!({});
    let api = json!({
        "tag": "api",
        "services": ["StatsService"]
    });
    let policy = json!({
        "levels": {
            "0": {
                "statsUserUplink": true,
                "statsUserDownlink": true
            }
        },
        "system": {
            "statsInboundUplink": true,
            "statsInboundDownlink": true,
            "statsOutboundUplink": true,
            "statsOutboundDownlink": true
        }
    });

    let inbounds = build_inbounds(config);

    let mut outbounds: Vec<Value> = if let Some(raw_obs) = &node.raw_outbounds {
        if !raw_obs.is_empty() {
            raw_obs.clone()
        } else {
            vec![build_proxy_outbound(node)?]
        }
    } else {
        vec![build_proxy_outbound(node)?]
    };

    let has_tag = |obs: &[Value], tag: &str| -> bool {
        obs.iter()
            .any(|o| o.get("tag").and_then(|t| t.as_str()) == Some(tag))
    };

    if !has_tag(&outbounds, "direct") {
        outbounds.push(json!({
            "tag": "direct",
            "protocol": "freedom",
            "settings": {},
            "streamSettings": {
                "sockopt": {
                    "domainStrategy": "UseIPv4"
                }
            }
        }));
    }
    if !has_tag(&outbounds, "block") {
        outbounds.push(json!({
            "tag": "block",
            "protocol": "blackhole",
            "settings": {}
        }));
    }
    if !has_tag(&outbounds, "dns-out") {
        outbounds.push(json!({
            "tag": "dns-out",
            "protocol": "dns"
        }));
    }

    if config.proxy_mode == ProxyMode::Tun {
        if let Some(alias) = phys_interface_alias.filter(|s| !s.trim().is_empty()) {
            for ob in &mut outbounds {
                inject_sockopt_interface(ob, alias);
            }
        }
    }

    let target_tag = node
        .primary_outbound_tag
        .clone()
        .unwrap_or_else(|| "proxy".to_string());
    let is_balancer = node
        .raw_balancer
        .as_ref()
        .and_then(|b| b.as_array())
        .map(|arr| {
            arr.iter()
                .any(|item| item.get("tag").and_then(|t| t.as_str()) == Some(target_tag.as_str()))
        })
        .unwrap_or(false);

    let proxy_target = if is_balancer {
        ProxyTarget::Balancer(target_tag)
    } else {
        ProxyTarget::Outbound(target_tag)
    };

    let dns = build_dns(config, assets_dir);
    let routing = build_xray_routing(config, assets_dir, &proxy_target, node.raw_balancer.as_ref());

    let mut root = Map::new();
    root.insert("log".to_string(), log);
    root.insert("stats".to_string(), stats);
    root.insert("api".to_string(), api);
    root.insert("policy".to_string(), policy);
    root.insert("dns".to_string(), dns);
    if let Some(obs) = &node.raw_observatory {
        root.insert("observatory".to_string(), obs.clone());
    }
    if config.dns.enable_fake_ip {
        root.insert(
            "fakedns".to_string(),
            json!([
                {
                    "ipPool": config.dns.fake_ip_inet4_range,
                    "poolSize": 65535
                }
            ]),
        );
    }
    root.insert("inbounds".to_string(), inbounds);
    root.insert("outbounds".to_string(), Value::Array(outbounds));
    root.insert("routing".to_string(), routing);

    Ok(Value::Object(root))
}

fn build_inbounds(config: &AppConfig) -> Value {
    let dest_override = if config.dns.enable_fake_ip {
        json!(["http", "tls", "quic", "fakedns"])
    } else {
        json!(["http", "tls", "quic"])
    };
    let listen = if config.allow_lan {
        "0.0.0.0"
    } else {
        "127.0.0.1"
    };

    json!([
        {
            "tag": "socks-in",
            "listen": listen,
            "port": config.mixed_port,
            "protocol": "socks",
            "settings": {
                "auth": "noauth",
                "udp": true
            },
            "sniffing": {
                "enabled": true,
                "destOverride": dest_override
            }
        },
        {
            "tag": "http-in",
            "listen": listen,
            "port": config.http_port,
            "protocol": "http",
            "sniffing": {
                "enabled": true,
                "destOverride": ["http", "tls", "quic"]
            }
        },
        {
            "tag": "api-in",
            "listen": "127.0.0.1",
            "port": config.clash_api_port,
            "protocol": "dokodemo-door",
            "settings": {
                "address": "127.0.0.1"
            }
        }
    ])
}

fn build_dns(config: &AppConfig, assets_dir: &Path) -> Value {
    let has_geo = geo_dat_exists(assets_dir);
    let mut servers: Vec<Value> = Vec::new();

    if config.dns.enable_fake_ip {
        servers.push(json!("fakedns"));
    }

    servers.push(json!(config.dns.remote_dns));

    if config.routing_preset == RoutingPreset::SmartRuDirect {
        let ru_domains: Vec<&str> = if has_geo {
            RU_DIRECT_DOMAINS.to_vec()
        } else {
            RU_DIRECT_DOMAINS
                .iter()
                .copied()
                .filter(|d| !d.starts_with("geosite:"))
                .collect()
        };
        servers.push(json!({
            "address": config.dns.direct_dns,
            "domains": ru_domains
        }));
    }

    servers.push(json!(config.dns.bootstrap_dns));

    let query_strategy = if !config.enable_ipv6 || config.dns.strategy == "ipv4_only" {
        "UseIPv4"
    } else {
        "UseIP"
    };

    json!({
        "servers": servers,
        "queryStrategy": query_strategy
    })
}

fn build_stream_settings(node: &ServerNode) -> Value {
    let mut stream = Map::new();

    let network = match node.transport.r#type {
        TransportType::Tcp => "raw",
        TransportType::Ws => "ws",
        TransportType::Grpc => "grpc",
        TransportType::HttpUpgrade => "httpupgrade",
        TransportType::Xhttp => "xhttp",
        TransportType::Quic => "quic",
    };
    stream.insert("network".to_string(), json!(network));

    match node.transport.r#type {
        TransportType::Ws => {
            let mut ws = Map::new();
            if let Some(p) = &node.transport.path {
                ws.insert("path".to_string(), json!(p));
            }
            if let Some(h) = &node.transport.host {
                ws.insert("host".to_string(), json!(h));
            }
            stream.insert("wsSettings".to_string(), Value::Object(ws));
        }
        TransportType::Grpc => {
            let mut grpc = Map::new();
            if let Some(svc) = &node.transport.service_name {
                grpc.insert("serviceName".to_string(), json!(svc));
            }
            stream.insert("grpcSettings".to_string(), Value::Object(grpc));
        }
        TransportType::HttpUpgrade => {
            let mut hu = Map::new();
            if let Some(p) = &node.transport.path {
                hu.insert("path".to_string(), json!(p));
            }
            if let Some(h) = &node.transport.host {
                hu.insert("host".to_string(), json!(h));
            }
            stream.insert("httpupgradeSettings".to_string(), Value::Object(hu));
        }
        TransportType::Xhttp => {
            let mut xh = Map::new();
            if let Some(p) = &node.transport.path {
                xh.insert("path".to_string(), json!(p));
            }
            if let Some(h) = &node.transport.host {
                xh.insert("host".to_string(), json!(h));
            }
            stream.insert("xhttpSettings".to_string(), Value::Object(xh));
        }
        TransportType::Tcp | TransportType::Quic => {}
    }

    match node.tls.security {
        TlsSecurity::None => {
            stream.insert("security".to_string(), json!("none"));
        }
        TlsSecurity::Tls => {
            stream.insert("security".to_string(), json!("tls"));
            let mut tls = Map::new();
            if let Some(sni) = &node.tls.server_name {
                tls.insert("serverName".to_string(), json!(sni));
            }
            if node.tls.insecure {
                tls.insert("allowInsecure".to_string(), json!(true));
            }
            if let Some(alpn) = &node.tls.alpn {
                tls.insert("alpn".to_string(), json!(alpn));
            }
            if let Some(fp) = &node.tls.fingerprint {
                tls.insert("fingerprint".to_string(), json!(fp));
            }
            stream.insert("tlsSettings".to_string(), Value::Object(tls));
        }
        TlsSecurity::Reality => {
            stream.insert("security".to_string(), json!("reality"));
            let mut reality = Map::new();
            if let Some(sni) = &node.tls.server_name {
                reality.insert("serverName".to_string(), json!(sni));
            }
            if let Some(fp) = &node.tls.fingerprint {
                reality.insert("fingerprint".to_string(), json!(fp));
            } else {
                reality.insert("fingerprint".to_string(), json!("chrome"));
            }
            if let Some(pbk) = &node.tls.reality_public_key {
                reality.insert("publicKey".to_string(), json!(pbk));
            }
            if let Some(sid) = &node.tls.reality_short_id {
                reality.insert("shortId".to_string(), json!(sid));
            }
            stream.insert("realitySettings".to_string(), Value::Object(reality));
        }
    }

    Value::Object(stream)
}

fn build_proxy_outbound(node: &ServerNode) -> Result<Value, ConverterError> {
    let mut ob = Map::new();
    ob.insert("tag".to_string(), json!("proxy"));

    match node.protocol {
        ProtocolType::Vless => {
            let uuid = node
                .uuid
                .as_deref()
                .ok_or(ConverterError::MissingField("uuid", ProtocolType::Vless))?;
            ob.insert("protocol".to_string(), json!("vless"));
            let mut user = json!({
                "id": uuid,
                "encryption": "none"
            });
            if let Some(flow) = &node.flow {
                user["flow"] = json!(flow);
            }
            ob.insert(
                "settings".to_string(),
                json!({
                    "vnext": [{
                        "address": node.address,
                        "port": node.port,
                        "users": [user]
                    }]
                }),
            );
            ob.insert("streamSettings".to_string(), build_stream_settings(node));
        }
        ProtocolType::Vmess => {
            let uuid = node
                .uuid
                .as_deref()
                .ok_or(ConverterError::MissingField("uuid", ProtocolType::Vmess))?;
            ob.insert("protocol".to_string(), json!("vmess"));
            ob.insert(
                "settings".to_string(),
                json!({
                    "vnext": [{
                        "address": node.address,
                        "port": node.port,
                        "users": [{
                            "id": uuid,
                            "alterId": node.alter_id.unwrap_or(0),
                            "security": node.method.as_deref().unwrap_or("auto")
                        }]
                    }]
                }),
            );
            ob.insert("streamSettings".to_string(), build_stream_settings(node));
        }
        ProtocolType::Trojan => {
            let pw = node
                .password
                .as_deref()
                .ok_or(ConverterError::MissingField("password", ProtocolType::Trojan))?;
            ob.insert("protocol".to_string(), json!("trojan"));
            ob.insert(
                "settings".to_string(),
                json!({
                    "servers": [{
                        "address": node.address,
                        "port": node.port,
                        "password": pw
                    }]
                }),
            );
            ob.insert("streamSettings".to_string(), build_stream_settings(node));
        }
        ProtocolType::Shadowsocks => {
            let method = node.method.as_deref().ok_or(ConverterError::MissingField(
                "method",
                ProtocolType::Shadowsocks,
            ))?;
            let pw = node.password.as_deref().ok_or(ConverterError::MissingField(
                "password",
                ProtocolType::Shadowsocks,
            ))?;
            ob.insert("protocol".to_string(), json!("shadowsocks"));
            ob.insert(
                "settings".to_string(),
                json!({
                    "servers": [{
                        "address": node.address,
                        "port": node.port,
                        "method": method,
                        "password": pw
                    }]
                }),
            );
            ob.insert("streamSettings".to_string(), build_stream_settings(node));
        }
        ProtocolType::Wireguard => {
            let priv_k = node.wg_private_key.as_deref().ok_or(ConverterError::MissingField(
                "wg_private_key",
                ProtocolType::Wireguard,
            ))?;
            let pub_k = node.wg_peer_public_key.as_deref().ok_or(
                ConverterError::MissingField("wg_peer_public_key", ProtocolType::Wireguard),
            )?;
            ob.insert("protocol".to_string(), json!("wireguard"));
            let mut peer = json!({
                "endpoint": format!("{}:{}", node.address, node.port),
                "publicKey": pub_k
            });
            if let Some(psk) = &node.wg_preshared_key {
                peer["preSharedKey"] = json!(psk);
            }
            let mut wg_settings = json!({
                "secretKey": priv_k,
                "address": node.wg_local_address.clone().unwrap_or_else(|| vec!["10.0.0.2/32".to_string()]),
                "peers": [peer],
                "mtu": node.wg_mtu.unwrap_or(1420)
            });
            if let Some(res) = &node.wg_reserved {
                wg_settings["reserved"] = json!(res);
            }
            ob.insert("settings".to_string(), wg_settings);
        }
        ProtocolType::Hysteria2 | ProtocolType::Tuic => {
            return Err(ConverterError::UnsupportedProtocol(node.protocol));
        }
    }

    if let Some(mux) = &node.mux {
        if mux.enabled {
            ob.insert(
                "mux".to_string(),
                json!({
                    "enabled": true,
                    "concurrency": mux.max_connections.unwrap_or(8)
                }),
            );
        }
    }

    Ok(Value::Object(ob))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::parser::parse_single_uri;

    #[test]
    fn test_xray_vless_reality_vision_config() {
        let uri = "vless://550e8400-e29b-41d4-a716-446655440000@1.2.3.4:443?type=tcp&security=reality&pbk=PubKey123&fp=chrome&sni=www.microsoft.com&sid=abcd&flow=xtls-rprx-vision#Test";
        let node = parse_single_uri(uri).unwrap();

        let mut cfg = AppConfig::default();
        cfg.dns.enable_fake_ip = true;

        let out = generate_xray_config(&cfg, &node, Path::new("nonexistent")).unwrap();

        assert!(out.get("stats").is_some());
        assert!(out.get("api").is_some());
        assert!(out.get("fakedns").is_some());

        let inbounds = out["inbounds"].as_array().unwrap();
        assert_eq!(inbounds[0]["protocol"], "socks");
        assert_eq!(inbounds[1]["protocol"], "http");
        assert_eq!(inbounds[2]["protocol"], "dokodemo-door");

        let proxy = &out["outbounds"][0];
        assert_eq!(proxy["protocol"], "vless");
        assert_eq!(proxy["settings"]["vnext"][0]["users"][0]["flow"], "xtls-rprx-vision");
        assert_eq!(proxy["streamSettings"]["network"], "raw");
        assert_eq!(proxy["streamSettings"]["security"], "reality");
        assert_eq!(proxy["streamSettings"]["realitySettings"]["publicKey"], "PubKey123");
    }

    #[test]
    fn test_xray_xhttp_and_ws_transports() {
        let mut node = ServerNode::new("XHTTP", ProtocolType::Vless, "x.example.com", 443);
        node.uuid = Some("11111111-1111-1111-1111-111111111111".into());
        node.transport.r#type = TransportType::Xhttp;
        node.transport.path = Some("/split".into());
        node.tls.security = TlsSecurity::Tls;
        node.tls.server_name = Some("x.example.com".into());

        let cfg = AppConfig::default();
        let out = generate_xray_config(&cfg, &node, Path::new("nonexistent")).unwrap();
        let proxy = &out["outbounds"][0];
        assert_eq!(proxy["streamSettings"]["network"], "xhttp");
        assert_eq!(proxy["streamSettings"]["xhttpSettings"]["path"], "/split");
        assert_eq!(proxy["streamSettings"]["security"], "tls");
    }

    #[test]
    fn test_xray_preserves_raw_outbounds_balancer_and_observatory() {
        let json_arr = r#"[{
          "remarks": "🇷🇺 LTE",
          "observatory": { "subjectSelector": ["proxy", "bridge-vk"], "probeInterval": "1m" },
          "routing": {
            "balancers": [{ "tag": "Main_With_VK_Backup", "selector": ["proxy", "bridge-vk"] }],
            "rules": [{ "type": "field", "network": "tcp,udp", "balancerTag": "Main_With_VK_Backup" }]
          },
          "outbounds": [
            {
              "tag": "vx1",
              "protocol": "vless",
              "settings": { "vnext": [{ "address": "1.2.3.4", "port": 443, "users": [{ "id": "uuid-1" }] }] },
              "streamSettings": {
                "network": "xhttp",
                "xhttpSettings": { "path": "/lte", "extra": { "xmux": { "maxConcurrency": "16-32" } } }
              }
            }
          ]
        }]"#;

        let nodes = crate::parser::parse_import_text(json_arr).unwrap();
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].primary_outbound_tag.as_deref(), Some("Main_With_VK_Backup"));

        let cfg = AppConfig::default();
        let out = generate_xray_config(&cfg, &nodes[0], Path::new("nonexistent")).unwrap();

        assert!(out.get("observatory").is_some());
        assert_eq!(out["outbounds"][0]["tag"], "vx1");
        assert_eq!(
            out["outbounds"][0]["streamSettings"]["xhttpSettings"]["extra"]["xmux"]["maxConcurrency"],
            "16-32"
        );
        // Check direct outbound uses sockopt.domainStrategy instead of deprecated settings.domainStrategy
        let direct = out["outbounds"].as_array().unwrap().iter().find(|o| o["tag"] == "direct").unwrap();
        assert!(direct["settings"].get("domainStrategy").is_none());
        assert_eq!(direct["streamSettings"]["sockopt"]["domainStrategy"], "UseIPv4");
        // Check routing uses balancerTag
        assert_eq!(out["routing"]["balancers"][0]["tag"], "Main_With_VK_Backup");
        assert_eq!(out["routing"]["rules"].as_array().unwrap().last().unwrap()["balancerTag"], "Main_With_VK_Backup");
    }

    #[test]
    fn test_xray_tun_injects_sockopt_interface() {
        let mut cfg = AppConfig::default();
        cfg.proxy_mode = ProxyMode::Tun;
        let uri = "vless://550e8400-e29b-41d4-a716-446655440000@1.2.3.4:443?type=tcp&security=tls#Test";
        let node = parse_single_uri(uri).unwrap();

        let out =
            generate_xray_config_with_iface(&cfg, &node, Path::new("nonexistent"), Some("Ethernet"))
                .unwrap();
        let obs = out["outbounds"].as_array().unwrap();
        assert_eq!(obs[0]["streamSettings"]["sockopt"]["interface"], "Ethernet");
        let direct = obs.iter().find(|o| o["tag"] == "direct").unwrap();
        assert_eq!(direct["streamSettings"]["sockopt"]["interface"], "Ethernet");
        assert_eq!(direct["streamSettings"]["sockopt"]["domainStrategy"], "UseIPv4");
    }
}
