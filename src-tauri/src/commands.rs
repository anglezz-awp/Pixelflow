use crate::converter::generate_xray_config;
use crate::core_manager::{ping_node, CoreManager};
use crate::models::{
    AppConfig, AppSnapshot, CoreAssetsStatus, CoreState, CoreStatus, ImportResult, IpCheckResult,
    LogEntry, ProcessInfo, ServerNode, SubscriptionGroup, SystemMetrics,
};
use crate::network_win;
use crate::parser::{parse_import_text, parse_profile_title, parse_subscription_userinfo};
use crate::tray;
use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use std::sync::Arc;
use tauri::{AppHandle, Emitter, State};
use tokio::sync::Mutex;

fn sub_log(app: &AppHandle, level: &str, message: impl Into<String>) {
    let ts = chrono::Local::now().format("%H:%M:%S").to_string();
    let _ = app.emit(
        "core-log-line",
        LogEntry {
            timestamp: ts,
            level: level.to_string(),
            message: message.into(),
        },
    );
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PersistedStore {
    pub config: AppConfig,
    pub servers: Vec<ServerNode>,
    pub subscriptions: Vec<SubscriptionGroup>,
}

pub struct AppState {
    pub store_path: PathBuf,
    pub store: Mutex<PersistedStore>,
    pub core: Mutex<CoreManager>,
}

/// Replace one subscription's nodes while keeping IDs for servers that still
/// exist. IDs are referenced by the active config and by the UI, so generating
/// new IDs on every refresh makes a previously selected server unselectable.
pub fn replace_subscription_nodes(
    store: &mut PersistedStore,
    subscription_id: &str,
    group: SubscriptionGroup,
    mut nodes: Vec<ServerNode>,
) {
    let old_nodes: Vec<_> = store
        .servers
        .iter()
        .filter(|node| node.subscription_id.as_deref() == Some(subscription_id))
        .cloned()
        .collect();
    let mut matched_old = vec![false; old_nodes.len()];

    for node in &mut nodes {
        if let Some((index, old)) = old_nodes
            .iter()
            .enumerate()
            .find(|(index, old)| !matched_old[*index] && same_subscription_node(old, node))
        {
            matched_old[index] = true;
            node.id = old.id.clone();
            node.latency_ms = old.latency_ms;
        }
    }

    store
        .servers
        .retain(|node| node.subscription_id.as_deref() != Some(subscription_id));
    store.servers.extend(nodes.iter().cloned());

    if let Some(subscription) = store
        .subscriptions
        .iter_mut()
        .find(|subscription| subscription.id == subscription_id)
    {
        let mut group = group;
        group.node_ids = nodes.iter().map(|node| node.id.clone()).collect();
        *subscription = group;
    }

    if store
        .config
        .active_server_id
        .as_ref()
        .is_some_and(|active_id| !store.servers.iter().any(|node| &node.id == active_id))
    {
        store.config.active_server_id = store.servers.first().map(|node| node.id.clone());
    }
}

fn same_subscription_node(old: &ServerNode, new: &ServerNode) -> bool {
    if let (Some(old_uri), Some(new_uri)) = (&old.raw_uri, &new.raw_uri) {
        return old_uri == new_uri;
    }

    old.name == new.name
        && old.protocol == new.protocol
        && old.address == new.address
        && old.port == new.port
        && old.uuid == new.uuid
        && old.password == new.password
}

#[tauri::command]
pub fn is_portable_mode() -> bool {
    std::env::current_exe()
        .ok()
        .and_then(|path| path.parent().map(|dir| dir.join("portable.mode")))
        .is_some_and(|marker| marker.is_file())
}

impl AppState {
    pub fn new(app_data_dir: PathBuf, resource_dir: Option<PathBuf>) -> Self {
        let _ = std::fs::create_dir_all(&app_data_dir);
        let store_path = app_data_dir.join("state.json");
    let mut store: PersistedStore = std::fs::read_to_string(&store_path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
    if store.config.active_server_id.as_ref().is_some_and(|active_id| {
        !store.servers.iter().any(|server| &server.id == active_id)
    }) {
        store.config.active_server_id = store.servers.first().map(|server| server.id.clone());
    }

        Self {
            store_path,
            store: Mutex::new(store),
            core: Mutex::new(CoreManager::new(app_data_dir, resource_dir)),
        }
    }

    pub async fn persist(&self) -> Result<(), String> {
        let guard = self.store.lock().await;
        let json = serde_json::to_string_pretty(&*guard).map_err(|e| e.to_string())?;
        std::fs::write(&self.store_path, json).map_err(|e| e.to_string())
    }
}

#[tauri::command]
pub async fn get_app_state(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
) -> Result<AppSnapshot, String> {
    let store = state.store.lock().await;
    let mut core = state.core.lock().await;
    let _ = core.check_assets();
    if core.recovered_from_crash {
        core.recovered_from_crash = false;
        sub_log(
            &app,
            "WARN",
            "[Anti-Dead-Net] Обнаружено аварийное завершение прошлой сессии — сетевые настройки и прокси восстановлены.",
        );
    }
    Ok(AppSnapshot {
        elevated_relaunch: network_win::elevation_parent_pid().is_some(),
        config: store.config.clone(),
        servers: store.servers.clone(),
        subscriptions: store.subscriptions.clone(),
        status: core.status.clone(),
    })
}

#[tauri::command]
pub async fn save_config(
    state: State<'_, Arc<AppState>>,
    config: AppConfig,
) -> Result<AppConfig, String> {
    {
        let mut store = state.store.lock().await;
        store.config = config.clone();
    }
    state.persist().await?;
    Ok(config)
}

#[tauri::command]
pub async fn check_core_assets(state: State<'_, Arc<AppState>>) -> Result<CoreAssetsStatus, String> {
    let mut core = state.core.lock().await;
    Ok(core.check_assets())
}

#[tauri::command]
pub async fn download_core_assets(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
    force: bool,
) -> Result<(), String> {
    let mut core = state.core.lock().await;
    core.download_core_assets(&app, force).await
}

#[tauri::command]
pub async fn connect_vpn(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
    server_id: Option<String>,
) -> Result<CoreStatus, String> {
    let (config, mut node, sub_to_refresh) = {
        let mut store = state.store.lock().await;
        if let Some(id) = server_id {
            store.config.active_server_id = Some(id);
        }
        let target_id = store
            .config
            .active_server_id
            .clone()
            .or_else(|| store.servers.first().map(|s| s.id.clone()))
            .ok_or_else(|| "Нет доступных серверов для подключения".to_string())?;

        store.config.active_server_id = Some(target_id.clone());
        let node = store
            .servers
            .iter()
            .find(|s| s.id == target_id)
            .cloned()
            .ok_or_else(|| "Выбранный сервер не найден".to_string())?;

        // Auto-migrate legacy cached subscription nodes lacking raw_outbounds
        let sub_refresh = if node.raw_outbounds.is_none() && node.raw_uri.is_none() {
            node.subscription_id.as_ref().and_then(|sid| {
                store
                    .subscriptions
                    .iter()
                    .find(|s| &s.id == sid)
                    .map(|s| (sid.clone(), s.url.clone(), Some(s.name.clone())))
            })
        } else {
            None
        };

        (store.config.clone(), node, sub_refresh)
    };

    if let Some((sid, sub_url, sub_name)) = sub_to_refresh {
        if let Ok((group, new_nodes)) = fetch_subscription(
            &app,
            &sub_url,
            &sid,
            sub_name,
            &config.subscription_user_agent,
            &config.custom_hwid,
        )
        .await
        {
            let mut store = state.store.lock().await;
            replace_subscription_nodes(&mut store, &sid, group, new_nodes);
            if let Some(matched) = store.servers.iter().find(|server| server.id == node.id) {
                node = matched.clone();
                store.config.active_server_id = Some(node.id.clone());
            }
        }
    }

    state.persist().await?;

    let mut core = state.core.lock().await;
    let status = core.start(&app, &config, &node).await?;
    tray::update_tray_state(&app, status.state, status.proxy_mode);
    Ok(status)
}

#[tauri::command]
pub async fn disconnect_vpn(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
) -> Result<CoreStatus, String> {
    let mut core = state.core.lock().await;
    core.stop(Some(&app)).await;
    let status = core.status.clone();
    tray::update_tray_state(&app, status.state, status.proxy_mode);
    Ok(status)
}

#[tauri::command]
pub async fn get_core_status(state: State<'_, Arc<AppState>>) -> Result<CoreStatus, String> {
    let core = state.core.lock().await;
    Ok(core.status.clone())
}

#[tauri::command]
pub async fn import_from_text(
    state: State<'_, Arc<AppState>>,
    raw: String,
) -> Result<ImportResult, String> {
    let nodes = parse_import_text(&raw).map_err(|e| e.to_string())?;
    {
        let mut store = state.store.lock().await;
        if store.config.active_server_id.is_none() {
            if let Some(first) = nodes.first() {
                store.config.active_server_id = Some(first.id.clone());
            }
        }
        store.servers.extend(nodes.clone());
    }
    state.persist().await?;
    Ok(ImportResult {
        nodes,
        subscription: None,
    })
}

async fn fetch_subscription_once(
    app: &AppHandle,
    url: &str,
    sub_id: &str,
    fallback_name: Option<String>,
    user_agent: &str,
    custom_hwid: &str,
) -> Result<(SubscriptionGroup, Vec<ServerNode>), String> {
    let hwid = if custom_hwid.trim().is_empty() {
        network_win::get_device_hwid()
    } else {
        custom_hwid.trim().to_string()
    };
    let host = url::Url::parse(url)
        .ok()
        .and_then(|parsed| parsed.host_str().map(str::to_string))
        .unwrap_or_else(|| "invalid URL".to_string());
    sub_log(
        app,
        "INFO",
        format!("[Sub] Requesting subscription from {host} with User-Agent: {user_agent}"),
    );

    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(20))
        .build()
        .map_err(|e| e.to_string())?;

    let resp = client
        .get(url)
        .header(reqwest::header::USER_AGENT, user_agent)
        .header("X-HWID", &hwid)
        .header("X-Device-OS", "Windows")
        .header("X-Ver-OS", "11")
        .header("X-Device-Model", "Desktop")
        .send()
        .await
        .map_err(|e| {
            let msg = format!(
                "Ошибка запроса к {host} ({user_agent}): {}",
                e.without_url()
            );
            sub_log(app, "ERROR", format!("[Sub] {msg}"));
            msg
        })?;

    let status = resp.status();
    let content_type = resp
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("unknown");
    let content_length = resp.content_length().unwrap_or_default();
    sub_log(
        app,
        "INFO",
        format!(
            "[Sub] HTTP {status} (UA={user_agent}, content-type={content_type}, bytes={content_length})"
        ),
    );

    if !status.is_success() {
        return Err(format!("HTTP {status} при User-Agent {user_agent}"));
    }

    let user_info = resp
        .headers()
        .get("subscription-userinfo")
        .and_then(|v| v.to_str().ok())
        .and_then(parse_subscription_userinfo);

    let header_title = resp
        .headers()
        .get("profile-title")
        .and_then(|v| v.to_str().ok())
        .and_then(parse_profile_title);

    let body = resp.text().await.map_err(|e| e.to_string())?;
    sub_log(
        app,
        "INFO",
        format!("[Sub] Received response body ({} bytes)", body.len()),
    );

    let mut nodes = parse_import_text(&body).map_err(|e| {
        let msg = format!("UA={user_agent}, HTTP={status}: {e}");
        sub_log(app, "WARN", format!("[Sub] Parse failed: {msg}"));
        msg
    })?;
    for n in &mut nodes {
        n.subscription_id = Some(sub_id.to_string());
    }
    sub_log(
        app,
        "INFO",
        format!("[Sub] Parsed {} valid server nodes (UA={user_agent})", nodes.len()),
    );

    let name = fallback_name
        .filter(|s| !s.trim().is_empty())
        .or(header_title)
        .unwrap_or_else(|| {
            url::Url::parse(url)
                .ok()
                .and_then(|u| u.host_str().map(str::to_string))
                .unwrap_or_else(|| "Подписка".to_string())
        });

    let group = SubscriptionGroup {
        id: sub_id.to_string(),
        name,
        url: url.to_string(),
        updated_at: chrono::Utc::now().timestamp(),
        auto_update_hours: 24,
        user_info,
        node_ids: nodes.iter().map(|n| n.id.clone()).collect(),
    };

    Ok((group, nodes))
}

pub async fn fetch_subscription(
    app: &AppHandle,
    url: &str,
    sub_id: &str,
    fallback_name: Option<String>,
    preferred_ua: &str,
    custom_hwid: &str,
) -> Result<(SubscriptionGroup, Vec<ServerNode>), String> {
    const FALLBACK_UAS: &[&str] = &[
        "INCY/4.0.3",
        "Happ/2.4.1",
        "Karing/1.0.34",
        "v2rayNG/1.9.16",
        "HiddifyNext/2.5.7",
        "FlClash/0.8.80",
        "ClashMetaForAndroid/2.11.5",
        "v2rayN/7.10.5",
    ];

    let mut candidates: Vec<String> = Vec::new();
    let trimmed = preferred_ua.trim();
    if !trimmed.is_empty() {
        candidates.push(trimmed.to_string());
    }
    for ua in FALLBACK_UAS {
        if !candidates.iter().any(|c| c == ua) {
            candidates.push((*ua).to_string());
        }
    }

    let mut last_err = "Не удалось загрузить рабочие серверы из подписки".to_string();
    for ua in candidates {
        match fetch_subscription_once(app, url, sub_id, fallback_name.clone(), &ua, custom_hwid)
            .await
        {
            Ok((group, nodes)) if !nodes.is_empty() => return Ok((group, nodes)),
            Ok(_) => {
                last_err = format!("Сервер вернул 0 рабочих нод для User-Agent {ua}");
            }
            Err(e) => {
                last_err = e;
            }
        }
    }

    Err(last_err)
}

#[tauri::command]
pub async fn import_subscription_url(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
    url: String,
    name: Option<String>,
) -> Result<SubscriptionGroup, String> {
    let sub_id = uuid::Uuid::new_v4().to_string();
    let (user_agent, custom_hwid) = {
        let store = state.store.lock().await;
        (
            store.config.subscription_user_agent.clone(),
            store.config.custom_hwid.clone(),
        )
    };
    let (group, nodes) =
        fetch_subscription(&app, &url, &sub_id, name, &user_agent, &custom_hwid).await?;
    {
        let mut store = state.store.lock().await;
        if store.config.active_server_id.is_none() {
            if let Some(first) = nodes.first() {
                store.config.active_server_id = Some(first.id.clone());
            }
        }
        store.servers.extend(nodes);
        store.subscriptions.push(group.clone());
    }
    state.persist().await?;
    Ok(group)
}

#[tauri::command]
pub async fn update_subscription(
    app: AppHandle,
    state: State<'_, Arc<AppState>>,
    subscription_id: String,
) -> Result<SubscriptionGroup, String> {
    let (url, existing_name, user_agent, custom_hwid) = {
        let store = state.store.lock().await;
        let sub = store
            .subscriptions
            .iter()
            .find(|s| s.id == subscription_id)
            .ok_or_else(|| "Подписка не найдена".to_string())?;
        (
            sub.url.clone(),
            Some(sub.name.clone()),
            store.config.subscription_user_agent.clone(),
            store.config.custom_hwid.clone(),
        )
    };

    let (group, nodes) = fetch_subscription(
        &app,
        &url,
        &subscription_id,
        existing_name,
        &user_agent,
        &custom_hwid,
    )
    .await?;
    {
        let mut store = state.store.lock().await;
        replace_subscription_nodes(&mut store, &subscription_id, group.clone(), nodes);
    }
    state.persist().await?;
    Ok(group)
}

#[tauri::command]
pub async fn delete_subscription(
    state: State<'_, Arc<AppState>>,
    subscription_id: String,
) -> Result<(), String> {
    {
        let mut store = state.store.lock().await;
        store.subscriptions.retain(|s| s.id != subscription_id);
        store
            .servers
            .retain(|s| s.subscription_id.as_deref() != Some(&subscription_id));
        if let Some(active) = &store.config.active_server_id {
            if !store.servers.iter().any(|s| &s.id == active) {
                store.config.active_server_id = store.servers.first().map(|s| s.id.clone());
            }
        }
    }
    state.persist().await
}

#[tauri::command]
pub async fn delete_server(
    state: State<'_, Arc<AppState>>,
    server_id: String,
) -> Result<(), String> {
    {
        let mut store = state.store.lock().await;
        store.servers.retain(|s| s.id != server_id);
        for sub in &mut store.subscriptions {
            sub.node_ids.retain(|id| id != &server_id);
        }
        if store.config.active_server_id.as_deref() == Some(&server_id) {
            store.config.active_server_id = store.servers.first().map(|s| s.id.clone());
        }
    }
    state.persist().await
}

fn decode_qr_from_luma(img: &image::GrayImage) -> Vec<String> {
    let (w, h) = img.dimensions();
    let mut prepared = rqrr::PreparedImage::prepare_from_greyscale(w as usize, h as usize, |x, y| {
        img.get_pixel(x as u32, y as u32).0[0]
    });
    let grids = prepared.detect_grids();
    let mut texts = Vec::new();
    for grid in grids {
        if let Ok((_meta, content)) = grid.decode() {
            if !content.trim().is_empty() {
                texts.push(content);
            }
        }
    }
    texts
}

#[tauri::command]
pub async fn import_qr_from_file(
    state: State<'_, Arc<AppState>>,
    file_path: String,
) -> Result<ImportResult, String> {
    let dyn_img = image::open(&file_path).map_err(|e| format!("Ошибка открытия изображения: {e}"))?;
    let luma = dyn_img.to_luma8();
    let contents = decode_qr_from_luma(&luma);
    if contents.is_empty() {
        return Err("QR-код на изображении не найден".to_string());
    }
    import_from_text(state, contents.join("\n")).await
}

#[tauri::command]
pub async fn import_qr_from_screen(
    state: State<'_, Arc<AppState>>,
) -> Result<ImportResult, String> {
    let screens = screenshots::Screen::all().map_err(|e| format!("Ошибка захвата экрана: {e}"))?;
    let mut all_texts = Vec::new();

    for screen in screens {
        if let Ok(capture) = screen.capture() {
            let w = capture.width();
            let h = capture.height();
            let rgba = capture.into_raw();
            if let Some(img_buf) = image::RgbaImage::from_raw(w, h, rgba) {
                let luma = image::DynamicImage::ImageRgba8(img_buf).to_luma8();
                all_texts.extend(decode_qr_from_luma(&luma));
            }
        }
    }

    if all_texts.is_empty() {
        return Err("QR-коды на экране не обнаружены".to_string());
    }
    import_from_text(state, all_texts.join("\n")).await
}

#[tauri::command]
pub async fn ping_server(
    state: State<'_, Arc<AppState>>,
    server_id: String,
) -> Result<u32, String> {
    let node = {
        let store = state.store.lock().await;
        store
            .servers
            .iter()
            .find(|s| s.id == server_id)
            .cloned()
            .ok_or_else(|| "Сервер не найден".to_string())?
    };

    let ms = ping_node(&node)
        .await
        .ok_or_else(|| "Таймаут подключения".to_string())?;

    {
        let mut store = state.store.lock().await;
        if let Some(s) = store.servers.iter_mut().find(|s| s.id == server_id) {
            s.latency_ms = Some(ms);
        }
    }
    let _ = state.persist().await;
    Ok(ms)
}

#[tauri::command]
pub async fn ping_all_servers(
    state: State<'_, Arc<AppState>>,
    subscription_id: Option<String>,
) -> Result<Vec<(String, Option<u32>)>, String> {
    let targets: Vec<ServerNode> = {
        let store = state.store.lock().await;
        store
            .servers
            .iter()
            .filter(|s| {
                subscription_id
                    .as_deref()
                    .map(|id| s.subscription_id.as_deref() == Some(id))
                    .unwrap_or(true)
            })
            .cloned()
            .collect()
    };

    let mut handles = Vec::with_capacity(targets.len());
    for node in targets {
        handles.push(tokio::spawn(async move {
            let ms = ping_node(&node).await;
            (node.id, ms)
        }));
    }

    let mut results = Vec::new();
    for h in handles {
        if let Ok(pair) = h.await {
            results.push(pair);
        }
    }

    {
        let mut store = state.store.lock().await;
        for (id, ms) in &results {
            if let Some(s) = store.servers.iter_mut().find(|s| &s.id == id) {
                s.latency_ms = *ms;
            }
        }
    }
    let _ = state.persist().await;
    Ok(results)
}

#[tauri::command]
pub async fn list_running_processes() -> Result<Vec<ProcessInfo>, String> {
    Ok(network_win::list_running_processes())
}

#[tauri::command]
pub async fn get_windows_accent_color() -> Result<String, String> {
    Ok(network_win::get_windows_accent_color())
}

#[tauri::command]
pub async fn is_elevated() -> Result<bool, String> {
    Ok(network_win::is_elevated())
}

#[tauri::command]
pub async fn relaunch_as_admin(app: AppHandle, state: State<'_, Arc<AppState>>) -> Result<(), String> {
    network_win::relaunch_as_admin()?;
    {
        let mut core = state.core.lock().await;
        core.force_cleanup_sync();
    }
    app.exit(0);
    Ok(())
}

#[tauri::command]
pub async fn export_xray_config(state: State<'_, Arc<AppState>>) -> Result<String, String> {
    let store = state.store.lock().await;
    let core = state.core.lock().await;
    let target_id = store
        .config
        .active_server_id
        .as_deref()
        .or_else(|| store.servers.first().map(|s| s.id.as_str()))
        .ok_or_else(|| "Нет активного сервера для генерации конфига".to_string())?;
    let node = store
        .servers
        .iter()
        .find(|s| s.id == target_id)
        .ok_or_else(|| "Активный сервер не найден".to_string())?;

    let val = generate_xray_config(&store.config, node, &core.assets_dir)
        .map_err(|e| e.to_string())?;
    serde_json::to_string_pretty(&val).map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn get_system_metrics() -> Result<SystemMetrics, String> {
    Ok(network_win::get_system_metrics())
}

#[tauri::command]
pub async fn get_system_hwid() -> Result<String, String> {
    Ok(network_win::get_device_hwid())
}

#[tauri::command]
pub async fn check_external_ip(state: State<'_, Arc<AppState>>) -> Result<IpCheckResult, String> {
    let (is_connected, http_port) = {
        let store = state.store.lock().await;
        let core = state.core.lock().await;
        (core.status.state == CoreState::Connected, store.config.http_port)
    };

    let mut builder = reqwest::Client::builder()
        .user_agent(concat!("Pixelflow/", env!("CARGO_PKG_VERSION")))
        .timeout(std::time::Duration::from_secs(8))
        .pool_max_idle_per_host(0);

    if is_connected {
        let proxy_url = format!("http://127.0.0.1:{http_port}");
        let proxy = reqwest::Proxy::all(&proxy_url)
            .map_err(|e| format!("Не удалось настроить локальный прокси проверки IP: {e}"))?;
        builder = builder.proxy(proxy);
    }

    let client = builder.build().map_err(|e| e.to_string())?;
    let endpoints = [
        ("https://ipwho.is/", true),
        ("https://ipapi.co/json/", true),
        ("https://api.ipify.org", false),
    ];
    let cache_buster = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let mut last_error = "Сервисы проверки не вернули внешний IP".to_string();

    for (endpoint, json_response) in endpoints {
        let separator = if endpoint.contains('?') { '&' } else { '?' };
        let url = format!("{endpoint}{separator}_pixelflow={cache_buster}");
        let response = client
            .get(url)
            .header(reqwest::header::CACHE_CONTROL, "no-cache, no-store")
            .header(reqwest::header::PRAGMA, "no-cache")
            .header(reqwest::header::CONNECTION, "close")
            .send()
            .await;
        let response = match response {
            Ok(response) if response.status().is_success() => response,
            Ok(response) => {
                last_error = format!("HTTP {} от сервиса проверки IP", response.status());
                continue;
            }
            Err(error) => {
                last_error = format!("Сервис проверки IP недоступен: {}", error.without_url());
                continue;
            }
        };

        let body = match response.text().await {
            Ok(body) => body,
            Err(error) => {
                last_error = format!("Не удалось прочитать ответ сервиса IP: {}", error.without_url());
                continue;
            }
        };
        let value = if json_response {
            match serde_json::from_str::<serde_json::Value>(&body) {
                Ok(value) => Some(value),
                Err(_) => {
                    last_error = "Сервис проверки IP вернул некорректный JSON".to_string();
                    continue;
                }
            }
        } else {
            None
        };
        let ip = value
            .as_ref()
            .and_then(|v| v.get("ip"))
            .and_then(|v| v.as_str())
            .or_else(|| if json_response { None } else { Some(body.trim()) })
            .filter(|ip| !ip.is_empty() && *ip != "null");
        let Some(ip) = ip else {
            last_error = "Сервис проверки IP не вернул адрес".to_string();
            continue;
        };

        let country = value
            .as_ref()
            .and_then(|v| v.get("country").or_else(|| v.get("country_name")))
            .and_then(|v| v.as_str())
            .unwrap_or("Unknown")
            .to_string();
        let country_code = value
            .as_ref()
            .and_then(|v| v.get("country_code"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        return Ok(IpCheckResult {
            ip: ip.to_string(),
            country,
            country_code,
        });
    }

    Err(last_error)
}
