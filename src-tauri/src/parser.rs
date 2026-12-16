use crate::models::{
    MuxConfig, ProtocolType, ServerNode, SubscriptionUserInfo, TlsConfig, TlsSecurity,
    TransportConfig, TransportType,
};
use base64::engine::general_purpose::{STANDARD, STANDARD_NO_PAD, URL_SAFE, URL_SAFE_NO_PAD};
use base64::Engine;
use std::collections::{HashMap, HashSet};
use thiserror::Error;
use url::Url;

#[derive(Debug, Error)]
pub enum ParserError {
    #[error("Empty input")]
    EmptyInput,
    #[error("Unsupported or invalid URI scheme: {0}")]
    UnsupportedScheme(String),
    #[error("Invalid URI '{0}': {1}")]
    InvalidUri(String, String),
    #[error("Base64 decode failed: {0}")]
    Base64Error(String),
    #[error("JSON parse failed: {0}")]
    JsonError(String),
    #[error("YAML parse failed: {0}")]
    YamlError(String),
    #[error("No valid server nodes found: {0}")]
    NoNodesFound(String),
}

const KNOWN_SCHEMES: &[&str] = &[
    "vless://",
    "vmess://",
    "trojan://",
    "ss://",
    "hysteria2://",
    "hy2://",
    "tuic://",
    "wireguard://",
    "wg://",
];

/// Decodes Base64 tolerantly (standard or URL-safe, with or without padding, ignoring whitespace).
pub fn decode_base64_bytes(input: &str) -> Result<Vec<u8>, ParserError> {
    let cleaned: String = input.chars().filter(|c| !c.is_whitespace()).collect();
    if cleaned.is_empty() {
        return Err(ParserError::Base64Error("empty input".to_string()));
    }
    STANDARD
        .decode(&cleaned)
        .or_else(|_| STANDARD_NO_PAD.decode(&cleaned))
        .or_else(|_| URL_SAFE.decode(&cleaned))
        .or_else(|_| URL_SAFE_NO_PAD.decode(&cleaned))
        .map_err(|e| ParserError::Base64Error(e.to_string()))
}

pub fn decode_base64_str(input: &str) -> Result<String, ParserError> {
    let bytes = decode_base64_bytes(input)?;
    String::from_utf8(bytes).map_err(|e| ParserError::Base64Error(e.to_string()))
}

/// Parses `Subscription-Userinfo: upload=123; download=456; total=789; expire=1700000000`
pub fn parse_subscription_userinfo(header: &str) -> Option<SubscriptionUserInfo> {
    let mut info = SubscriptionUserInfo::default();
    let mut found_any = false;

    for part in header.split(';') {
        let part = part.trim();
        if let Some((k, v)) = part.split_once('=') {
            let key = k.trim().to_ascii_lowercase();
            let val_str = v.trim();
            match key.as_str() {
                "upload" => {
                    if let Ok(n) = val_str.parse::<u64>() {
                        info.upload = n;
                        found_any = true;
                    }
                }
                "download" => {
                    if let Ok(n) = val_str.parse::<u64>() {
                        info.download = n;
                        found_any = true;
                    }
                }
                "total" => {
                    if let Ok(n) = val_str.parse::<u64>() {
                        info.total = n;
                        found_any = true;
                    }
                }
                "expire" => {
                    if let Ok(n) = val_str.parse::<i64>() {
                        info.expire = Some(n);
                        found_any = true;
                    }
                }
                _ => {}
            }
        }
    }

    if found_any {
        Some(info)
    } else {
        None
    }
}

/// Parses `Profile-Title` header, supporting `base64:<encoded>` and plain UTF-8 text.
pub fn parse_profile_title(header: &str) -> Option<String> {
    let trimmed = header.trim();
    if trimmed.is_empty() {
        return None;
    }
    if let Some(b64) = trimmed
        .strip_prefix("base64:")
        .or_else(|| trimmed.strip_prefix("BASE64:"))
    {
        if let Ok(decoded) = decode_base64_str(b64) {
            let clean = decoded.trim().to_string();
            if !clean.is_empty() {
                return Some(clean);
            }
        }
    }
    Some(percent_decode(trimmed))
}

fn percent_decode(s: &str) -> String {
    url::form_urlencoded::parse(s.as_bytes())
        .map(|(k, v)| {
            if v.is_empty() {
                k.into_owned()
            } else {
                format!("{k}={v}")
            }
        })
        .collect::<Vec<_>>()
        .join("&")
}

fn decode_fragment(url: &Url) -> String {
    url.fragment()
        .map(percent_decode)
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| {
            format!(
                "{}:{}",
                url.host_str().unwrap_or("server"),
                url.port().unwrap_or(443)
            )
        })
}

fn query_map(url: &Url) -> HashMap<String, String> {
    url.query_pairs()
        .map(|(k, v)| (k.into_owned(), v.into_owned()))
        .collect()
}

fn is_truthy(val: Option<&String>) -> bool {
    matches!(
        val.map(|s| s.to_ascii_lowercase()).as_deref(),
        Some("1") | Some("true") | Some("yes")
    )
}

fn parse_alpn(val: Option<&String>) -> Option<Vec<String>> {
    val.map(|s| {
        s.split(',')
            .map(|p| p.trim().to_string())
            .filter(|p| !p.is_empty())
            .collect::<Vec<_>>()
    })
    .filter(|v| !v.is_empty())
}

fn parse_transport_type(s: Option<&str>) -> TransportType {
    match s.map(|v| v.to_ascii_lowercase()).as_deref() {
        Some("ws") | Some("websocket") => TransportType::Ws,
        Some("grpc") => TransportType::Grpc,
        Some("httpupgrade") => TransportType::HttpUpgrade,
        Some("xhttp") | Some("splithttp") => TransportType::Xhttp,
        Some("quic") => TransportType::Quic,
        _ => TransportType::Tcp,
    }
}

fn has_known_scheme(line: &str) -> bool {
    let lower = line.to_ascii_lowercase();
    KNOWN_SCHEMES.iter().any(|s| lower.starts_with(s))
}

/// Filters out informational placeholder entries (e.g. `0.0.0.0:1`, `127.0.0.1`, port `1`).
pub fn is_placeholder_node(node: &ServerNode) -> bool {
    let addr = node.address.trim();
    addr == "0.0.0.0" || addr == "127.0.0.1" || node.port <= 1
}

/// Auto-detects format (Clash YAML, Xray JSON, plain URI list, or Base64-encoded) and parses nodes.
pub fn parse_import_text(raw: &str) -> Result<Vec<ServerNode>, ParserError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(ParserError::EmptyInput);
    }

    // 1. Check if input contains direct URI lines
    let direct_uri_lines: Vec<&str> = trimmed
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && has_known_scheme(l))
        .collect();

    if !direct_uri_lines.is_empty() {
        let mut nodes = Vec::new();
        let mut seen = HashSet::new();
        let mut skipped_placeholders = 0usize;
        let mut last_err = None;
        for line in direct_uri_lines {
            if !seen.insert(line.to_string()) {
                continue;
            }
            match parse_single_uri(line) {
                Ok(node) if !is_placeholder_node(&node) => nodes.push(node),
                Ok(_) => skipped_placeholders += 1,
                Err(e) => last_err = Some(e),
            }
        }
        if !nodes.is_empty() {
            return Ok(nodes);
        }
        if let Some(e) = last_err {
            return Err(e);
        }
        return Err(ParserError::NoNodesFound(format!(
            "all {skipped_placeholders} URI entries were placeholders (0.0.0.0 / 127.0.0.1 / port<=1)"
        )));
    }

    // 2. Check if Xray JSON array / single profile
    if trimmed.starts_with('[') || trimmed.starts_with('{') {
        if let Ok(nodes) = parse_xray_json_profiles(trimmed) {
            return Ok(nodes);
        }
        if let Ok(value) = serde_json::from_str::<serde_json::Value>(trimmed) {
            let nodes = parse_wrapped_subscription_json(&value);
            if !nodes.is_empty() {
                return Ok(nodes);
            }
        }
        return Err(ParserError::NoNodesFound(
            "JSON response contains no supported server profiles or subscription data".into(),
        ));
    }

    // 3. Check if Clash / Mihomo YAML
    if looks_like_clash_yaml(trimmed) {
        return parse_clash_yaml(trimmed);
    }

    // 4. Try Base64 decode -> URI lines (or JSON/YAML inside Base64)
    if let Ok(decoded) = decode_base64_str(trimmed) {
        let dec_trimmed = decoded.trim();
        if dec_trimmed.starts_with('[') || dec_trimmed.starts_with('{') {
            if let Ok(nodes) = parse_xray_json_profiles(dec_trimmed) {
                return Ok(nodes);
            }
            if let Ok(value) = serde_json::from_str::<serde_json::Value>(dec_trimmed) {
                let nodes = parse_wrapped_subscription_json(&value);
                if !nodes.is_empty() {
                    return Ok(nodes);
                }
            }
        }
        if looks_like_clash_yaml(dec_trimmed) {
            return parse_clash_yaml(dec_trimmed);
        }
        let mut nodes = Vec::new();
        let mut seen = HashSet::new();
        let mut skipped_placeholders = 0usize;
        for line in dec_trimmed.lines().map(str::trim).filter(|l| !l.is_empty()) {
            if has_known_scheme(line) {
                if !seen.insert(line.to_string()) {
                    continue;
                }
                if let Ok(node) = parse_single_uri(line) {
                    if !is_placeholder_node(&node) {
                        nodes.push(node);
                    } else {
                        skipped_placeholders += 1;
                    }
                }
            }
        }
        if !nodes.is_empty() {
            return Ok(nodes);
        }
        return Err(ParserError::NoNodesFound(format!(
            "Base64 decoded to {} characters; no valid server nodes found ({skipped_placeholders} placeholders skipped)",
            dec_trimmed.len()
        )));
    }

    Err(ParserError::NoNodesFound(
        "Unrecognized subscription format; response content was omitted".into(),
    ))
}

fn parse_wrapped_subscription_json(value: &serde_json::Value) -> Vec<ServerNode> {
    match value {
        serde_json::Value::String(text) => parse_import_text(text).unwrap_or_default(),
        serde_json::Value::Array(items) => items
            .iter()
            .flat_map(parse_wrapped_subscription_json)
            .collect(),
        serde_json::Value::Object(object) => {
            if let Ok(text) = serde_json::to_string(value) {
                if let Ok(nodes) = parse_clash_yaml(&text) {
                    return nodes;
                }
            }
            let nodes = parse_xray_profile_nodes(value);
            if !nodes.is_empty() {
                return nodes;
            }
            [
                "data",
                "content",
                "subscription",
                "config",
                "message",
                "text",
                "result",
                "response",
                "payload",
                "items",
                "configs",
                "servers",
                "proxies",
            ]
            .iter()
            .filter_map(|key| object.get(*key))
            .flat_map(parse_wrapped_subscription_json)
            .collect()
        }
        _ => Vec::new(),
    }
}

fn looks_like_clash_yaml(text: &str) -> bool {
    text.lines().any(|l| {
        let t = l.trim_start();
        t.starts_with("proxies:")
    })
}

pub fn parse_single_uri(uri: &str) -> Result<ServerNode, ParserError> {
    let trimmed = uri.trim();
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("vless://") {
        parse_vless(trimmed)
    } else if lower.starts_with("vmess://") {
        parse_vmess(trimmed)
    } else if lower.starts_with("trojan://") {
        parse_trojan(trimmed)
    } else if lower.starts_with("ss://") {
        parse_shadowsocks(trimmed)
    } else if lower.starts_with("hysteria2://") || lower.starts_with("hy2://") {
        parse_hysteria2(trimmed)
    } else if lower.starts_with("tuic://") {
        parse_tuic(trimmed)
    } else if lower.starts_with("wireguard://") || lower.starts_with("wg://") {
        parse_wireguard(trimmed)
    } else {
        let scheme = trimmed.split("://").next().unwrap_or(trimmed);
        Err(ParserError::UnsupportedScheme(scheme.to_string()))
    }
}

fn parse_vless(uri: &str) -> Result<ServerNode, ParserError> {
    let url = Url::parse(uri).map_err(|e| ParserError::InvalidUri("vless".into(), e.to_string()))?;
    let address = url
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("vless".into(), "missing host".into()))?
        .to_string();
    let port = url.port().unwrap_or(443);
    let uuid = url.username();
    if uuid.is_empty() {
        return Err(ParserError::InvalidUri("vless".into(), "missing uuid".into()));
    }

    let q = query_map(&url);
    let mut node = ServerNode::new(decode_fragment(&url), ProtocolType::Vless, address, port);
    node.uuid = Some(uuid.to_string());
    node.flow = q.get("flow").filter(|s| !s.is_empty()).cloned();
    node.raw_uri = Some(uri.to_string());

    let t_type = parse_transport_type(q.get("type").map(String::as_str));
    node.transport = TransportConfig {
        r#type: t_type,
        path: q.get("path").filter(|s| !s.is_empty()).cloned(),
        host: q.get("host").filter(|s| !s.is_empty()).cloned(),
        service_name: q.get("serviceName").filter(|s| !s.is_empty()).cloned(),
        headers: None,
    };

    let security = match q.get("security").map(|s| s.to_ascii_lowercase()).as_deref() {
        Some("reality") => TlsSecurity::Reality,
        Some("tls") => TlsSecurity::Tls,
        _ => TlsSecurity::None,
    };

    node.tls = TlsConfig {
        security,
        server_name: q.get("sni").filter(|s| !s.is_empty()).cloned(),
        alpn: parse_alpn(q.get("alpn")),
        fingerprint: q.get("fp").filter(|s| !s.is_empty()).cloned(),
        insecure: is_truthy(q.get("allowInsecure").or_else(|| q.get("insecure"))),
        reality_public_key: q.get("pbk").filter(|s| !s.is_empty()).cloned(),
        reality_short_id: q.get("sid").filter(|s| !s.is_empty()).cloned(),
    };

    Ok(node)
}

#[derive(serde::Deserialize)]
struct VmessJson {
    ps: Option<String>,
    add: Option<String>,
    port: Option<serde_json::Value>,
    id: Option<String>,
    aid: Option<serde_json::Value>,
    scy: Option<String>,
    net: Option<String>,
    host: Option<String>,
    path: Option<String>,
    tls: Option<String>,
    sni: Option<String>,
    alpn: Option<String>,
    fp: Option<String>,
}

fn json_val_to_u16(val: Option<&serde_json::Value>) -> Option<u16> {
    match val? {
        serde_json::Value::Number(n) => n.as_u64().and_then(|v| u16::try_from(v).ok()),
        serde_json::Value::String(s) => s.trim().parse::<u16>().ok(),
        _ => None,
    }
}

fn parse_vmess(uri: &str) -> Result<ServerNode, ParserError> {
    let payload = uri
        .strip_prefix("vmess://")
        .or_else(|| uri.strip_prefix("VMESS://"))
        .ok_or_else(|| ParserError::InvalidUri("vmess".into(), "missing prefix".into()))?;
    let json_str = decode_base64_str(payload)?;
    let v: VmessJson =
        serde_json::from_str(&json_str).map_err(|e| ParserError::JsonError(e.to_string()))?;

    let address = v
        .add
        .filter(|s| !s.is_empty())
        .ok_or_else(|| ParserError::InvalidUri("vmess".into(), "missing add".into()))?;
    let port = json_val_to_u16(v.port.as_ref())
        .ok_or_else(|| ParserError::InvalidUri("vmess".into(), "invalid port".into()))?;
    let uuid = v
        .id
        .filter(|s| !s.is_empty())
        .ok_or_else(|| ParserError::InvalidUri("vmess".into(), "missing id".into()))?;

    let name = v
        .ps
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| format!("{address}:{port}"));

    let mut node = ServerNode::new(name, ProtocolType::Vmess, address, port);
    node.uuid = Some(uuid);
    node.alter_id = json_val_to_u16(v.aid.as_ref()).or(Some(0));
    node.method = v.scy.filter(|s| !s.is_empty()).or_else(|| Some("auto".to_string()));
    node.raw_uri = Some(uri.to_string());

    let t_type = parse_transport_type(v.net.as_deref());
    node.transport = TransportConfig {
        r#type: t_type,
        path: v.path.filter(|s| !s.is_empty()),
        host: v.host.filter(|s| !s.is_empty()),
        service_name: None,
        headers: None,
    };

    let security = if matches!(v.tls.as_deref(), Some("tls")) {
        TlsSecurity::Tls
    } else {
        TlsSecurity::None
    };

    node.tls = TlsConfig {
        security,
        server_name: v.sni.filter(|s| !s.is_empty()),
        alpn: parse_alpn(v.alpn.as_ref()),
        fingerprint: v.fp.filter(|s| !s.is_empty()),
        insecure: false,
        reality_public_key: None,
        reality_short_id: None,
    };

    Ok(node)
}

fn parse_trojan(uri: &str) -> Result<ServerNode, ParserError> {
    let url = Url::parse(uri).map_err(|e| ParserError::InvalidUri("trojan".into(), e.to_string()))?;
    let address = url
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("trojan".into(), "missing host".into()))?
        .to_string();
    let port = url.port().unwrap_or(443);
    let password = percent_decode(url.username());
    if password.is_empty() {
        return Err(ParserError::InvalidUri("trojan".into(), "missing password".into()));
    }

    let q = query_map(&url);
    let mut node = ServerNode::new(decode_fragment(&url), ProtocolType::Trojan, address, port);
    node.password = Some(password);
    node.raw_uri = Some(uri.to_string());

    let t_type = parse_transport_type(q.get("type").map(String::as_str));
    node.transport = TransportConfig {
        r#type: t_type,
        path: q.get("path").filter(|s| !s.is_empty()).cloned(),
        host: q.get("host").filter(|s| !s.is_empty()).cloned(),
        service_name: q.get("serviceName").filter(|s| !s.is_empty()).cloned(),
        headers: None,
    };

    let security = match q.get("security").map(|s| s.to_ascii_lowercase()).as_deref() {
        Some("none") => TlsSecurity::None,
        Some("reality") => TlsSecurity::Reality,
        _ => TlsSecurity::Tls,
    };

    node.tls = TlsConfig {
        security,
        server_name: q.get("sni").filter(|s| !s.is_empty()).cloned(),
        alpn: parse_alpn(q.get("alpn")),
        fingerprint: q.get("fp").filter(|s| !s.is_empty()).cloned(),
        insecure: is_truthy(q.get("allowInsecure").or_else(|| q.get("insecure"))),
        reality_public_key: q.get("pbk").filter(|s| !s.is_empty()).cloned(),
        reality_short_id: q.get("sid").filter(|s| !s.is_empty()).cloned(),
    };

    Ok(node)
}

fn parse_shadowsocks(uri: &str) -> Result<ServerNode, ParserError> {
    let rest = uri
        .strip_prefix("ss://")
        .or_else(|| uri.strip_prefix("SS://"))
        .ok_or_else(|| ParserError::InvalidUri("ss".into(), "missing prefix".into()))?;

    let (without_frag, frag) = match rest.split_once('#') {
        Some((a, b)) => (a, Some(percent_decode(b))),
        None => (rest, None),
    };

    let (main_part, _query) = without_frag
        .split_once('?')
        .map(|(a, b)| (a, Some(b)))
        .unwrap_or((without_frag, None));

    let (method, password, address, port) = if let Some((userinfo, hostport)) = main_part.split_once('@') {
        // SIP002: userinfo may be base64(method:password) or plain method:password
        let decoded_userinfo = if userinfo.contains(':') {
            percent_decode(userinfo)
        } else {
            decode_base64_str(userinfo)?
        };
        let (m, p) = decoded_userinfo
            .split_once(':')
            .ok_or_else(|| ParserError::InvalidUri("ss".into(), "invalid userinfo".into()))?;
        let (host, port) = split_host_port(hostport)?;
        (m.to_string(), p.to_string(), host, port)
    } else {
        // Legacy format: ss://base64(method:password@host:port)
        let decoded = decode_base64_str(main_part)?;
        let (userinfo, hostport) = decoded
            .rsplit_once('@')
            .ok_or_else(|| ParserError::InvalidUri("ss".into(), "missing @ in legacy ss".into()))?;
        let (m, p) = userinfo
            .split_once(':')
            .ok_or_else(|| ParserError::InvalidUri("ss".into(), "invalid legacy userinfo".into()))?;
        let (host, port) = split_host_port(hostport)?;
        (m.to_string(), p.to_string(), host, port)
    };

    let name = frag
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| format!("{address}:{port}"));

    let mut node = ServerNode::new(name, ProtocolType::Shadowsocks, address, port);
    node.method = Some(method);
    node.password = Some(password);
    node.raw_uri = Some(uri.to_string());
    Ok(node)
}

fn split_host_port(hostport: &str) -> Result<(String, u16), ParserError> {
    let dummy = format!("http://{hostport}");
    let u = Url::parse(&dummy).map_err(|e| ParserError::InvalidUri("hostport".into(), e.to_string()))?;
    let host = u
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("hostport".into(), "missing host".into()))?
        .to_string();
    let port = u
        .port()
        .ok_or_else(|| ParserError::InvalidUri("hostport".into(), "missing port".into()))?;
    Ok((host, port))
}

fn parse_hysteria2(uri: &str) -> Result<ServerNode, ParserError> {
    // Normalize hy2:// to hysteria2:// for Url::parse
    let normalized = if uri.to_ascii_lowercase().starts_with("hy2://") {
        format!("hysteria2://{}", &uri[6..])
    } else {
        uri.to_string()
    };
    let url = Url::parse(&normalized)
        .map_err(|e| ParserError::InvalidUri("hysteria2".into(), e.to_string()))?;
    let address = url
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("hysteria2".into(), "missing host".into()))?
        .to_string();
    let port = url.port().unwrap_or(443);
    let password = percent_decode(url.username());
    let q = query_map(&url);

    let mut node = ServerNode::new(decode_fragment(&url), ProtocolType::Hysteria2, address, port);
    if !password.is_empty() {
        node.password = Some(password);
    }
    node.obfs = q.get("obfs").filter(|s| !s.is_empty()).cloned();
    node.obfs_password = q.get("obfs-password").filter(|s| !s.is_empty()).cloned();
    node.up_mbps = q.get("upmbps").and_then(|s| s.parse::<u32>().ok());
    node.down_mbps = q.get("downmbps").and_then(|s| s.parse::<u32>().ok());
    node.raw_uri = Some(uri.to_string());

    node.tls = TlsConfig {
        security: TlsSecurity::Tls,
        server_name: q.get("sni").filter(|s| !s.is_empty()).cloned(),
        alpn: parse_alpn(q.get("alpn")),
        fingerprint: q.get("fp").filter(|s| !s.is_empty()).cloned(),
        insecure: is_truthy(q.get("insecure").or_else(|| q.get("allowInsecure"))),
        reality_public_key: None,
        reality_short_id: None,
    };

    Ok(node)
}

fn parse_tuic(uri: &str) -> Result<ServerNode, ParserError> {
    let url = Url::parse(uri).map_err(|e| ParserError::InvalidUri("tuic".into(), e.to_string()))?;
    let address = url
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("tuic".into(), "missing host".into()))?
        .to_string();
    let port = url.port().unwrap_or(443);
    let uuid = url.username().to_string();
    let password = url.password().map(percent_decode);
    if uuid.is_empty() {
        return Err(ParserError::InvalidUri("tuic".into(), "missing uuid".into()));
    }

    let q = query_map(&url);
    let mut node = ServerNode::new(decode_fragment(&url), ProtocolType::Tuic, address, port);
    node.uuid = Some(uuid);
    node.password = password;
    node.congestion_control = q
        .get("congestion_control")
        .filter(|s| !s.is_empty())
        .cloned()
        .or_else(|| Some("bbr".to_string()));
    node.raw_uri = Some(uri.to_string());

    node.tls = TlsConfig {
        security: TlsSecurity::Tls,
        server_name: q.get("sni").filter(|s| !s.is_empty()).cloned(),
        alpn: parse_alpn(q.get("alpn")),
        fingerprint: None,
        insecure: is_truthy(q.get("allow_insecure").or_else(|| q.get("insecure"))),
        reality_public_key: None,
        reality_short_id: None,
    };

    Ok(node)
}

fn parse_wireguard(uri: &str) -> Result<ServerNode, ParserError> {
    let normalized = if uri.to_ascii_lowercase().starts_with("wg://") {
        format!("wireguard://{}", &uri[5..])
    } else {
        uri.to_string()
    };
    let url = Url::parse(&normalized)
        .map_err(|e| ParserError::InvalidUri("wireguard".into(), e.to_string()))?;
    let address = url
        .host_str()
        .ok_or_else(|| ParserError::InvalidUri("wireguard".into(), "missing host".into()))?
        .to_string();
    let port = url.port().unwrap_or(51820);
    let private_key = percent_decode(url.username());
    let q = query_map(&url);

    let mut node = ServerNode::new(decode_fragment(&url), ProtocolType::Wireguard, address, port);
    node.wg_private_key = if private_key.is_empty() {
        q.get("privatekey").cloned()
    } else {
        Some(private_key)
    };
    node.wg_peer_public_key = q.get("publickey").filter(|s| !s.is_empty()).cloned();
    node.wg_preshared_key = q.get("presharedkey").filter(|s| !s.is_empty()).cloned();
    node.wg_local_address = q.get("address").map(|s| {
        s.split(',')
            .map(|a| a.trim().to_string())
            .filter(|a| !a.is_empty())
            .collect()
    });
    node.wg_mtu = q.get("mtu").and_then(|s| s.parse::<u16>().ok());
    node.wg_reserved = q.get("reserved").map(|s| {
        s.split(',')
            .filter_map(|b| b.trim().parse::<u8>().ok())
            .collect()
    });
    node.raw_uri = Some(uri.to_string());

    Ok(node)
}

/// Parses Clash / Mihomo YAML profile (`proxies:` list) into `Vec<ServerNode>`.
pub fn parse_clash_yaml(yaml_str: &str) -> Result<Vec<ServerNode>, ParserError> {
    let doc: serde_yaml::Value =
        serde_yaml::from_str(yaml_str).map_err(|e| ParserError::YamlError(e.to_string()))?;

    let proxies = doc
        .get("proxies")
        .and_then(|v| v.as_sequence())
        .ok_or_else(|| ParserError::YamlError("missing 'proxies' sequence".into()))?;

    let mut nodes = Vec::new();
    let mut skipped_placeholders = 0usize;
    for item in proxies {
        if let Some(node) = parse_clash_proxy_item(item) {
            if !is_placeholder_node(&node) {
                nodes.push(node);
            } else {
                skipped_placeholders += 1;
            }
        }
    }

    if nodes.is_empty() {
        Err(ParserError::NoNodesFound(format!(
            "Clash YAML 'proxies' had {} entries, {} placeholders skipped",
            proxies.len(),
            skipped_placeholders
        )))
    } else {
        Ok(nodes)
    }
}

fn yaml_str(val: &serde_yaml::Value, key: &str) -> Option<String> {
    val.get(key).and_then(|v| v.as_str()).map(str::to_string)
}

fn yaml_u16(val: &serde_yaml::Value, key: &str) -> Option<u16> {
    val.get(key).and_then(|v| {
        v.as_u64()
            .and_then(|n| u16::try_from(n).ok())
            .or_else(|| v.as_str().and_then(|s| s.parse::<u16>().ok()))
    })
}

fn yaml_bool(val: &serde_yaml::Value, key: &str) -> bool {
    val.get(key).and_then(|v| v.as_bool()).unwrap_or(false)
}

fn yaml_alpn(val: &serde_yaml::Value) -> Option<Vec<String>> {
    val.get("alpn")
        .and_then(|v| v.as_sequence())
        .map(|seq| {
            seq.iter()
                .filter_map(|x| x.as_str().map(str::to_string))
                .collect::<Vec<_>>()
        })
        .filter(|v| !v.is_empty())
}

fn parse_clash_transport(item: &serde_yaml::Value) -> TransportConfig {
    let net = yaml_str(item, "network");
    let t_type = parse_transport_type(net.as_deref());
    let mut cfg = TransportConfig {
        r#type: t_type,
        ..Default::default()
    };

    if let Some(ws) = item.get("ws-opts") {
        cfg.path = yaml_str(ws, "path");
        if let Some(headers) = ws.get("headers").and_then(|h| h.as_mapping()) {
            let mut map = HashMap::new();
            for (k, v) in headers {
                if let (Some(ks), Some(vs)) = (k.as_str(), v.as_str()) {
                    if ks.eq_ignore_ascii_case("host") {
                        cfg.host = Some(vs.to_string());
                    }
                    map.insert(ks.to_string(), vs.to_string());
                }
            }
            if !map.is_empty() {
                cfg.headers = Some(map);
            }
        }
    }

    if let Some(grpc) = item.get("grpc-opts") {
        cfg.service_name = yaml_str(grpc, "grpc-service-name");
    }

    cfg
}

fn parse_clash_tls(item: &serde_yaml::Value, force_tls: bool) -> TlsConfig {
    let has_reality = item.get("reality-opts").is_some();
    let tls_flag = yaml_bool(item, "tls") || force_tls;
    let security = if has_reality {
        TlsSecurity::Reality
    } else if tls_flag {
        TlsSecurity::Tls
    } else {
        TlsSecurity::None
    };

    let reality_opts = item.get("reality-opts");
    TlsConfig {
        security,
        server_name: yaml_str(item, "servername").or_else(|| yaml_str(item, "sni")),
        alpn: yaml_alpn(item),
        fingerprint: yaml_str(item, "client-fingerprint"),
        insecure: yaml_bool(item, "skip-cert-verify"),
        reality_public_key: reality_opts.and_then(|r| yaml_str(r, "public-key")),
        reality_short_id: reality_opts.and_then(|r| yaml_str(r, "short-id")),
    }
}

fn parse_clash_proxy_item(item: &serde_yaml::Value) -> Option<ServerNode> {
    let p_type = yaml_str(item, "type")?.to_ascii_lowercase();
    let name = yaml_str(item, "name").unwrap_or_else(|| "Unnamed".to_string());
    let server = yaml_str(item, "server")?;
    let port = yaml_u16(item, "port")?;

    let protocol = match p_type.as_str() {
        "vless" => ProtocolType::Vless,
        "vmess" => ProtocolType::Vmess,
        "trojan" => ProtocolType::Trojan,
        "ss" | "shadowsocks" => ProtocolType::Shadowsocks,
        "hysteria2" => ProtocolType::Hysteria2,
        "tuic" => ProtocolType::Tuic,
        "wireguard" => ProtocolType::Wireguard,
        _ => return None,
    };

    let mut node = ServerNode::new(name, protocol, server, port);
    node.uuid = yaml_str(item, "uuid");
    node.password = yaml_str(item, "password");
    node.method = yaml_str(item, "cipher");
    node.alter_id = yaml_u16(item, "alterId");
    node.flow = yaml_str(item, "flow");
    node.obfs = yaml_str(item, "obfs");
    node.obfs_password = yaml_str(item, "obfs-password");
    node.congestion_control = yaml_str(item, "congestion-controller");
    node.wg_private_key = yaml_str(item, "private-key");
    node.wg_peer_public_key = yaml_str(item, "public-key");
    node.wg_preshared_key = yaml_str(item, "pre-shared-key");
    node.wg_mtu = yaml_u16(item, "mtu");

    if let Some(ip) = yaml_str(item, "ip") {
        node.wg_local_address = Some(vec![ip]);
    }

    node.transport = parse_clash_transport(item);
    let force_tls = matches!(
        protocol,
        ProtocolType::Trojan | ProtocolType::Hysteria2 | ProtocolType::Tuic
    );
    node.tls = parse_clash_tls(item, force_tls);

    if let Some(smux) = item.get("smux") {
        if yaml_bool(smux, "enabled") {
            node.mux = Some(MuxConfig {
                enabled: true,
                protocol: yaml_str(smux, "protocol").unwrap_or_else(|| "h2mux".to_string()),
                max_connections: yaml_u16(smux, "max-connections"),
                min_streams: yaml_u16(smux, "min-streams"),
                padding: yaml_bool(smux, "padding"),
            });
        }
    }

    Some(node)
}

/// Parses a JSON array (or single object) of full Xray-core configs into `Vec<ServerNode>`.
pub fn parse_xray_json_profiles(raw: &str) -> Result<Vec<ServerNode>, ParserError> {
    let parsed: serde_json::Value =
        serde_json::from_str(raw).map_err(|e| ParserError::JsonError(e.to_string()))?;

    let profiles: Vec<&serde_json::Value> = match &parsed {
        serde_json::Value::Array(arr) => arr.iter().collect(),
        serde_json::Value::Object(_) => vec![&parsed],
        _ => return Err(ParserError::NoNodesFound("JSON root is not array or object".into())),
    };

    let mut nodes = Vec::new();
    let mut skipped_placeholders = 0usize;
    for profile in &profiles {
        for node in parse_xray_profile_nodes(profile) {
            if !is_placeholder_node(&node) {
                nodes.push(node);
            } else {
                skipped_placeholders += 1;
            }
        }
    }

    if nodes.is_empty() {
        Err(ParserError::NoNodesFound(format!(
            "Xray JSON had {} profiles, {} placeholders skipped",
            profiles.len(),
            skipped_placeholders
        )))
    } else {
        Ok(nodes)
    }
}

fn parse_xray_profile_nodes(profile: &serde_json::Value) -> Vec<ServerNode> {
    let Some(outbounds) = profile.get("outbounds").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    let proxy_outbounds: Vec<&serde_json::Value> = outbounds
        .iter()
        .filter(|ob| {
            matches!(
                jstr(ob, "protocol").as_deref(),
                Some("vless") | Some("vmess") | Some("trojan") | Some("shadowsocks") | Some("wireguard")
            )
        })
        .collect();
    let has_balancers = profile
        .pointer("/routing/balancers")
        .and_then(serde_json::Value::as_array)
        .is_some_and(|balancers| !balancers.is_empty());

    if proxy_outbounds.len() <= 1 || has_balancers {
        return parse_single_xray_profile(profile).into_iter().collect();
    }

    proxy_outbounds
        .into_iter()
        .filter_map(|outbound| {
            let mut single_profile = profile.clone();
            let object = single_profile.as_object_mut()?;
            object.insert("outbounds".into(), serde_json::Value::Array(vec![outbound.clone()]));
            object.remove("remarks");
            parse_single_xray_profile(&single_profile)
        })
        .collect()
}

fn jstr(val: &serde_json::Value, key: &str) -> Option<String> {
    val.get(key).and_then(|v| v.as_str()).map(str::to_string)
}

fn ju16(val: &serde_json::Value, key: &str) -> Option<u16> {
    val.get(key).and_then(|v| {
        v.as_u64()
            .and_then(|n| u16::try_from(n).ok())
            .or_else(|| v.as_str().and_then(|s| s.parse::<u16>().ok()))
    })
}

fn parse_xray_stream(stream: Option<&serde_json::Value>) -> (TransportConfig, TlsConfig) {
    let Some(s) = stream else {
        return (TransportConfig::default(), TlsConfig::default());
    };

    let net = jstr(s, "network");
    let t_type = match net.as_deref().map(str::to_ascii_lowercase).as_deref() {
        Some("ws") | Some("websocket") => TransportType::Ws,
        Some("grpc") => TransportType::Grpc,
        Some("httpupgrade") => TransportType::HttpUpgrade,
        Some("xhttp") | Some("splithttp") => TransportType::Xhttp,
        Some("quic") => TransportType::Quic,
        _ => TransportType::Tcp,
    };

    let mut transport = TransportConfig {
        r#type: t_type,
        ..Default::default()
    };

    if let Some(ws) = s.get("wsSettings") {
        transport.path = jstr(ws, "path");
        transport.host = jstr(ws, "host").or_else(|| {
            ws.get("headers")
                .and_then(|h| jstr(h, "Host").or_else(|| jstr(h, "host")))
        });
    }
    if let Some(grpc) = s.get("grpcSettings") {
        transport.service_name = jstr(grpc, "serviceName");
    }
    if let Some(hu) = s.get("httpupgradeSettings") {
        transport.path = jstr(hu, "path");
        transport.host = jstr(hu, "host");
    }
    if let Some(xh) = s.get("xhttpSettings").or_else(|| s.get("splithttpSettings")) {
        transport.path = jstr(xh, "path");
        transport.host = jstr(xh, "host");
    }

    let sec = jstr(s, "security");
    let security = match sec.as_deref().map(str::to_ascii_lowercase).as_deref() {
        Some("reality") => TlsSecurity::Reality,
        Some("tls") => TlsSecurity::Tls,
        _ => TlsSecurity::None,
    };

    let tls_obj = if security == TlsSecurity::Reality {
        s.get("realitySettings")
    } else {
        s.get("tlsSettings")
    };

    let alpn = tls_obj
        .and_then(|t| t.get("alpn"))
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(str::to_string))
                .collect::<Vec<_>>()
        })
        .filter(|v| !v.is_empty());

    let tls = TlsConfig {
        security,
        server_name: tls_obj.and_then(|t| jstr(t, "serverName")),
        alpn,
        fingerprint: tls_obj.and_then(|t| jstr(t, "fingerprint")),
        insecure: tls_obj
            .and_then(|t| t.get("allowInsecure"))
            .and_then(|v| v.as_bool())
            .unwrap_or(false),
        reality_public_key: tls_obj.and_then(|t| jstr(t, "publicKey")),
        reality_short_id: tls_obj.and_then(|t| jstr(t, "shortId")),
    };

    (transport, tls)
}

fn parse_single_xray_profile(profile: &serde_json::Value) -> Option<ServerNode> {
    let outbounds = profile.get("outbounds")?.as_array()?;
    let proxy_outbounds: Vec<serde_json::Value> = outbounds
        .iter()
        .filter(|ob| {
            matches!(
                jstr(ob, "protocol").as_deref(),
                Some("vless")
                    | Some("vmess")
                    | Some("trojan")
                    | Some("shadowsocks")
                    | Some("wireguard")
            )
        })
        .cloned()
        .collect();

    let proxy_ob = proxy_outbounds.first()?;
    let proto_str = jstr(proxy_ob, "protocol")?;
    let settings = proxy_ob.get("settings")?;
    let remarks = jstr(profile, "remarks")
        .or_else(|| jstr(proxy_ob, "tag"))
        .filter(|s| !s.trim().is_empty());

    let mut node = match proto_str.as_str() {
        "vless" => {
            let vnext = settings.get("vnext")?.as_array()?.first()?;
            let addr = jstr(vnext, "address")?;
            let port = ju16(vnext, "port")?;
            let user = vnext.get("users")?.as_array()?.first()?;
            let name = remarks.unwrap_or_else(|| format!("{addr}:{port}"));
            let mut n = ServerNode::new(name, ProtocolType::Vless, addr, port);
            n.uuid = jstr(user, "id");
            n.flow = jstr(user, "flow").filter(|s| !s.is_empty());
            n
        }
        "vmess" => {
            let vnext = settings.get("vnext")?.as_array()?.first()?;
            let addr = jstr(vnext, "address")?;
            let port = ju16(vnext, "port")?;
            let user = vnext.get("users")?.as_array()?.first()?;
            let name = remarks.unwrap_or_else(|| format!("{addr}:{port}"));
            let mut n = ServerNode::new(name, ProtocolType::Vmess, addr, port);
            n.uuid = jstr(user, "id");
            n.alter_id = ju16(user, "alterId");
            n.method = jstr(user, "security");
            n
        }
        "trojan" => {
            let srv = settings.get("servers")?.as_array()?.first()?;
            let addr = jstr(srv, "address")?;
            let port = ju16(srv, "port")?;
            let name = remarks.unwrap_or_else(|| format!("{addr}:{port}"));
            let mut n = ServerNode::new(name, ProtocolType::Trojan, addr, port);
            n.password = jstr(srv, "password");
            n
        }
        "shadowsocks" => {
            let srv = settings.get("servers")?.as_array()?.first()?;
            let addr = jstr(srv, "address")?;
            let port = ju16(srv, "port")?;
            let name = remarks.unwrap_or_else(|| format!("{addr}:{port}"));
            let mut n = ServerNode::new(name, ProtocolType::Shadowsocks, addr, port);
            n.method = jstr(srv, "method");
            n.password = jstr(srv, "password");
            n
        }
        "wireguard" => {
            let peer = settings.get("peers")?.as_array()?.first()?;
            let endpoint = jstr(peer, "endpoint")?;
            let (addr, port) = split_host_port(&endpoint).ok()?;
            let name = remarks.unwrap_or_else(|| format!("{addr}:{port}"));
            let mut n = ServerNode::new(name, ProtocolType::Wireguard, addr, port);
            n.wg_private_key = jstr(settings, "secretKey");
            n.wg_peer_public_key = jstr(peer, "publicKey");
            n.wg_preshared_key = jstr(peer, "preSharedKey");
            n.wg_mtu = ju16(settings, "mtu");
            n
        }
        _ => return None,
    };

    let (transport, tls) = parse_xray_stream(proxy_ob.get("streamSettings"));
    node.transport = transport;
    node.tls = tls;

    if let Some(mux) = proxy_ob.get("mux") {
        if mux.get("enabled").and_then(|v| v.as_bool()).unwrap_or(false) {
            node.mux = Some(MuxConfig {
                enabled: true,
                protocol: "h2mux".to_string(),
                max_connections: ju16(mux, "concurrency"),
                min_streams: None,
                padding: false,
            });
        }
    }

    // Preserve raw Xray profile outbounds, balancer, observatory, and primary target tag
    let proxy_tags: Vec<String> = proxy_outbounds
        .iter()
        .filter_map(|ob| jstr(ob, "tag"))
        .collect();

    let raw_balancer = profile
        .get("routing")
        .and_then(|r| r.get("balancers"))
        .cloned();
    let balancer_tags: Vec<String> = raw_balancer
        .as_ref()
        .and_then(|b| b.as_array())
        .map(|arr| arr.iter().filter_map(|item| jstr(item, "tag")).collect())
        .unwrap_or_default();

    let rule_target = profile
        .get("routing")
        .and_then(|r| r.get("rules"))
        .and_then(|r| r.as_array())
        .and_then(|rules| {
            rules.iter().rev().find_map(|rule| {
                if let Some(bt) = jstr(rule, "balancerTag") {
                    if balancer_tags.contains(&bt) {
                        return Some(bt);
                    }
                }
                if let Some(ot) = jstr(rule, "outboundTag") {
                    if proxy_tags.contains(&ot) {
                        return Some(ot);
                    }
                }
                None
            })
        });

    node.primary_outbound_tag = rule_target.or_else(|| proxy_tags.first().cloned());
    node.raw_outbounds = Some(proxy_outbounds);
    node.raw_balancer = raw_balancer;
    node.raw_observatory = profile
        .get("observatory")
        .or_else(|| profile.get("burstObservatory"))
        .cloned();

    Some(node)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_vless_reality_vision() {
        let uri = "vless://550e8400-e29b-41d4-a716-446655440000@1.2.3.4:443?type=tcp&security=reality&pbk=PubKey123&fp=chrome&sni=www.microsoft.com&sid=abcd&flow=xtls-rprx-vision#Germany%20Reality";
        let node = parse_single_uri(uri).expect("should parse vless reality");
        assert_eq!(node.protocol, ProtocolType::Vless);
        assert_eq!(node.name, "Germany Reality");
        assert_eq!(node.address, "1.2.3.4");
        assert_eq!(node.port, 443);
        assert_eq!(node.flow.as_deref(), Some("xtls-rprx-vision"));
        assert_eq!(node.tls.security, TlsSecurity::Reality);
        assert_eq!(node.tls.reality_public_key.as_deref(), Some("PubKey123"));
        assert_eq!(node.tls.reality_short_id.as_deref(), Some("abcd"));
        assert_eq!(node.tls.fingerprint.as_deref(), Some("chrome"));
        assert_eq!(node.tls.server_name.as_deref(), Some("www.microsoft.com"));
    }

    #[test]
    fn test_parse_vmess_ws_tls() {
        let json = r#"{"v":"2","ps":"NL WS","add":"nl.example.com","port":"443","id":"11111111-1111-1111-1111-111111111111","aid":"0","scy":"auto","net":"ws","host":"cdn.example.com","path":"/ws","tls":"tls","sni":"cdn.example.com","fp":"firefox"}"#;
        let uri = format!("vmess://{}", STANDARD.encode(json));
        let node = parse_single_uri(&uri).expect("should parse vmess");
        assert_eq!(node.protocol, ProtocolType::Vmess);
        assert_eq!(node.name, "NL WS");
        assert_eq!(node.transport.r#type, TransportType::Ws);
        assert_eq!(node.transport.path.as_deref(), Some("/ws"));
        assert_eq!(node.transport.host.as_deref(), Some("cdn.example.com"));
        assert_eq!(node.tls.security, TlsSecurity::Tls);
        assert_eq!(node.tls.fingerprint.as_deref(), Some("firefox"));
    }

    #[test]
    fn test_parse_trojan_grpc() {
        let uri = "trojan://secretpass@tr.example.com:8443?type=grpc&serviceName=grpc_svc&sni=tr.example.com&alpn=h2#Trojan%20gRPC";
        let node = parse_single_uri(uri).expect("should parse trojan");
        assert_eq!(node.protocol, ProtocolType::Trojan);
        assert_eq!(node.password.as_deref(), Some("secretpass"));
        assert_eq!(node.transport.r#type, TransportType::Grpc);
        assert_eq!(node.transport.service_name.as_deref(), Some("grpc_svc"));
        assert_eq!(node.tls.alpn.as_deref(), Some(&["h2".to_string()][..]));
    }

    #[test]
    fn test_parse_shadowsocks_sip002_and_legacy() {
        let sip002 = format!(
            "ss://{}@ss.example.com:8388#SS%20SIP002",
            URL_SAFE_NO_PAD.encode("aes-256-gcm:my:pass")
        );
        let n1 = parse_single_uri(&sip002).expect("sip002");
        assert_eq!(n1.method.as_deref(), Some("aes-256-gcm"));
        assert_eq!(n1.password.as_deref(), Some("my:pass"));
        assert_eq!(n1.name, "SS SIP002");

        let legacy = format!(
            "ss://{}#SS%20Legacy",
            STANDARD.encode("chacha20-ietf-poly1305:secret@10.0.0.1:1080")
        );
        let n2 = parse_single_uri(&legacy).expect("legacy ss");
        assert_eq!(n2.method.as_deref(), Some("chacha20-ietf-poly1305"));
        assert_eq!(n2.address, "10.0.0.1");
        assert_eq!(n2.port, 1080);
    }

    #[test]
    fn test_parse_hysteria2_tuic_wireguard() {
        let hy2 = "hy2://pass123@hy.example.com:443?sni=hy.example.com&obfs=salamander&obfs-password=obfspw&upmbps=50&downmbps=200#HY2";
        let n_hy2 = parse_single_uri(hy2).expect("hy2");
        assert_eq!(n_hy2.protocol, ProtocolType::Hysteria2);
        assert_eq!(n_hy2.obfs.as_deref(), Some("salamander"));
        assert_eq!(n_hy2.up_mbps, Some(50));
        assert_eq!(n_hy2.down_mbps, Some(200));

        let tuic = "tuic://550e8400-e29b-41d4-a716-446655440000:pw@tuic.example.com:443?congestion_control=bbr&alpn=h3#TUIC";
        let n_tuic = parse_single_uri(tuic).expect("tuic");
        assert_eq!(n_tuic.protocol, ProtocolType::Tuic);
        assert_eq!(n_tuic.congestion_control.as_deref(), Some("bbr"));

        let wg = "wireguard://privKey=@wg.example.com:51820?address=10.0.0.2/32&publickey=pubKey=&mtu=1420&reserved=1,2,3#WG";
        let n_wg = parse_single_uri(wg).expect("wg");
        assert_eq!(n_wg.protocol, ProtocolType::Wireguard);
        assert_eq!(n_wg.wg_mtu, Some(1420));
        assert_eq!(n_wg.wg_reserved, Some(vec![1, 2, 3]));
    }

    #[test]
    fn test_parse_base64_subscription_and_headers() {
        let list = "vless://550e8400-e29b-41d4-a716-446655440000@1.1.1.1:443#Node1\ninvalid://broken\ntrojan://pw@2.2.2.2:443#Node2";
        let b64 = STANDARD.encode(list);
        let nodes = parse_import_text(&b64).expect("base64 sub");
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].name, "Node1");
        assert_eq!(nodes[1].name, "Node2");

        let ui = parse_subscription_userinfo("upload=1024; download=2048; total=1048576; expire=1800000000")
            .expect("userinfo");
        assert_eq!(ui.upload, 1024);
        assert_eq!(ui.download, 2048);
        assert_eq!(ui.total, 1048576);
        assert_eq!(ui.expire, Some(1800000000));

        let title = parse_profile_title(&format!("base64:{}", STANDARD.encode("Моя Подписка")));
        assert_eq!(title.as_deref(), Some("Моя Подписка"));
    }

    #[test]
    fn test_wrapped_clash_subscription_and_named_xray_outbounds() {
        let clash_yaml = r#"
mixed-port: 7890
socks-port: 7891
proxies:
  - name: Frankfurt
    type: vless
    server: one.example
    port: 443
    uuid: uuid-1
  - name: Tallinn
    type: vless
    server: two.example
    port: 443
    uuid: uuid-2
  - name: Tokyo
    type: vless
    server: three.example
    port: 443
    uuid: uuid-3
"#;
        let wrapped = serde_json::json!({"message": clash_yaml}).to_string();
        let nodes = parse_import_text(&wrapped).expect("wrapped Clash subscription");
        assert_eq!(nodes.len(), 3);
        assert_eq!(nodes[0].name, "Frankfurt");
        assert_eq!(nodes[2].name, "Tokyo");

        let xray = serde_json::json!({
            "outbounds": [
                {"tag":"Germany node","protocol":"vless","settings":{"vnext":[{"address":"de.example","port":443,"users":[{"id":"uuid-de"}]}]}},
                {"tag":"Estonia node","protocol":"vless","settings":{"vnext":[{"address":"ee.example","port":443,"users":[{"id":"uuid-ee"}]}]}}
            ]
        })
        .to_string();
        let nodes = parse_import_text(&xray).expect("separate named Xray outbounds");
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].name, "Germany node");
        assert_eq!(nodes[1].name, "Estonia node");
        assert!(nodes.iter().all(|node| node.raw_outbounds.as_ref().is_some_and(|o| o.len() == 1)));
    }

    #[test]
    fn test_subscription_duplicates_are_skipped_and_errors_redact_input() {
        let uri = "vless://550e8400-e29b-41d4-a716-446655440000@1.2.3.4:443#Node";
        let nodes = parse_import_text(&format!("{uri}\n{uri}")).expect("duplicate URIs");
        assert_eq!(nodes.len(), 1);

        let secret_config = "account-secret-device-limit-token";
        let error = parse_import_text(secret_config).unwrap_err().to_string();
        assert!(!error.contains(secret_config));
    }

    #[test]
    fn test_parse_clash_yaml() {
        let yaml = r#"
proxies:
  - name: "FI Reality"
    type: vless
    server: fi.example.com
    port: 443
    uuid: 550e8400-e29b-41d4-a716-446655440000
    network: tcp
    tls: true
    flow: xtls-rprx-vision
    servername: yahoo.com
    client-fingerprint: chrome
    reality-opts:
      public-key: pub123
      short-id: 01ab
  - name: "US WS"
    type: vmess
    server: us.example.com
    port: 443
    uuid: 11111111-1111-1111-1111-111111111111
    alterId: 0
    cipher: auto
    network: ws
    tls: true
    ws-opts:
      path: /chat
      headers:
        Host: ws.example.com
"#;
        let nodes = parse_import_text(yaml).expect("clash yaml");
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].tls.security, TlsSecurity::Reality);
        assert_eq!(nodes[0].tls.reality_public_key.as_deref(), Some("pub123"));
        assert_eq!(nodes[1].transport.r#type, TransportType::Ws);
        assert_eq!(nodes[1].transport.host.as_deref(), Some("ws.example.com"));
    }

    #[test]
    fn test_filter_placeholder_nodes() {
        let raw = "\
vless://550e8400-e29b-41d4-a716-446655440000@0.0.0.0:1#TG%20Bot
vless://550e8400-e29b-41d4-a716-446655440000@127.0.0.1:443#Localhost%20Info
vless://550e8400-e29b-41d4-a716-446655440000@info.example.com:1#Support
vless://550e8400-e29b-41d4-a716-446655440000@de.example.com:443#Germany%20Real";
        let nodes = parse_import_text(raw).expect("should keep real node");
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].name, "Germany Real");
        assert_eq!(nodes[0].address, "de.example.com");
    }

    #[test]
    fn test_parse_xray_json_array() {
        let json_arr = r#"[
          {
            "remarks": "🇫🇮 Финляндия Reality",
            "outbounds": [
              { "tag": "direct", "protocol": "freedom" },
              {
                "tag": "proxy",
                "protocol": "vless",
                "settings": {
                  "vnext": [{
                    "address": "fi.example.com",
                    "port": 443,
                    "users": [{ "id": "550e8400-e29b-41d4-a716-446655440000", "flow": "xtls-rprx-vision", "encryption": "none" }]
                  }]
                },
                "streamSettings": {
                  "network": "raw",
                  "security": "reality",
                  "realitySettings": {
                    "serverName": "yahoo.com",
                    "fingerprint": "chrome",
                    "publicKey": "pubKeyXray",
                    "shortId": "1a2b"
                  }
                }
              }
            ]
          },
          {
            "remarks": "⚠️ Поддержка",
            "outbounds": [
              {
                "tag": "proxy",
                "protocol": "vless",
                "settings": {
                  "vnext": [{
                    "address": "0.0.0.0",
                    "port": 1,
                    "users": [{ "id": "00000000-0000-0000-0000-000000000000" }]
                  }]
                }
              }
            ]
          },
          {
            "remarks": "🇳🇱 Нидерланды WS",
            "outbounds": [
              {
                "tag": "proxy",
                "protocol": "trojan",
                "settings": {
                  "servers": [{ "address": "nl.example.com", "port": 8443, "password": "pw1" }]
                },
                "streamSettings": {
                  "network": "ws",
                  "security": "tls",
                  "wsSettings": { "path": "/ws", "host": "cdn.example.com" },
                  "tlsSettings": { "serverName": "cdn.example.com", "fingerprint": "firefox" }
                }
              }
            ]
          }
        ]"#;

        let nodes = parse_import_text(json_arr).expect("should parse xray json array");
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].name, "🇫🇮 Финляндия Reality");
        assert_eq!(nodes[0].protocol, ProtocolType::Vless);
        assert_eq!(nodes[0].flow.as_deref(), Some("xtls-rprx-vision"));
        assert_eq!(nodes[0].tls.security, TlsSecurity::Reality);
        assert_eq!(nodes[0].tls.reality_public_key.as_deref(), Some("pubKeyXray"));

        assert_eq!(nodes[1].name, "🇳🇱 Нидерланды WS");
        assert_eq!(nodes[1].protocol, ProtocolType::Trojan);
        assert_eq!(nodes[1].transport.r#type, TransportType::Ws);
        assert_eq!(nodes[1].transport.host.as_deref(), Some("cdn.example.com"));
    }
}
