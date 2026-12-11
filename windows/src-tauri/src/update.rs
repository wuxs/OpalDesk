use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::io::Write;
use std::sync::atomic::{AtomicBool, Ordering};
use tauri::{Emitter, Manager};

const ROOT: &str = "https://github.com/lengsukq/OpalDesk/releases/download/";
const API: &str = "https://api.github.com/repos/lengsukq/OpalDesk/releases?per_page=100";
const MAX_BYTES: u64 = 512 * 1024 * 1024;
static BUSY: AtomicBool = AtomicBool::new(false);
static CANCELLED: AtomicBool = AtomicBool::new(false);

#[derive(Deserialize)]
struct GithubRelease {
    tag_name: String,
    draft: bool,
    prerelease: bool,
    body: Option<String>,
    assets: Vec<GithubAsset>,
}
#[derive(Deserialize)]
struct GithubAsset {
    name: String,
    browser_download_url: String,
    size: u64,
    digest: Option<String>,
}
#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CastRelease {
    tag: String,
    name: String,
    size: u64,
    notes: String,
    #[serde(skip)]
    digest: String,
    #[serde(skip)]
    url: String,
}
#[derive(Serialize)]
pub struct CheckResult {
    current: &'static str,
    release: Option<CastRelease>,
}

fn version(raw: &str) -> Option<[u32; 3]> {
    let mut parts = raw.strip_prefix('v').unwrap_or(raw).split('.');
    let mut out = [0; 3];
    for slot in &mut out {
        let p = parts.next()?;
        if p.is_empty() || p.len() > 6 || !p.bytes().all(|b| b.is_ascii_digit()) { return None; }
        *slot = p.parse().ok()?;
    }
    if parts.next().is_some() { return None; }
    Some(out)
}

fn allowed(url: &reqwest::Url) -> bool {
    url.scheme() == "https" && url.username().is_empty() && url.password().is_none()
        && url.port_or_known_default() == Some(443)
        && matches!(url.host_str(), Some("github.com" | "api.github.com" |
            "objects.githubusercontent.com" | "release-assets.githubusercontent.com" |
            "github-releases.githubusercontent.com"))
}

fn client() -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .user_agent("OpalCast-Windows")
        .connect_timeout(std::time::Duration::from_secs(15))
        .timeout(std::time::Duration::from_secs(900))
        .redirect(reqwest::redirect::Policy::custom(|a| {
            if a.previous().len() < 6 && allowed(a.url()) { a.follow() } else { a.error("Untrusted redirect") }
        }))
        .build().map_err(|e| e.to_string())
}

fn select(releases: Vec<GithubRelease>, current: &str) -> Option<CastRelease> {
    let mut best_version = version(current)?;
    let mut best = None;
    for release in releases {
        if release.draft || release.prerelease { continue; }
        let Some(v) = version(&release.tag_name) else { continue };
        if v <= best_version { continue; }
        let name = format!("OpalCast_{}-windows-x64-setup.exe", release.tag_name);
        let url = format!("{ROOT}{}/{name}", release.tag_name);
        for asset in release.assets {
            if asset.name != name || asset.browser_download_url != url || asset.size == 0 || asset.size > MAX_BYTES { continue; }
            let Some(digest) = asset.digest.as_deref().and_then(|s| s.strip_prefix("sha256:")) else { continue };
            if digest.len() != 64 || !digest.bytes().all(|b| b.is_ascii_hexdigit()) { continue; }
            best = Some(CastRelease {
                tag: release.tag_name.clone(), name: name.clone(), size: asset.size,
                notes: release.body.as_deref().unwrap_or("").chars().take(4000).collect(),
                digest: digest.to_ascii_lowercase(), url: url.clone(),
            });
            best_version = v;
            break;
        }
    }
    best
}

async fn latest(client: &reqwest::Client) -> Result<Option<CastRelease>, String> {
    let response = client.get(API).send().await.map_err(|e| e.to_string())?
        .error_for_status().map_err(|e| e.to_string())?;
    let data: Vec<GithubRelease> = response.json().await.map_err(|e| e.to_string())?;
    Ok(select(data, env!("CARGO_PKG_VERSION")))
}

fn require_main(window: &tauri::WebviewWindow) -> Result<(), String> {
    if window.label() != "main" || std::env::consts::ARCH != "x86_64" {
        return Err("Unsupported update target".into());
    }
    Ok(())
}

#[tauri::command]
pub async fn cast_check_update(window: tauri::WebviewWindow) -> Result<CheckResult, String> {
    require_main(&window)?;
    let release = latest(&client()?).await?;
    Ok(CheckResult { current: env!("CARGO_PKG_VERSION"), release })
}

struct BusyGuard;
impl Drop for BusyGuard {
    fn drop(&mut self) { BUSY.store(false, Ordering::Release); }
}

#[tauri::command]
pub fn cast_cancel_update(window: tauri::WebviewWindow) -> Result<(), String> {
    require_main(&window)?;
    CANCELLED.store(true, Ordering::Release);
    Ok(())
}

#[tauri::command]
pub async fn cast_download_update(window: tauri::WebviewWindow, tag: String) -> Result<String, String> {
    require_main(&window)?;
    if BUSY.compare_exchange(false, true, Ordering::AcqRel, Ordering::Relaxed).is_err() {
        return Err("Update download already running".into());
    }
    let _guard = BusyGuard;
    CANCELLED.store(false, Ordering::Release);
    let client = client()?;
    // Never accept a download URL or local path from the frontend.
    let release = latest(&client).await?.filter(|r| r.tag == tag)
        .ok_or("Release changed; check again")?;
    let dir = window.app_handle().path().download_dir().map_err(|e| e.to_string())?;
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let nonce = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH)
        .map_err(|e| e.to_string())?.as_nanos();
    let partial = dir.join(format!(".OpalCast-{nonce}.part"));
    let target = dir.join(&release.name);
    let target = if target.exists() { dir.join(format!("OpalCast-{}-{nonce}-setup.exe", release.tag)) } else { target };
    let result: Result<(), String> = async {
        let mut file = std::fs::OpenOptions::new().write(true).create_new(true).open(&partial).map_err(|e| e.to_string())?;
        let mut response = client.get(&release.url).send().await.map_err(|e| e.to_string())?
            .error_for_status().map_err(|e| e.to_string())?;
        let mut hasher = Sha256::new();
        let mut total = 0u64;
        let mut last = 101;
        while let Some(chunk) = response.chunk().await.map_err(|e| e.to_string())? {
            if CANCELLED.load(Ordering::Acquire) { return Err("Cancelled".into()); }
            total += chunk.len() as u64;
            if total > release.size { return Err("Unexpected download size".into()); }
            hasher.update(&chunk);
            file.write_all(&chunk).map_err(|e| e.to_string())?;
            let percent = total * 100 / release.size;
            if percent != last {
                last = percent;
                let _ = window.emit("opalcast:update-progress", percent);
            }
        }
        if CANCELLED.load(Ordering::Acquire) { return Err("Cancelled".into()); }
        if total != release.size || format!("{:x}", hasher.finalize()) != release.digest {
            return Err("Download integrity verification failed".into());
        }
        file.sync_all().map_err(|e| e.to_string())?;
        drop(file);
        std::fs::rename(&partial, &target).map_err(|e| e.to_string())
    }.await;
    if result.is_err() { let _ = std::fs::remove_file(&partial); }
    result?;
    Ok(target.to_string_lossy().into_owned())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn numeric_versions_and_stable_tags_only() {
        assert!(version("v1.0.10") > version("1.0.9"));
        assert_eq!(version("1.0.36-r1"), None);
        assert_eq!(version("v1.0.36/"), None);
        assert_eq!(version("v1.0.36"), Some([1, 0, 36]));
    }
}
