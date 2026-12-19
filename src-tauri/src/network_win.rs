use crate::models::{ProcessInfo, SystemMetrics};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::path::Path;
use std::sync::{Arc, OnceLock};

const INTERNET_SETTINGS_KEY: &str =
    r"Software\Microsoft\Windows\CurrentVersion\Internet Settings";
const DWM_KEY: &str = r"Software\Microsoft\Windows\DWM";
const CRYPTO_KEY: &str = r"SOFTWARE\Microsoft\Cryptography";
const PROXY_BACKUP_FILE: &str = "proxy_backup.json";

/// Returns stable device HWID from Windows `MachineGuid` or SHA-256 fallback.
pub fn get_device_hwid() -> String {
    #[cfg(windows)]
    {
        use winreg::enums::HKEY_LOCAL_MACHINE;
        use winreg::RegKey;

        let hklm = RegKey::predef(HKEY_LOCAL_MACHINE);
        if let Ok(crypto) = hklm.open_subkey(CRYPTO_KEY) {
            if let Ok(guid) = crypto.get_value::<String, _>("MachineGuid") {
                let trimmed = guid.trim();
                if !trimmed.is_empty() {
                    return trimmed.to_string();
                }
            }
        }
    }

    use sha2::{Digest, Sha256};
    // Keep this fallback identity stable: changing it would alter subscription HWIDs.
    let comp = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "PIXELVPN".to_string());
    let user = std::env::var("USERNAME").unwrap_or_else(|_| "USER".to_string());
    let hash = Sha256::digest(format!("{comp}:{user}:PixelVPN").as_bytes());
    hex::encode(hash)
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
struct ProxyBackup {
    proxy_enable: Option<u32>,
    proxy_server: Option<String>,
    proxy_override: Option<String>,
}

/// Reads Windows DWM AccentColor from registry and returns `#RRGGBB`.
pub fn get_windows_accent_color() -> String {
    #[cfg(windows)]
    {
        use winreg::enums::HKEY_CURRENT_USER;
        use winreg::RegKey;

        let hkcu = RegKey::predef(HKEY_CURRENT_USER);
        if let Ok(dwm) = hkcu.open_subkey(DWM_KEY) {
            // AccentColor is stored as ABGR DWORD in Windows DWM
            if let Ok(abgr) = dwm.get_value::<u32, _>("AccentColor") {
                let r = (abgr & 0xFF) as u8;
                let g = ((abgr >> 8) & 0xFF) as u8;
                let b = ((abgr >> 16) & 0xFF) as u8;
                return format!("#{r:02X}{g:02X}{b:02X}");
            }
            // Fallback to ColorizationColor (ARGB)
            if let Ok(argb) = dwm.get_value::<u32, _>("ColorizationColor") {
                let r = ((argb >> 16) & 0xFF) as u8;
                let g = ((argb >> 8) & 0xFF) as u8;
                let b = (argb & 0xFF) as u8;
                return format!("#{r:02X}{g:02X}{b:02X}");
            }
        }
    }
    "#6750A4".to_string()
}

/// Checks if the current Windows process has Administrator (UAC) privileges.
pub fn is_elevated() -> bool {
    #[cfg(windows)]
    {
        use std::mem::size_of;
        use windows::Win32::Foundation::{CloseHandle, HANDLE};
        use windows::Win32::Security::{
            GetTokenInformation, TokenElevation, TOKEN_ELEVATION, TOKEN_QUERY,
        };
        use windows::Win32::System::Threading::{GetCurrentProcess, OpenProcessToken};

        unsafe {
            let mut token = HANDLE::default();
            if OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &mut token).is_err() {
                return false;
            }
            let mut elevation = TOKEN_ELEVATION::default();
            let mut return_len = 0u32;
            let ok = GetTokenInformation(
                token,
                TokenElevation,
                Some(&mut elevation as *mut _ as *mut _),
                size_of::<TOKEN_ELEVATION>() as u32,
                &mut return_len,
            )
            .is_ok();
            let _ = CloseHandle(token);
            ok && elevation.TokenIsElevated != 0
        }
    }
    #[cfg(not(windows))]
    {
        false
    }
}

pub fn elevation_parent_pid() -> Option<u32> {
    std::env::args_os().nth(1)?.to_str()?.strip_prefix("--elevated-from=")?.parse().ok()
}

#[cfg(windows)]
pub fn wait_for_elevation_parent() {
    use windows::Win32::Foundation::CloseHandle;
    use windows::Win32::System::Threading::{OpenProcess, WaitForSingleObject, PROCESS_SYNCHRONIZE};

    if let Some(pid) = elevation_parent_pid() {
        unsafe {
            if let Ok(handle) = OpenProcess(PROCESS_SYNCHRONIZE, false, pid) {
                let _ = WaitForSingleObject(handle, 60_000);
                let _ = CloseHandle(handle);
            }
        }
    }
}

/// Relaunches the current executable with UAC elevation (`runas`).
pub fn relaunch_as_admin() -> Result<(), String> {
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        use windows::core::PCWSTR;
        use windows::Win32::UI::Shell::ShellExecuteW;
        use windows::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL;

        let exe = std::env::current_exe().map_err(|e| e.to_string())?;
        let verb: Vec<u16> = "runas\0".encode_utf16().collect();
        let args: Vec<u16> = format!("--elevated-from={}\0", std::process::id()).encode_utf16().collect();
        let file: Vec<u16> = exe
            .as_os_str()
            .encode_wide()
            .chain(std::iter::once(0))
            .collect();

        let res = unsafe {
            ShellExecuteW(
                None,
                PCWSTR(verb.as_ptr()),
                PCWSTR(file.as_ptr()),
                PCWSTR(args.as_ptr()),
                PCWSTR::null(),
                SW_SHOWNORMAL,
            )
        };
        if (res.0 as isize) <= 32 {
            return Err("Запуск от имени администратора отменён или недоступен.".to_string());
        }
        Ok(())
    }
    #[cfg(not(windows))]
    {
        Err("UAC elevation is only supported on Windows".to_string())
    }
}

#[cfg(windows)]
fn notify_internet_settings_changed() {
    #[link(name = "wininet")]
    extern "system" {
        fn InternetSetOptionW(
            h_internet: *mut core::ffi::c_void,
            dw_option: u32,
            lp_buffer: *mut core::ffi::c_void,
            dw_buffer_length: u32,
        ) -> i32;
    }
    const INTERNET_OPTION_REFRESH: u32 = 37;
    const INTERNET_OPTION_SETTINGS_CHANGED: u32 = 39;

    unsafe {
        InternetSetOptionW(std::ptr::null_mut(), INTERNET_OPTION_SETTINGS_CHANGED, std::ptr::null_mut(), 0);
        InternetSetOptionW(std::ptr::null_mut(), INTERNET_OPTION_REFRESH, std::ptr::null_mut(), 0);
    }
}

/// Enables Windows system proxy pointing to `127.0.0.1:<port>`, saving a backup to disk.
pub fn enable_system_proxy(app_data_dir: &Path, port: u16) -> Result<(), String> {
    #[cfg(windows)]
    {
        use winreg::enums::{HKEY_CURRENT_USER, KEY_READ, KEY_WRITE};
        use winreg::RegKey;

        let hkcu = RegKey::predef(HKEY_CURRENT_USER);
        let key = hkcu
            .open_subkey_with_flags(INTERNET_SETTINGS_KEY, KEY_READ | KEY_WRITE)
            .map_err(|e| format!("Failed to open Internet Settings: {e}"))?;

        let backup_path = app_data_dir.join(PROXY_BACKUP_FILE);
        if !backup_path.exists() {
            let backup = ProxyBackup {
                proxy_enable: key.get_value::<u32, _>("ProxyEnable").ok(),
                proxy_server: key.get_value::<String, _>("ProxyServer").ok(),
                proxy_override: key.get_value::<String, _>("ProxyOverride").ok(),
            };
            if let Ok(json) = serde_json::to_string_pretty(&backup) {
                let _ = std::fs::write(&backup_path, json);
            }
        }

        let proxy_server = format!("127.0.0.1:{port}");
        let proxy_override = "localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.20.*;172.21.*;172.22.*;172.23.*;172.24.*;172.25.*;172.26.*;172.27.*;172.28.*;172.29.*;172.30.*;172.31.*;192.168.*;*.ru;*.su;*.xn--p1ai;<local>";

        key.set_value("ProxyEnable", &1u32)
            .map_err(|e| format!("Failed to set ProxyEnable: {e}"))?;
        key.set_value("ProxyServer", &proxy_server)
            .map_err(|e| format!("Failed to set ProxyServer: {e}"))?;
        key.set_value("ProxyOverride", &proxy_override)
            .map_err(|e| format!("Failed to set ProxyOverride: {e}"))?;

        notify_internet_settings_changed();
    }
    let _ = (app_data_dir, port);
    Ok(())
}

/// Restores original Windows system proxy settings from `proxy_backup.json` if present.
pub fn disable_system_proxy(app_data_dir: &Path) -> Result<(), String> {
    #[cfg(windows)]
    {
        use winreg::enums::{HKEY_CURRENT_USER, KEY_READ, KEY_WRITE};
        use winreg::RegKey;

        let backup_path = app_data_dir.join(PROXY_BACKUP_FILE);
        let backup: Option<ProxyBackup> = std::fs::read_to_string(&backup_path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok());

        let hkcu = RegKey::predef(HKEY_CURRENT_USER);
        if let Ok(key) = hkcu.open_subkey_with_flags(INTERNET_SETTINGS_KEY, KEY_READ | KEY_WRITE) {
            if let Some(b) = backup {
                match b.proxy_enable {
                    Some(v) => {
                        let _ = key.set_value("ProxyEnable", &v);
                    }
                    None => {
                        let _ = key.set_value("ProxyEnable", &0u32);
                    }
                }
                match b.proxy_server {
                    Some(ref v) => {
                        let _ = key.set_value("ProxyServer", v);
                    }
                    None => {
                        let _ = key.delete_value("ProxyServer");
                    }
                }
                match b.proxy_override {
                    Some(ref v) => {
                        let _ = key.set_value("ProxyOverride", v);
                    }
                    None => {
                        let _ = key.delete_value("ProxyOverride");
                    }
                }
            } else {
                // Ensure proxy is disabled if no backup exists
                let _ = key.set_value("ProxyEnable", &0u32);
            }
            notify_internet_settings_changed();
        }

        if backup_path.exists() {
            let _ = std::fs::remove_file(&backup_path);
        }
    }
    let _ = app_data_dir;
    Ok(())
}

/// Restores proxy if an orphaned `proxy_backup.json` was left behind by a crash.
pub fn recover_orphaned_proxy_backup(app_data_dir: &Path) {
    if app_data_dir.join(PROXY_BACKUP_FILE).exists() {
        let _ = disable_system_proxy(app_data_dir);
    }
}

/// Lists running Windows `.exe` processes for Split Tunneling selection.
pub fn list_running_processes() -> Vec<ProcessInfo> {
    let mut results = Vec::new();
    #[cfg(windows)]
    {
        use std::mem::size_of;
        use windows::core::PWSTR;
        use windows::Win32::Foundation::CloseHandle;
        use windows::Win32::System::Diagnostics::ToolHelp::{
            CreateToolhelp32Snapshot, Process32FirstW, Process32NextW, PROCESSENTRY32W,
            TH32CS_SNAPPROCESS,
        };
        use windows::Win32::System::Threading::{
            OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32,
            PROCESS_QUERY_LIMITED_INFORMATION,
        };

        let mut seen_names = HashSet::new();
        unsafe {
            let Ok(snapshot) = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) else {
                return results;
            };
            let mut entry = PROCESSENTRY32W {
                dwSize: size_of::<PROCESSENTRY32W>() as u32,
                ..Default::default()
            };

            if Process32FirstW(snapshot, &mut entry).is_ok() {
                loop {
                    let name_len = entry
                        .szExeFile
                        .iter()
                        .position(|&c| c == 0)
                        .unwrap_or(entry.szExeFile.len());
                    let name = String::from_utf16_lossy(&entry.szExeFile[..name_len]);
                    let lower = name.to_ascii_lowercase();

                    if lower.ends_with(".exe") && !seen_names.contains(&lower) {
                        let mut full_path = String::new();
                        if let Ok(proc_handle) = OpenProcess(
                            PROCESS_QUERY_LIMITED_INFORMATION,
                            false,
                            entry.th32ProcessID,
                        ) {
                            let mut buf = [0u16; 1024];
                            let mut size = buf.len() as u32;
                            if QueryFullProcessImageNameW(
                                proc_handle,
                                PROCESS_NAME_WIN32,
                                PWSTR(buf.as_mut_ptr()),
                                &mut size,
                            )
                            .is_ok()
                            {
                                full_path = String::from_utf16_lossy(&buf[..size as usize]);
                            }
                            let _ = CloseHandle(proc_handle);
                        }
                        seen_names.insert(lower);
                        results.push(ProcessInfo {
                            name,
                            path: full_path,
                            pid: entry.th32ProcessID,
                        });
                    }

                    if Process32NextW(snapshot, &mut entry).is_err() {
                        break;
                    }
                }
            }
            let _ = CloseHandle(snapshot);
        }
        results.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
    }
    results
}

#[cfg(windows)]
fn run_hidden_cmd(program: &str, args: &[&str]) -> Result<String, String> {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x08000000;
    let out = std::process::Command::new(program)
        .args(args)
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .map_err(|e| format!("Failed to execute {program}: {e}"))?;
    Ok(String::from_utf8_lossy(&out.stdout).to_string())
}

/// Resolves IPv4 addresses for a hostname (or returns the IP itself if already IPv4).
pub fn resolve_ipv4_addrs(host: &str) -> Vec<String> {
    use std::net::ToSocketAddrs;
    if let Ok(ip) = host.parse::<std::net::Ipv4Addr>() {
        return vec![ip.to_string()];
    }
    let mut ips = Vec::new();
    if let Ok(addrs) = (host, 443).to_socket_addrs() {
        for addr in addrs {
            if let std::net::SocketAddr::V4(v4) = addr {
                let s = v4.ip().to_string();
                if !ips.contains(&s) {
                    ips.push(s);
                }
            }
        }
    }
    ips
}

/// Physical default route details used to bypass TUN and bind Xray sockets.
#[derive(Debug, Clone)]
pub struct PhysicalRouteInfo {
    pub gateway: String,
    pub interface_ip: String,
    pub interface_index: u32,
    pub interface_alias: String,
}

const VIRTUAL_ADAPTER_KEYWORDS: &[&str] = &[
    "radmin",
    "wintun",
    "wireguard",
    "tailscale",
    "zerotier",
    "hamachi",
    "openvpn",
    "tap-",
    "tun",
    "hyper-v",
    "vmware",
    "virtualbox",
    "loopback",
    "pseudo",
    "pixelflow",
    "pixelvpn", // Keep recognizing adapters created by older Pixelflow builds.
];

pub fn is_virtual_adapter(alias: &str, description: &str) -> bool {
    let a = alias.to_ascii_lowercase();
    let d = description.to_ascii_lowercase();
    VIRTUAL_ADAPTER_KEYWORDS
        .iter()
        .any(|kw| a.contains(kw) || d.contains(kw))
}

pub fn is_virtual_gateway_ip(ip_str: &str) -> bool {
    let Ok(ip) = ip_str.trim().parse::<std::net::Ipv4Addr>() else {
        return true;
    };
    let [a, b, _, _] = ip.octets();
    // 26.0.0.0/8 (Radmin VPN), 198.18.0.0/15 (Wintun/benchmark),
    // 100.64.0.0/10 (CGNAT/Tailscale), 169.254.0.0/16 (APIPA), 127.0.0.0/8, 0.0.0.0
    a == 0
        || a == 127
        || a == 26
        || (a == 198 && (b == 18 || b == 19))
        || (a == 100 && (64..=127).contains(&b))
        || (a == 169 && b == 254)
}

/// Reads the physical default IPv4 gateway, interface IP, index, and alias before TUN routes are added.
/// Excludes virtual/VPN adapters and ranks remaining routes by lowest (RouteMetric + InterfaceMetric).
pub fn get_physical_default_route() -> Option<PhysicalRouteInfo> {
    #[cfg(windows)]
    {
        // Primary: query NetTCPIP via PowerShell for exact RouteMetric + InterfaceMetric + InterfaceDescription
        let ps_script = r#"Get-NetRoute -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | ForEach-Object { $a = Get-NetAdapter -InterfaceIndex $_.InterfaceIndex -ErrorAction SilentlyContinue; $ip = (Get-NetIPAddress -InterfaceIndex $_.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue | Select-Object -First 1).IPAddress; "$($_.InterfaceIndex)|$($_.NextHop)|$ip|$($_.RouteMetric + $_.InterfaceMetric)|$($_.InterfaceAlias)|$($a.InterfaceDescription)" }"#;
        if let Ok(out) = run_hidden_cmd("powershell", &["-NoProfile", "-Command", ps_script]) {
            let mut candidates: Vec<(u32, PhysicalRouteInfo)> = Vec::new();
            for line in out.lines() {
                let parts: Vec<&str> = line.trim().split('|').collect();
                if parts.len() < 6 {
                    continue;
                }
                let Ok(idx) = parts[0].trim().parse::<u32>() else { continue };
                let gw = parts[1].trim().to_string();
                let ip = parts[2].trim().to_string();
                let metric = parts[3].trim().parse::<u32>().unwrap_or(9999);
                let alias = parts[4].trim().to_string();
                let desc = parts[5].trim();

                if is_virtual_gateway_ip(&gw) || is_virtual_adapter(&alias, desc) {
                    continue;
                }
                candidates.push((
                    metric,
                    PhysicalRouteInfo {
                        gateway: gw,
                        interface_ip: ip,
                        interface_index: idx,
                        interface_alias: alias,
                    },
                ));
            }
            candidates.sort_by_key(|(m, _)| *m);
            if let Some((_, best)) = candidates.into_iter().next() {
                return Some(best);
            }
        }

        // Fallback: parse `route print -4 0.0.0.0` + `netsh` excluding virtual gateways/adapters
        let mut route_candidates: Vec<(u32, String, String)> = Vec::new();
        if let Ok(out) = run_hidden_cmd("route", &["print", "-4", "0.0.0.0"]) {
            for line in out.lines() {
                let parts: Vec<&str> = line.split_whitespace().collect();
                if parts.len() >= 5 && parts[0] == "0.0.0.0" && parts[1] == "0.0.0.0" {
                    let gw = parts[2];
                    let ip = parts[3];
                    let metric = parts[4].parse::<u32>().unwrap_or(9999);
                    if !is_virtual_gateway_ip(gw) && ip.parse::<std::net::Ipv4Addr>().is_ok() {
                        route_candidates.push((metric, gw.to_string(), ip.to_string()));
                    }
                }
            }
        }
        route_candidates.sort_by_key(|(m, _, _)| *m);

        let ifaces = list_network_interfaces();
        for (_, gw, ip) in route_candidates {
            let mut alias = String::new();
            if let Ok(out) = run_hidden_cmd("netsh", &["interface", "ipv4", "show", "addresses"]) {
                let mut current_name = String::new();
                for line in out.lines() {
                    let t = line.trim();
                    if let Some(rest) = t.strip_prefix("Configuration for interface \"") {
                        current_name = rest.trim_end_matches('"').to_string();
                    } else if t.contains(&ip) && !current_name.is_empty() {
                        alias = current_name.clone();
                        break;
                    }
                }
            }
            if is_virtual_adapter(&alias, "") {
                continue;
            }
            let idx = ifaces
                .iter()
                .find(|(_, name)| !alias.is_empty() && name == &alias)
                .map(|(i, _)| *i)
                .unwrap_or(1);
            return Some(PhysicalRouteInfo {
                gateway: gw,
                interface_ip: ip,
                interface_index: idx,
                interface_alias: alias,
            });
        }
    }
    None
}

/// Lists current IPv4 network interfaces as `(InterfaceIndex, Name)` from `netsh`.
pub fn list_network_interfaces() -> Vec<(u32, String)> {
    let mut list = Vec::new();
    #[cfg(windows)]
    {
        if let Ok(out) = run_hidden_cmd("netsh", &["interface", "ipv4", "show", "interfaces"]) {
            for line in out.lines() {
                let trimmed = line.trim();
                let mut parts = trimmed.split_whitespace();
                let Some(idx_str) = parts.next() else { continue };
                let Ok(idx) = idx_str.parse::<u32>() else { continue };
                // Skip Met, MTU, State -> remaining text is Name
                let Some(_met) = parts.next() else { continue };
                let Some(_mtu) = parts.next() else { continue };
                let Some(_state) = parts.next() else { continue };
                let name = parts.collect::<Vec<_>>().join(" ");
                if !name.is_empty() {
                    list.push((idx, name));
                }
            }
        }
    }
    list
}

/// Detects either a newly created interface (compared to `before`) or a Wintun/Pixelflow adapter.
pub fn detect_tun_interface(before: &[(u32, String)]) -> Option<(u32, String)> {
    let current = list_network_interfaces();
    for (idx, name) in &current {
        let is_tun = {
            let lower = name.to_ascii_lowercase();
            lower.contains("pixelflow") || lower.contains("pixelvpn") || lower.contains("wintun")
        };
        if is_tun && !before.iter().any(|(b_idx, _)| *b_idx == *idx) {
            return Some((*idx, name.clone()));
        }
    }
    for (idx, name) in &current {
        let lower = name.to_ascii_lowercase();
        if lower.contains("pixelflow") || lower.contains("pixelvpn") || lower.contains("wintun") {
            return Some((*idx, name.clone()));
        }
    }
    for (idx, name) in current {
        if !before.iter().any(|(b_idx, _)| *b_idx == idx) {
            return Some((idx, name));
        }
    }
    None
}

/// Assigns IP `198.18.0.1/15` to the detected TUN adapter, adds bypass routes FIRST,
/// and then adds catch-all `0.0.0.0/1` + `128.0.0.0/1` routes.
pub fn setup_tun_routes(
    iface_idx: u32,
    bypass_entries: &[(String, String)],
    phys: &PhysicalRouteInfo,
) -> Result<Vec<String>, String> {
    let mut logs = Vec::new();
    #[cfg(windows)]
    {
        let idx_str = iface_idx.to_string();
        let name_arg = format!("name={idx_str}");
        run_hidden_cmd(
            "netsh",
            &[
                "interface",
                "ip",
                "set",
                "address",
                &name_arg,
                "static",
                "198.18.0.1",
                "255.254.0.0",
            ],
        )?;

        let phys_idx_str = phys.interface_index.to_string();
        for (domain, ip) in bypass_entries {
            let _ = run_hidden_cmd(
                "route",
                &[
                    "add",
                    ip,
                    "mask",
                    "255.255.255.255",
                    &phys.gateway,
                    "metric",
                    "5",
                    "if",
                    &phys_idx_str,
                ],
            );
            logs.push(format!(
                "[TUN] Исключение маршрута: {domain} -> {ip} через шлюз {} (if #{})",
                phys.gateway, phys.interface_index
            ));
        }

        run_hidden_cmd(
            "route",
            &[
                "add",
                "0.0.0.0",
                "mask",
                "128.0.0.0",
                "198.18.0.2",
                "metric",
                "5",
                "if",
                &idx_str,
            ],
        )?;
        run_hidden_cmd(
            "route",
            &[
                "add",
                "128.0.0.0",
                "mask",
                "128.0.0.0",
                "198.18.0.2",
                "metric",
                "5",
                "if",
                &idx_str,
            ],
        )?;
    }
    let _ = (iface_idx, bypass_entries, phys);
    Ok(logs)
}

/// Removes TUN catch-all and server bypass routes on disconnect or shutdown.
pub fn cleanup_tun_routes(bypass_ips: &[String]) {
    #[cfg(windows)]
    {
        let _ = run_hidden_cmd(
            "route",
            &["delete", "0.0.0.0", "mask", "128.0.0.0", "198.18.0.2"],
        );
        let _ = run_hidden_cmd(
            "route",
            &["delete", "128.0.0.0", "mask", "128.0.0.0", "198.18.0.2"],
        );
        for ip in bypass_ips {
            let _ = run_hidden_cmd("route", &["delete", ip]);
        }
    }
    let _ = bypass_ips;
}

/// Reads current PC CPU (%)/RAM (GB) and Pixelflow + Xray + tun2socks CPU (%)/RAM (MB).
pub fn get_system_metrics() -> SystemMetrics {
    #[cfg(windows)]
    {
        use std::mem::size_of;
        use std::sync::Mutex;
        use windows::Win32::Foundation::{CloseHandle, FILETIME};
        use windows::Win32::System::Diagnostics::ToolHelp::{
            CreateToolhelp32Snapshot, Process32FirstW, Process32NextW, PROCESSENTRY32W,
            TH32CS_SNAPPROCESS,
        };
        use windows::Win32::System::ProcessStatus::{GetProcessMemoryInfo, PROCESS_MEMORY_COUNTERS};
        use windows::Win32::System::SystemInformation::{GlobalMemoryStatusEx, MEMORYSTATUSEX};
        use windows::Win32::System::Threading::{
            GetCurrentProcessId, GetProcessTimes, GetSystemTimes, OpenProcess,
            PROCESS_QUERY_LIMITED_INFORMATION,
        };

        // (sys_idle, sys_kernel, sys_user, app_total_time)
        static PREV_CPU: OnceLock<Mutex<(u64, u64, u64, u64)>> = OnceLock::new();

        let ft_to_u64 = |ft: FILETIME| -> u64 { ((ft.dwHighDateTime as u64) << 32) | (ft.dwLowDateTime as u64) };

        // Collect Pixelflow + xray + tun2socks PIDs
        let current_pid = unsafe { GetCurrentProcessId() };
        let mut target_pids = vec![current_pid];
        unsafe {
            if let Ok(snap) = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) {
                let mut entry = PROCESSENTRY32W {
                    dwSize: size_of::<PROCESSENTRY32W>() as u32,
                    ..Default::default()
                };
                if Process32FirstW(snap, &mut entry).is_ok() {
                    loop {
                        let len = entry
                            .szExeFile
                            .iter()
                            .position(|&c| c == 0)
                            .unwrap_or(entry.szExeFile.len());
                        let name = String::from_utf16_lossy(&entry.szExeFile[..len])
                            .to_ascii_lowercase();
                        if (name.starts_with("xray") || name.starts_with("tun2socks"))
                            && !target_pids.contains(&entry.th32ProcessID)
                        {
                            target_pids.push(entry.th32ProcessID);
                        }
                        if Process32NextW(snap, &mut entry).is_err() {
                            break;
                        }
                    }
                }
                let _ = CloseHandle(snap);
            }
        }

        let mut app_ram_bytes = 0u64;
        let mut app_time_total = 0u64;
        unsafe {
            for pid in target_pids {
                if let Ok(h) = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) {
                    let mut pmc = PROCESS_MEMORY_COUNTERS {
                        cb: size_of::<PROCESS_MEMORY_COUNTERS>() as u32,
                        ..Default::default()
                    };
                    if GetProcessMemoryInfo(h, &mut pmc, pmc.cb).is_ok() {
                        app_ram_bytes += pmc.WorkingSetSize as u64;
                    }
                    let (mut c, mut e, mut k, mut u) = (
                        FILETIME::default(),
                        FILETIME::default(),
                        FILETIME::default(),
                        FILETIME::default(),
                    );
                    if GetProcessTimes(h, &mut c, &mut e, &mut k, &mut u).is_ok() {
                        app_time_total += ft_to_u64(k) + ft_to_u64(u);
                    }
                    let _ = CloseHandle(h);
                }
            }
        }

        let mut cpu_percent = 0.0f32;
        let mut app_cpu_percent = 0.0f32;
        unsafe {
            let mut idle = FILETIME::default();
            let mut kernel = FILETIME::default();
            let mut user = FILETIME::default();
            if GetSystemTimes(Some(&mut idle), Some(&mut kernel), Some(&mut user)).is_ok() {
                let i = ft_to_u64(idle);
                let k = ft_to_u64(kernel);
                let u = ft_to_u64(user);
                let mutex = PREV_CPU.get_or_init(|| Mutex::new((i, k, u, app_time_total)));
                if let Ok(mut prev) = mutex.lock() {
                    let di = i.saturating_sub(prev.0);
                    let dk = k.saturating_sub(prev.1);
                    let du = u.saturating_sub(prev.2);
                    let total = dk + du;
                    if total > 0 {
                        cpu_percent = (((total.saturating_sub(di)) as f64 / total as f64) * 100.0)
                            .clamp(0.0, 100.0) as f32;
                        let d_app = app_time_total.saturating_sub(prev.3);
                        app_cpu_percent =
                            ((d_app as f64 / total as f64) * 100.0).clamp(0.0, 100.0) as f32;
                    }
                    *prev = (i, k, u, app_time_total);
                }
            }
        }

        let mut ram_total_gb = 0.0f32;
        let mut ram_used_gb = 0.0f32;
        unsafe {
            let mut mem = MEMORYSTATUSEX {
                dwLength: size_of::<MEMORYSTATUSEX>() as u32,
                ..Default::default()
            };
            if GlobalMemoryStatusEx(&mut mem).is_ok() {
                let total = mem.ullTotalPhys as f64;
                let avail = mem.ullAvailPhys as f64;
                let gb = 1024.0 * 1024.0 * 1024.0;
                ram_total_gb = (total / gb) as f32;
                ram_used_gb = ((total - avail) / gb) as f32;
            }
        }

        return SystemMetrics {
            cpu_percent,
            ram_used_gb,
            ram_total_gb,
            app_cpu_percent,
            app_ram_mb: (app_ram_bytes as f64 / (1024.0 * 1024.0)) as f32,
        };
    }

    #[cfg(not(windows))]
    {
        SystemMetrics::default()
    }
}

static SHUTDOWN_CB: OnceLock<Arc<dyn Fn() + Send + Sync>> = OnceLock::new();
static SYSTEM_SHUTDOWN_STARTED: std::sync::atomic::AtomicBool =
    std::sync::atomic::AtomicBool::new(false);
static TRACKED_CORE_PROCESSES: OnceLock<std::sync::Mutex<TrackedCoreProcesses>> = OnceLock::new();
#[cfg(windows)]
static ORIG_WNDPROC: std::sync::atomic::AtomicIsize = std::sync::atomic::AtomicIsize::new(0);

#[derive(Clone, Debug)]
struct TrackedCoreProcess {
    pid: u32,
    executable: std::path::PathBuf,
}

#[derive(Default)]
struct TrackedCoreProcesses {
    xray: Option<TrackedCoreProcess>,
    tun2socks: Option<TrackedCoreProcess>,
}

fn tracked_process(executable: Option<&Path>, pid: Option<u32>) -> Option<TrackedCoreProcess> {
    let executable = executable?;
    Some(TrackedCoreProcess {
        pid: pid?,
        executable: std::fs::canonicalize(executable)
            .unwrap_or_else(|_| executable.to_path_buf()),
    })
}

pub fn track_xray_process(executable: Option<&Path>, pid: Option<u32>) {
    if let Ok(mut processes) = TRACKED_CORE_PROCESSES
        .get_or_init(Default::default)
        .lock()
    {
        processes.xray = tracked_process(executable, pid);
    }
}

pub fn track_tun2socks_process(executable: Option<&Path>, pid: Option<u32>) {
    if let Ok(mut processes) = TRACKED_CORE_PROCESSES
        .get_or_init(Default::default)
        .lock()
    {
        processes.tun2socks = tracked_process(executable, pid);
    }
}

/// Stops only the sidecar processes this app started, without spawning command-line tools.
pub fn terminate_tracked_core_processes() {
    let processes = TRACKED_CORE_PROCESSES
        .get_or_init(Default::default)
        .lock()
        .map(|mut processes| {
            let tracked = [processes.tun2socks.take(), processes.xray.take()];
            tracked
        })
        .unwrap_or_default();

    #[cfg(windows)]
    for process in processes.into_iter().flatten() {
        use std::os::windows::ffi::OsStringExt;
        use windows::core::PWSTR;
        use windows::Win32::Foundation::CloseHandle;
        use windows::Win32::System::Threading::{
            OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION, PROCESS_TERMINATE,
            QueryFullProcessImageNameW, TerminateProcess,
        };

        unsafe {
            let Ok(handle) = OpenProcess(
                PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_TERMINATE,
                false,
                process.pid,
            ) else {
                continue;
            };

            let mut image_path = vec![0u16; 32768];
            let mut image_path_len = image_path.len() as u32;
            let matches_tracked_executable = QueryFullProcessImageNameW(
                handle,
                PROCESS_NAME_WIN32,
                PWSTR(image_path.as_mut_ptr()),
                &mut image_path_len,
            )
            .is_ok()
                && std::ffi::OsString::from_wide(&image_path[..image_path_len as usize])
                    .to_string_lossy()
                    .eq_ignore_ascii_case(&process.executable.to_string_lossy());

            if matches_tracked_executable {
                let _ = TerminateProcess(handle, 0);
            }
            let _ = CloseHandle(handle);
        }
    }

    #[cfg(not(windows))]
    let _ = processes;
}

pub fn system_shutdown_started() -> bool {
    SYSTEM_SHUTDOWN_STARTED.load(std::sync::atomic::Ordering::Acquire)
}

fn begin_system_shutdown() {
    if !SYSTEM_SHUTDOWN_STARTED.swap(true, std::sync::atomic::Ordering::AcqRel) {
        if let Some(cb) = SHUTDOWN_CB.get() {
            cb();
        }
    }
}

/// Registers Windows console control handler (`CTRL_SHUTDOWN_EVENT`, `CTRL_LOGOFF_EVENT`, `CTRL_CLOSE_EVENT`).
pub fn register_shutdown_handler(cb: Arc<dyn Fn() + Send + Sync>) {
    let _ = SHUTDOWN_CB.set(cb);
    #[cfg(windows)]
    {
        use windows::Win32::System::Console::{
            SetConsoleCtrlHandler, CTRL_CLOSE_EVENT, CTRL_LOGOFF_EVENT, CTRL_SHUTDOWN_EVENT,
        };

        unsafe extern "system" fn ctrl_handler(ctrl_type: u32) -> windows::Win32::Foundation::BOOL {
            if matches!(
                ctrl_type,
                CTRL_SHUTDOWN_EVENT | CTRL_LOGOFF_EVENT | CTRL_CLOSE_EVENT
            ) {
                begin_system_shutdown();
            }
            windows::Win32::Foundation::BOOL(0)
        }

        unsafe {
            let _ = SetConsoleCtrlHandler(Some(Some(ctrl_handler)), true);
        }
    }
}

/// Subclasses the Tauri main window HWND to intercept `WM_QUERYENDSESSION` and `WM_ENDSESSION`.
pub fn subclass_window_for_shutdown(hwnd_raw: isize) {
    #[cfg(windows)]
    {
        use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
        use windows::Win32::UI::WindowsAndMessaging::{
            CallWindowProcW, SetWindowLongPtrW, GWLP_WNDPROC, WM_ENDSESSION, WM_QUERYENDSESSION,
            WNDPROC,
        };

        unsafe extern "system" fn wnd_proc(
            hwnd: HWND,
            msg: u32,
            wparam: WPARAM,
            lparam: LPARAM,
        ) -> LRESULT {
            if msg == WM_QUERYENDSESSION {
                // Windows expects an immediate answer; defer cleanup until WM_ENDSESSION.
                return LRESULT(1);
            }
            if msg == WM_ENDSESSION && wparam.0 != 0 {
                begin_system_shutdown();
            }
            let prev = ORIG_WNDPROC.load(std::sync::atomic::Ordering::SeqCst);
            let proc_fn: WNDPROC = std::mem::transmute(prev);
            CallWindowProcW(proc_fn, hwnd, msg, wparam, lparam)
        }

        unsafe {
            let hwnd = HWND(hwnd_raw as *mut core::ffi::c_void);
            let prev = SetWindowLongPtrW(hwnd, GWLP_WNDPROC, wnd_proc as *const () as isize);
            ORIG_WNDPROC.store(prev, std::sync::atomic::Ordering::SeqCst);
        }
    }
    let _ = hwnd_raw;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_virtual_adapter_and_gateway_filtering() {
        assert!(is_virtual_adapter("Radmin VPN", "Famatech Radmin VPN Ethernet Adapter"));
        assert!(is_virtual_adapter("Tailscale", "Tailscale Tunnel"));
        assert!(is_virtual_adapter("vEthernet (Default Switch)", "Hyper-V Virtual Ethernet Adapter"));
        assert!(is_virtual_adapter("Pixelflow", "Wintun Userspace Tunnel"));
        assert!(is_virtual_adapter("PixelVPN", "Wintun Userspace Tunnel"));
        assert!(!is_virtual_adapter("Ethernet", "Realtek PCIe GbE Family Controller"));
        assert!(!is_virtual_adapter("Беспроводная сеть", "Intel(R) Wi-Fi 6 AX200"));

        assert!(is_virtual_gateway_ip("26.0.0.1"));
        assert!(is_virtual_gateway_ip("198.18.0.2"));
        assert!(is_virtual_gateway_ip("100.64.0.1"));
        assert!(is_virtual_gateway_ip("169.254.1.1"));
        assert!(!is_virtual_gateway_ip("192.168.1.1"));
        assert!(!is_virtual_gateway_ip("10.0.0.1"));
    }
}
