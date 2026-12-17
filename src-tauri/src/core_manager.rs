use crate::converter::generate_xray_config_with_iface;
use crate::models::{
    AppConfig, CoreAssetsStatus, CoreDownloadProgress, CoreState, CoreStatus, LogEntry, ProxyMode,
    ServerNode, TrafficStats,
};
use crate::network_win;
use crate::routing::{geo_dat_exists, GEOIP_DAT_URL, GEOSITE_DAT_URL};
use futures_util::StreamExt;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter};
use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::{Child, Command};
use tokio::task::JoinHandle;

#[cfg(windows)]
const CREATE_NO_WINDOW: u32 = 0x08000000;

pub struct CoreManager {
    pub app_data_dir: PathBuf,
    pub assets_dir: PathBuf,
    pub resource_dir: Option<PathBuf>,
    xray_child: Option<Child>,
    tun_child: Option<Child>,
    tun_bypass_ips: Vec<String>,
    bg_tasks: Vec<JoinHandle<()>>,
    pub status: CoreStatus,
    pub recovered_from_crash: bool,
    http: reqwest::Client,
}

pub const SESSION_LOCK_FILE: &str = "active_session.lock";

impl CoreManager {
    pub fn new(app_data_dir: PathBuf, resource_dir: Option<PathBuf>) -> Self {
        let assets_dir = app_data_dir.join("assets");
        let _ = std::fs::create_dir_all(&assets_dir);

        let lock_path = app_data_dir.join(SESSION_LOCK_FILE);
        let recovered_from_crash = if lock_path.exists() {
            network_win::recover_orphaned_proxy_backup(&app_data_dir);
            network_win::cleanup_tun_routes(&[]);
            let _ = std::fs::remove_file(&lock_path);
            true
        } else {
            network_win::recover_orphaned_proxy_backup(&app_data_dir);
            false
        };

        let manager = Self {
            app_data_dir: app_data_dir.clone(),
            assets_dir: assets_dir.clone(),
            resource_dir,
            xray_child: None,
            tun_child: None,
            tun_bypass_ips: Vec::new(),
            bg_tasks: Vec::new(),
            status: CoreStatus {
                state: CoreState::Disconnected,
                active_server_id: None,
                proxy_mode: ProxyMode::SystemProxy,
                core_version: None,
                is_elevated: network_win::is_elevated(),
                started_at: None,
                last_error: None,
            },
            recovered_from_crash,
            http: reqwest::Client::builder()
                .user_agent(concat!("Pixelflow/", env!("CARGO_PKG_VERSION")))
                .timeout(Duration::from_secs(60))
                .build()
                .unwrap_or_default(),
        };

        // Seed bundled geoip.dat, geosite.dat, and wintun.dll into app_data_dir on first launch
        manager.seed_bundled_resources();
        manager
    }

    fn seed_bundled_resources(&self) {
        for name in ["geoip.dat", "geosite.dat", "wintun.dll"] {
            let dest = self.assets_dir.join(name);
            if !dest.is_file() {
                if let Some(src) = self.find_bundled_resource(name) {
                    let _ = std::fs::copy(src, dest);
                }
            }
        }
    }

    fn find_bundled_resource(&self, filename: &str) -> Option<PathBuf> {
        let mut candidates = Vec::new();
        if let Some(res) = &self.resource_dir {
            candidates.push(res.join("resources").join(filename));
            candidates.push(res.join(filename));
        }
        if let Ok(exe) = std::env::current_exe() {
            if let Some(dir) = exe.parent() {
                candidates.push(dir.join("resources").join(filename));
                candidates.push(dir.join(filename));
                // Dev mode: target/debug -> src-tauri/resources
                candidates.push(dir.join("..").join("..").join("resources").join(filename));
            }
        }
        candidates.into_iter().find(|p| p.is_file())
    }

    pub fn resolve_sidecar(&self, base_name: &str) -> Option<PathBuf> {
        let mut candidates = Vec::new();
        if let Ok(exe) = std::env::current_exe() {
            if let Some(dir) = exe.parent() {
                candidates.push(dir.join(format!("{base_name}.exe")));
                candidates.push(dir.join(format!("{base_name}-x86_64-pc-windows-msvc.exe")));
                candidates.push(
                    dir.join("..")
                        .join("..")
                        .join("binaries")
                        .join(format!("{base_name}-x86_64-pc-windows-msvc.exe")),
                );
            }
        }
        candidates.into_iter().find(|p| p.is_file())
    }

    pub fn check_assets(&mut self) -> CoreAssetsStatus {
        self.seed_bundled_resources();
        let xray_path = self.resolve_sidecar("xray");
        let xray_installed = xray_path.is_some();
        let xray_version = xray_path.as_deref().and_then(read_xray_version);
        self.status.core_version = xray_version.clone();

        CoreAssetsStatus {
            xray_installed,
            xray_version,
            tun2socks_installed: self.resolve_sidecar("tun2socks").is_some(),
            wintun_installed: self.assets_dir.join("wintun.dll").is_file(),
            geo_dat_installed: geo_dat_exists(&self.assets_dir),
        }
    }

    /// Optional user-triggered update for geoip.dat and geosite.dat.
    pub async fn download_core_assets(&mut self, app: &AppHandle, _force: bool) -> Result<(), String> {
        for (name, url) in [("geoip.dat", GEOIP_DAT_URL), ("geosite.dat", GEOSITE_DAT_URL)] {
            let bytes = self.download_bytes_with_progress(app, name, url).await?;
            std::fs::write(self.assets_dir.join(name), &bytes)
                .map_err(|e| format!("Failed to write {name}: {e}"))?;
            emit_progress(app, name, bytes.len() as u64, Some(bytes.len() as u64), 100.0, "done");
        }
        let _ = self.check_assets();
        Ok(())
    }

    async fn download_bytes_with_progress(
        &self,
        app: &AppHandle,
        component: &str,
        url: &str,
    ) -> Result<Vec<u8>, String> {
        let resp = self
            .http
            .get(url)
            .send()
            .await
            .map_err(|e| format!("Download {component} failed: {e}"))?;
        if !resp.status().is_success() {
            return Err(format!("Download {component} HTTP {}", resp.status()));
        }

        let total = resp.content_length();
        let mut stream = resp.bytes_stream();
        let mut buf = Vec::new();
        let mut last_emit = Instant::now();

        while let Some(chunk) = stream.next().await {
            let bytes = chunk.map_err(|e| format!("Stream error for {component}: {e}"))?;
            buf.extend_from_slice(&bytes);

            if last_emit.elapsed() >= Duration::from_millis(120) {
                let pct = total
                    .map(|t| if t > 0 { (buf.len() as f32 / t as f32) * 100.0 } else { 0.0 })
                    .unwrap_or(0.0);
                emit_progress(app, component, buf.len() as u64, total, pct, "downloading");
                last_emit = Instant::now();
            }
        }

        emit_progress(app, component, buf.len() as u64, total, 100.0, "downloading");
        Ok(buf)
    }

    pub async fn start(
        &mut self,
        app: &AppHandle,
        config: &AppConfig,
        node: &ServerNode,
    ) -> Result<CoreStatus, String> {
        // Hard-clean any zombie xray/tun2socks processes and wait for ports to be released
        self.force_kill_core_processes().await;
        wait_for_ports_free(&[config.mixed_port, config.http_port, config.clash_api_port]).await;

        self.seed_bundled_resources();
        let xray_path = self
            .resolve_sidecar("xray")
            .ok_or_else(|| "Встроенный бинарник xray.exe не найден".to_string())?;

        if config.proxy_mode == ProxyMode::Tun && !network_win::is_elevated() {
            return Err("ELEVATION_REQUIRED".to_string());
        }

        self.set_status(
            app,
            CoreState::Connecting,
            Some(node.id.clone()),
            config.proxy_mode,
            None,
        );

        let phys_route = if config.proxy_mode == ProxyMode::Tun {
            let info = network_win::get_physical_default_route()
                .ok_or_else(|| "Не найден физический шлюз по умолчанию для TUN".to_string())?;
            emit_log(
                app,
                "INFO",
                format!(
                    "[TUN] Физический интерфейс: #{} ({}), шлюз {}",
                    info.interface_index, info.interface_alias, info.gateway
                ),
            );
            Some(info)
        } else {
            None
        };

        let xray_json = generate_xray_config_with_iface(
            config,
            node,
            &self.assets_dir,
            phys_route.as_ref().map(|p| p.interface_alias.as_str()),
        )
        .map_err(|e| e.to_string())?;
        let config_path = self.app_data_dir.join("config.json");
        let pretty = serde_json::to_string_pretty(&xray_json).map_err(|e| e.to_string())?;
        std::fs::write(&config_path, pretty).map_err(|e| e.to_string())?;

        // Validate config with `xray run -test -c config.json`
        let check_out = new_hidden_tokio_cmd(&xray_path)
            .env("XRAY_LOCATION_ASSET", &self.assets_dir)
            .arg("run")
            .arg("-test")
            .arg("-c")
            .arg(&config_path)
            .output()
            .await
            .map_err(|e| format!("Failed to run xray test: {e}"))?;

        if !check_out.status.success() {
            let err_msg = format!(
                "{}{}",
                String::from_utf8_lossy(&check_out.stdout),
                String::from_utf8_lossy(&check_out.stderr)
            );
            self.set_status(app, CoreState::Error, None, config.proxy_mode, Some(err_msg.clone()));
            return Err(format!("Ошибка конфигурации Xray: {err_msg}"));
        }

        let mut cmd = new_hidden_tokio_cmd(&xray_path);
        cmd.env("XRAY_LOCATION_ASSET", &self.assets_dir)
            .arg("run")
            .arg("-c")
            .arg(&config_path)
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);

        let mut child = cmd.spawn().map_err(|e| {
            let msg = format!("Не удалось запустить xray.exe: {e}");
            self.set_status(app, CoreState::Error, None, config.proxy_mode, Some(msg.clone()));
            msg
        })?;
        network_win::track_xray_process(Some(&xray_path), child.id());

        let recent_xray_logs = std::sync::Arc::new(tokio::sync::Mutex::new(Vec::<String>::new()));

        if let Some(stdout) = child.stdout.take() {
            let app_c = app.clone();
            let logs_c = recent_xray_logs.clone();
            self.bg_tasks.push(tokio::spawn(async move {
                let mut lines = BufReader::new(stdout).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    let lvl = if line.contains("[Error]") {
                        "ERROR"
                    } else if line.contains("[Warning]") {
                        "WARN"
                    } else {
                        "INFO"
                    };
                    emit_log(&app_c, lvl, line.clone());
                    let mut g = logs_c.lock().await;
                    if g.len() < 20 {
                        g.push(line);
                    }
                }
            }));
        }

        if let Some(stderr) = child.stderr.take() {
            let app_c = app.clone();
            let logs_c = recent_xray_logs.clone();
            self.bg_tasks.push(tokio::spawn(async move {
                let mut lines = BufReader::new(stderr).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    emit_log(&app_c, "WARN", line.clone());
                    let mut g = logs_c.lock().await;
                    if g.len() < 20 {
                        g.push(line);
                    }
                }
            }));
        }

        // Wait 350ms and verify xray.exe did not crash on startup (e.g. port bind conflict)
        tokio::time::sleep(Duration::from_millis(350)).await;
        if let Ok(Some(exit_status)) = child.try_wait() {
            tokio::time::sleep(Duration::from_millis(60)).await;
            let err_lines = recent_xray_logs.lock().await.join(" | ");
            let msg = format!(
                "xray.exe завершился сразу после запуска ({exit_status}): {}",
                if err_lines.is_empty() {
                    "нет вывода".to_string()
                } else {
                    err_lines
                }
            );
            self.force_kill_core_processes().await;
            self.set_status(app, CoreState::Error, None, config.proxy_mode, Some(msg.clone()));
            return Err(msg);
        }

        self.xray_child = Some(child);
        let _ = std::fs::write(self.app_data_dir.join(SESSION_LOCK_FILE), "1");

        match config.proxy_mode {
            ProxyMode::SystemProxy => {
                if let Err(e) =
                    network_win::enable_system_proxy(&self.app_data_dir, config.http_port)
                {
                    self.stop(Some(app)).await;
                    return Err(e);
                }
            }
            ProxyMode::Tun => {
                let phys = phys_route.expect("phys_route verified for Tun mode");
                if let Err(e) = self.start_tun2socks(app, config, &xray_json, &phys).await {
                    self.stop(Some(app)).await;
                    return Err(e);
                }
            }
        }

        self.spawn_xray_stats_poller(app, xray_path, config.clash_api_port);

        self.status.started_at = Some(chrono::Utc::now().timestamp());
        self.set_status(
            app,
            CoreState::Connected,
            Some(node.id.clone()),
            config.proxy_mode,
            None,
        );

        Ok(self.status.clone())
    }

    async fn start_tun2socks(
        &mut self,
        app: &AppHandle,
        config: &AppConfig,
        xray_json: &serde_json::Value,
        phys: &network_win::PhysicalRouteInfo,
    ) -> Result<(), String> {
        let t2s_path = self
            .resolve_sidecar("tun2socks")
            .ok_or_else(|| "Встроенный бинарник tun2socks.exe не найден".to_string())?;

        let t2s_dir = t2s_path
            .parent()
            .unwrap_or(&self.assets_dir)
            .to_path_buf();

        // Windows DLL loader looks for wintun.dll next to tun2socks.exe
        let wintun_next_to_exe = t2s_dir.join("wintun.dll");
        if !wintun_next_to_exe.is_file() {
            let src = self.assets_dir.join("wintun.dll");
            if src.is_file() {
                let _ = std::fs::copy(&src, &wintun_next_to_exe);
            } else {
                return Err("Файл wintun.dll не найден для TUN-режима".to_string());
            }
        }

        // 1. Extract ALL server addresses/hosts from ALL proxy outbounds (including bridge-vk, vx1, etc.)
        let mut bypass_hosts = Vec::new();
        let mut push_host = |h: &str| {
            let trimmed = h.trim();
            if !trimmed.is_empty() && !bypass_hosts.iter().any(|x| x == trimmed) {
                bypass_hosts.push(trimmed.to_string());
            }
        };

        if let Some(outbounds) = xray_json.get("outbounds").and_then(|v| v.as_array()) {
            for ob in outbounds {
                let tag = ob.get("tag").and_then(|t| t.as_str()).unwrap_or("");
                if matches!(tag, "direct" | "block" | "dns-out" | "api") {
                    continue;
                }
                if let Some(settings) = ob.get("settings") {
                    if let Some(vnext) = settings.get("vnext").and_then(|v| v.as_array()) {
                        for item in vnext {
                            if let Some(addr) = item.get("address").and_then(|a| a.as_str()) {
                                push_host(addr);
                            }
                        }
                    }
                    if let Some(srvs) = settings.get("servers").and_then(|v| v.as_array()) {
                        for item in srvs {
                            if let Some(addr) = item.get("address").and_then(|a| a.as_str()) {
                                push_host(addr);
                            }
                        }
                    }
                    if let Some(peers) = settings.get("peers").and_then(|v| v.as_array()) {
                        for item in peers {
                            if let Some(ep) = item.get("endpoint").and_then(|a| a.as_str()) {
                                if let Some((host, _)) = ep.rsplit_once(':') {
                                    push_host(host);
                                }
                            }
                        }
                    }
                }
                if let Some(stream) = ob.get("streamSettings") {
                    for key in ["xhttpSettings", "wsSettings", "httpupgradeSettings"] {
                        if let Some(host) = stream
                            .get(key)
                            .and_then(|s| s.get("host"))
                            .and_then(|h| h.as_str())
                        {
                            push_host(host);
                        }
                    }
                }
            }
        }

        // 2. Resolve ALL A-records BEFORE TUN catch-all routes exist
        let mut bypass_entries: Vec<(String, String)> = Vec::new();
        let mut bypass_ips: Vec<String> = Vec::new();
        for host in bypass_hosts {
            for ip in network_win::resolve_ipv4_addrs(&host) {
                if !bypass_ips.contains(&ip) {
                    bypass_ips.push(ip.clone());
                    bypass_entries.push((host.clone(), ip));
                }
            }
        }
        self.tun_bypass_ips = bypass_ips;

        let before_ifaces = network_win::list_network_interfaces();
        let mut cmd = new_hidden_tokio_cmd(&t2s_path);
        cmd.current_dir(&t2s_dir)
            .arg("--device")
            .arg("tun://Pixelflow")
            .arg("--proxy")
            .arg(format!("socks5://127.0.0.1:{}", config.mixed_port))
            .arg("--mtu")
            .arg(config.tun_mtu.to_string())
            .arg("--loglevel")
            .arg("info")
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Не удалось запустить tun2socks: {e}"))?;

        network_win::track_tun2socks_process(Some(&t2s_path), child.id());

        let recent_logs = std::sync::Arc::new(tokio::sync::Mutex::new(Vec::<String>::new()));

        if let Some(stdout) = child.stdout.take() {
            let app_c = app.clone();
            let logs_c = recent_logs.clone();
            self.bg_tasks.push(tokio::spawn(async move {
                let mut lines = BufReader::new(stdout).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    emit_log(&app_c, "INFO", format!("[TUN] {line}"));
                    let mut g = logs_c.lock().await;
                    if g.len() < 20 {
                        g.push(line);
                    }
                }
            }));
        }

        if let Some(stderr) = child.stderr.take() {
            let app_c = app.clone();
            let logs_c = recent_logs.clone();
            self.bg_tasks.push(tokio::spawn(async move {
                let mut lines = BufReader::new(stderr).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    emit_log(&app_c, "WARN", format!("[TUN] {line}"));
                    let mut g = logs_c.lock().await;
                    if g.len() < 20 {
                        g.push(line);
                    }
                }
            }));
        }

        // Poll up to 5s for the new TUN interface or early tun2socks exit
        let mut detected: Option<(u32, String)> = None;
        for _ in 0..20 {
            if let Ok(Some(exit_status)) = child.try_wait() {
                network_win::track_tun2socks_process(None, None);
                tokio::time::sleep(Duration::from_millis(80)).await;
                let logs = recent_logs.lock().await.join(" | ");
                return Err(format!(
                    "tun2socks завершился с кодом {exit_status}: {}",
                    if logs.is_empty() { "нет вывода".to_string() } else { logs }
                ));
            }
            if let Some(found) = network_win::detect_tun_interface(&before_ifaces) {
                detected = Some(found);
                break;
            }
            tokio::time::sleep(Duration::from_millis(250)).await;
        }

        self.tun_child = Some(child);

        let (iface_idx, iface_name) = detected.ok_or_else(|| {
            "TUN-адаптер (Wintun) не появился в течение 5 секунд".to_string()
        })?;
        emit_log(
            app,
            "INFO",
            format!("[TUN] Обнаружен адаптер #{iface_idx} ({iface_name})"),
        );

        let route_logs = network_win::setup_tun_routes(iface_idx, &bypass_entries, phys)?;
        for msg in route_logs {
            emit_log(app, "INFO", msg);
        }

        Ok(())
    }

    /// Kills saved Child handles + any orphaned xray/tun2socks processes and cleans up network state.
    pub async fn force_kill_core_processes(&mut self) {
        for h in self.bg_tasks.drain(..) {
            h.abort();
        }

        // Kill tun2socks FIRST so Wintun driver removes the virtual adapter cleanly
        if let Some(mut tun) = self.tun_child.take() {
            let _ = tun.kill().await;
            let _ = tun.wait().await;
        }
        network_win::track_tun2socks_process(None, None);
        if let Some(mut xray) = self.xray_child.take() {
            let _ = xray.kill().await;
            let _ = xray.wait().await;
        }
        network_win::track_xray_process(None, None);

        taskkill_core_binaries_async().await;

        network_win::cleanup_tun_routes(&self.tun_bypass_ips);
        self.tun_bypass_ips.clear();
        let _ = network_win::disable_system_proxy(&self.app_data_dir);
        let _ = std::fs::remove_file(self.app_data_dir.join(SESSION_LOCK_FILE));
    }

    pub async fn stop(&mut self, app: Option<&AppHandle>) {
        if let Some(a) = app {
            self.set_status(
                a,
                CoreState::Disconnecting,
                self.status.active_server_id.clone(),
                self.status.proxy_mode,
                None,
            );
        }

        self.force_kill_core_processes().await;
        self.status.started_at = None;

        if let Some(a) = app {
            self.set_status(a, CoreState::Disconnected, None, self.status.proxy_mode, None);
            let _ = a.emit("core-traffic-stats", TrafficStats::default());
        } else {
            self.status.state = CoreState::Disconnected;
            self.status.active_server_id = None;
        }
    }

    pub fn force_cleanup_sync(&mut self) {
        for h in self.bg_tasks.drain(..) {
            h.abort();
        }
        if let Some(mut tun) = self.tun_child.take() {
            let _ = tun.start_kill();
        }
        network_win::track_tun2socks_process(None, None);
        if let Some(mut xray) = self.xray_child.take() {
            let _ = xray.start_kill();
        }
        network_win::track_xray_process(None, None);
        taskkill_core_binaries_sync();
        network_win::cleanup_tun_routes(&self.tun_bypass_ips);
        self.tun_bypass_ips.clear();
        let _ = network_win::disable_system_proxy(&self.app_data_dir);
        let _ = std::fs::remove_file(self.app_data_dir.join(SESSION_LOCK_FILE));
    }

    fn set_status(
        &mut self,
        app: &AppHandle,
        state: CoreState,
        server_id: Option<String>,
        proxy_mode: ProxyMode,
        error: Option<String>,
    ) {
        self.status.state = state;
        self.status.active_server_id = server_id;
        self.status.proxy_mode = proxy_mode;
        self.status.last_error = error;
        self.status.is_elevated = network_win::is_elevated();
        let _ = app.emit("core-status-changed", self.status.clone());
    }

    fn spawn_xray_stats_poller(&mut self, app: &AppHandle, xray_path: PathBuf, api_port: u16) {
        let app_t = app.clone();
        self.bg_tasks.push(tokio::spawn(async move {
            let mut total_up = 0u64;
            let mut total_down = 0u64;
            let server_arg = format!("--server=127.0.0.1:{api_port}");
            let mut interval = tokio::time::interval(Duration::from_secs(1));

            loop {
                interval.tick().await;
                let out = new_hidden_tokio_cmd(&xray_path)
                    .args(["api", "statsquery", &server_arg, "-reset"])
                    .output()
                    .await;

                if let Ok(res) = out {
                    if res.status.success() {
                        let txt = String::from_utf8_lossy(&res.stdout);
                        if let Ok(v) = serde_json::from_str::<serde_json::Value>(&txt) {
                            let mut up = 0u64;
                            let mut down = 0u64;
                            if let Some(arr) = v.get("stat").and_then(|s| s.as_array()) {
                                for item in arr {
                                    let name = item.get("name").and_then(|n| n.as_str()).unwrap_or("");
                                    let val = item.get("value").and_then(|n| n.as_u64()).unwrap_or(0);
                                    match name {
                                        "inbound>>>socks-in>>>traffic>>>uplink"
                                        | "inbound>>>http-in>>>traffic>>>uplink" => {
                                            up += val;
                                        }
                                        "inbound>>>socks-in>>>traffic>>>downlink"
                                        | "inbound>>>http-in>>>traffic>>>downlink" => {
                                            down += val;
                                        }
                                        _ => {}
                                    }
                                }
                            }
                            total_up += up;
                            total_down += down;
                            let _ = app_t.emit(
                                "core-traffic-stats",
                                TrafficStats {
                                    up_bytes_per_sec: up,
                                    down_bytes_per_sec: down,
                                    total_up_bytes: total_up,
                                    total_down_bytes: total_down,
                                },
                            );
                        }
                    }
                }
            }
        }));
    }
}

pub async fn ping_node(node: &ServerNode) -> Option<u32> {
    let addr = format!("{}:{}", node.address, node.port);
    let start = Instant::now();
    match tokio::time::timeout(Duration::from_secs(3), tokio::net::TcpStream::connect(&addr)).await
    {
        Ok(Ok(_)) => Some(start.elapsed().as_millis().max(1) as u32),
        _ => None,
    }
}

const CORE_PROCESS_NAMES: &[&str] = &[
    "tun2socks-x86_64-pc-windows-msvc.exe",
    "tun2socks.exe",
    "xray-x86_64-pc-windows-msvc.exe",
    "xray.exe",
];

async fn taskkill_core_binaries_async() {
    #[cfg(windows)]
    {
        for img in CORE_PROCESS_NAMES {
            let _ = new_hidden_tokio_cmd(Path::new("taskkill"))
                .args(["/F", "/IM", img, "/T"])
                .output()
                .await;
        }
    }
}

fn taskkill_core_binaries_sync() {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        for img in CORE_PROCESS_NAMES {
            let _ = std::process::Command::new("taskkill")
                .args(["/F", "/IM", img, "/T"])
                .creation_flags(CREATE_NO_WINDOW)
                .output();
        }
    }
}

async fn wait_for_ports_free(ports: &[u16]) {
    for _ in 0..15 {
        let all_free = ports
            .iter()
            .all(|p| std::net::TcpListener::bind(("127.0.0.1", *p)).is_ok());
        if all_free {
            return;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
}

fn new_hidden_tokio_cmd(program: &Path) -> Command {
    #[allow(unused_mut)]
    let mut cmd = Command::new(program);
    #[cfg(windows)]
    {
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd
}

fn read_xray_version(path: &Path) -> Option<String> {
    #[allow(unused_mut)]
    let mut cmd = std::process::Command::new(path);
    cmd.arg("version");
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    let out = cmd.output().ok()?;
    let stdout = String::from_utf8_lossy(&out.stdout);
    stdout
        .lines()
        .next()
        .and_then(|l| l.split_whitespace().nth(1))
        .map(str::to_string)
}

fn emit_progress(
    app: &AppHandle,
    component: &str,
    downloaded_bytes: u64,
    total_bytes: Option<u64>,
    percent: f32,
    status: &str,
) {
    let _ = app.emit(
        "core-download-progress",
        CoreDownloadProgress {
            component: component.to_string(),
            downloaded_bytes,
            total_bytes,
            percent,
            status: status.to_string(),
        },
    );
}

fn emit_log(app: &AppHandle, level: &str, message: String) {
    let ts = chrono::Local::now().format("%H:%M:%S").to_string();
    let _ = app.emit(
        "core-log-line",
        LogEntry {
            timestamp: ts,
            level: level.to_string(),
            message,
        },
    );
}
