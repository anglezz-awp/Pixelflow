use crate::models::{CoreState, ProxyMode};
use tauri::image::Image;
use tauri::menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager};

pub const TRAY_ID: &str = "pixelflow-tray";

pub fn create_tray(app: &AppHandle) -> Result<(), tauri::Error> {
    let toggle_item = MenuItem::with_id(app, "toggle_connect", "Подключить", true, None::<&str>)?;
    let mode_proxy = CheckMenuItem::with_id(
        app,
        "mode_proxy",
        "Режим: Системный прокси",
        true,
        true,
        None::<&str>,
    )?;
    let mode_tun = CheckMenuItem::with_id(
        app,
        "mode_tun",
        "Режим: TUN (весь трафик)",
        true,
        false,
        None::<&str>,
    )?;
    let open_item = MenuItem::with_id(app, "open_window", "Открыть Pixelflow", true, None::<&str>)?;
    let quit_item = MenuItem::with_id(app, "quit", "Выход", true, None::<&str>)?;

    let menu = Menu::with_items(
        app,
        &[
            &toggle_item,
            &PredefinedMenuItem::separator(app)?,
            &mode_proxy,
            &mode_tun,
            &PredefinedMenuItem::separator(app)?,
            &open_item,
            &quit_item,
        ],
    )?;

    let icon = build_status_icon(false);

    TrayIconBuilder::with_id(TRAY_ID)
        .icon(icon)
        .tooltip("Pixelflow — Отключено")
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event(|app, event| match event.id().as_ref() {
            "toggle_connect" => {
                let _ = app.emit("tray-action", serde_json::json!({ "action": "toggle_connect" }));
            }
            "mode_proxy" => {
                let _ = app.emit("tray-action", serde_json::json!({ "action": "set_mode_proxy" }));
            }
            "mode_tun" => {
                let _ = app.emit("tray-action", serde_json::json!({ "action": "set_mode_tun" }));
            }
            "open_window" => {
                show_main_window(app);
            }
            "quit" => {
                app.exit(0);
            }
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click {
                button: MouseButton::Left,
                button_state: MouseButtonState::Up,
                ..
            } = event
            {
                show_main_window(tray.app_handle());
            }
        })
        .build(app)?;

    Ok(())
}

pub fn update_tray_state(app: &AppHandle, state: CoreState, mode: ProxyMode) {
    if let Some(tray) = app.tray_by_id(TRAY_ID) {
        let connected = state == CoreState::Connected;
        let _ = tray.set_icon(Some(build_status_icon(connected)));

        let status_label = match state {
            CoreState::Connected => "Подключено",
            CoreState::Connecting => "Подключение...",
            CoreState::Disconnecting => "Отключение...",
            CoreState::Error => "Ошибка",
            CoreState::Disconnected => "Отключено",
        };
        let mode_label = match mode {
            ProxyMode::Tun => "TUN",
            ProxyMode::SystemProxy => "System Proxy",
        };
        let _ = tray.set_tooltip(Some(format!("Pixelflow — {status_label} ({mode_label})")));
    }
}

pub fn show_main_window(app: &AppHandle) {
    if let Some(win) = app.get_webview_window("main") {
        let _ = win.unminimize();
        let _ = win.show();
        let _ = win.set_focus();
    }
}

/// Loads the bundled tray PNG icon and overlays a subtle green status dot when connected.
fn build_status_icon(connected: bool) -> Image<'static> {
    const TRAY_PNG: &[u8] = include_bytes!("../icons/tray.png");
    let base = Image::from_bytes(TRAY_PNG).expect("valid bundled tray.png");
    if !connected {
        return base.to_owned();
    }

    let w = base.width() as usize;
    let h = base.height() as usize;
    let mut rgba = base.rgba().to_vec();

    // Draw a crisp green status dot in the bottom-right corner when connected
    let cx = w as f32 - 6.0;
    let cy = h as f32 - 6.0;
    for y in 0..h {
        for x in 0..w {
            let dx = x as f32 - cx;
            let dy = y as f32 - cy;
            let dist = (dx * dx + dy * dy).sqrt();
            let idx = (y * w + x) * 4;
            if dist <= 5.0 {
                if dist <= 3.6 {
                    rgba[idx] = 0x34;
                    rgba[idx + 1] = 0xA8;
                    rgba[idx + 2] = 0x53;
                    rgba[idx + 3] = 0xFF;
                } else {
                    rgba[idx] = 0x1E;
                    rgba[idx + 1] = 0x20;
                    rgba[idx + 2] = 0x24;
                    rgba[idx + 3] = 0xFF;
                }
            }
        }
    }

    Image::new_owned(rgba, w as u32, h as u32)
}
