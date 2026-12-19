pub mod commands;
pub mod converter;
pub mod core_manager;
pub mod models;
pub mod network_win;
pub mod parser;
pub mod routing;
pub mod tray;

use commands::AppState;
use std::sync::Arc;
use tauri::{Emitter, Manager, WindowEvent};

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    // Let the old process release its single-instance lock before registering ours.
    #[cfg(windows)]
    network_win::wait_for_elevation_parent();
    let builder = tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            tray::show_main_window(app);
        }))
        .plugin(tauri_plugin_shell::init())
        .plugin(tauri_plugin_autostart::init(
            tauri_plugin_autostart::MacosLauncher::LaunchAgent,
            None,
        ))
        .plugin(tauri_plugin_clipboard_manager::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_fs::init());

    #[cfg(desktop)]
    let builder = builder.plugin(tauri_plugin_updater::Builder::new().build());

    let app = builder.setup(|app| {
            let app_data_dir = app
                .path()
                .app_local_data_dir()
                .expect("failed to resolve app local data dir");
            let resource_dir = app.path().resource_dir().ok();

            let state = Arc::new(AppState::new(app_data_dir.clone(), resource_dir));

            // Anti-Dead-Net: emergency shutdown callback for Windows shutdown / logoff / panic
            let shutdown_dir = app_data_dir.clone();
            let shutdown_cb: Arc<dyn Fn() + Send + Sync> = Arc::new(move || {
                network_win::terminate_tracked_core_processes();
                // TUN routes are volatile (route add without /p) and are removed with
                // the adapter or at reboot. Avoid spawning route.exe while Windows exits.
                let _ = network_win::disable_system_proxy(&shutdown_dir);
                let _ = std::fs::remove_file(
                    shutdown_dir.join(crate::core_manager::SESSION_LOCK_FILE),
                );
            });
            network_win::register_shutdown_handler(shutdown_cb);

            let panic_state = state.clone();
            let panic_dir = app_data_dir.clone();
            let panic_cleanup: Arc<dyn Fn() + Send + Sync> = Arc::new(move || {
                if let Ok(mut core) = panic_state.core.try_lock() {
                    core.force_cleanup_sync();
                } else {
                    let _ = network_win::disable_system_proxy(&panic_dir);
                    network_win::cleanup_tun_routes(&[]);
                }
            });

            let prev_hook = std::panic::take_hook();
            std::panic::set_hook(Box::new(move |info| {
                panic_cleanup();
                prev_hook(info);
            }));

            // Minimize-to-tray + HWND subclassing for WM_QUERYENDSESSION / WM_ENDSESSION + taskbar icon
            if let Some(win) = app.get_webview_window("main") {
                if let Ok(icon) = tauri::image::Image::from_bytes(include_bytes!("../icons/icon.png")) {
                    let _ = win.set_icon(icon);
                }
                #[cfg(windows)]
                if let Ok(hwnd) = win.hwnd() {
                    network_win::subclass_window_for_shutdown(hwnd.0 as isize);
                }

                let win_clone = win.clone();
                let close_state = state.clone();
                win.on_window_event(move |event| {
                    if let WindowEvent::CloseRequested { api, .. } = event {
                        api.prevent_close();
                        let window = win_clone.clone();
                        let state = close_state.clone();
                        tauri::async_runtime::spawn(async move {
                            if state.store.lock().await.config.close_to_tray {
                                let _ = window.hide();
                            } else {
                                state.core.lock().await.force_cleanup_sync();
                                window.app_handle().exit(0);
                            }
                        });
                    }
                });
            }

            // Background subscription auto-updater
            let bg_state = state.clone();
            let bg_app = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                let mut interval = tokio::time::interval(std::time::Duration::from_secs(900));
                loop {
                    interval.tick().await;
                    let (hours, subs, ua, custom_hwid) = {
                        let store = bg_state.store.lock().await;
                        (
                            store.config.auto_update_sub_hours,
                            store.subscriptions.clone(),
                            store.config.subscription_user_agent.clone(),
                            store.config.custom_hwid.clone(),
                        )
                    };
                    if hours == 0 || subs.is_empty() {
                        continue;
                    }
                    let now = chrono::Utc::now().timestamp();
                    let threshold = (hours as i64) * 3600;
                    for sub in subs {
                        if now - sub.updated_at >= threshold {
                            if let Ok((group, nodes)) = commands::fetch_subscription(
                                &bg_app,
                                &sub.url,
                                &sub.id,
                                Some(sub.name.clone()),
                                &ua,
                                &custom_hwid,
                            )
                            .await
                            {
                                let mut store = bg_state.store.lock().await;
                                commands::replace_subscription_nodes(
                                    &mut store,
                                    &sub.id,
                                    group,
                                    nodes,
                                );
                                drop(store);
                                let _ = bg_state.persist().await;
                                let _ = bg_app.emit("subscriptions-updated", ());
                            }
                        }
                    }
                }
            });

            tray::create_tray(app.handle())?;
            app.manage(state);
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            commands::is_portable_mode,
            commands::get_app_state,
            commands::save_config,
            commands::check_core_assets,
            commands::download_core_assets,
            commands::connect_vpn,
            commands::disconnect_vpn,
            commands::get_core_status,
            commands::import_from_text,
            commands::import_subscription_url,
            commands::update_subscription,
            commands::delete_subscription,
            commands::delete_server,
            commands::import_qr_from_file,
            commands::import_qr_from_screen,
            commands::ping_server,
            commands::ping_all_servers,
            commands::list_running_processes,
            commands::get_windows_accent_color,
            commands::is_elevated,
            commands::relaunch_as_admin,
            commands::export_xray_config,
            commands::get_system_metrics,
            commands::get_system_hwid,
            commands::check_external_ip,
        ])
        .build(tauri::generate_context!())
        .expect("error while building Pixelflow application");

    app.run(|app_handle, event| {
        if !network_win::system_shutdown_started()
            && matches!(event, tauri::RunEvent::ExitRequested { .. } | tauri::RunEvent::Exit)
        {
            if let Some(state) = app_handle.try_state::<Arc<AppState>>() {
                if let Ok(mut core) = state.core.try_lock() {
                    core.force_cleanup_sync();
                }
            }
        }
    });
}
