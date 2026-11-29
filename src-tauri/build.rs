use std::path::PathBuf;

fn main() {
    println!("cargo:rerun-if-changed=icons/icon.ico");
    println!("cargo:rerun-if-changed=icons/icon.png");
    println!("cargo:rerun-if-changed=resources/wintun.dll");

    // Copy wintun.dll next to the compiled executables (target/<profile>/)
    // so Windows DLL loader finds it alongside tun2socks.exe.
    let manifest_dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let src_wintun = manifest_dir.join("resources").join("wintun.dll");
    if src_wintun.is_file() {
        if let Ok(out_dir) = std::env::var("OUT_DIR") {
            let out_path = PathBuf::from(out_dir);
            if let Some(build_dir) = out_path
                .ancestors()
                .find(|p| p.file_name().and_then(|n| n.to_str()) == Some("build"))
            {
                if let Some(profile_dir) = build_dir.parent() {
                    let dest = profile_dir.join("wintun.dll");
                    let _ = std::fs::copy(&src_wintun, &dest);
                }
            }
        }
    }

    tauri_build::build()
}
