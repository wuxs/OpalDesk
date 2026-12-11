import { getActiveLocale, onLocaleChange } from './i18n.js';

const invoke = window.__TAURI__?.core?.invoke;
const panel = document.getElementById('workspaceSettingsPanel');
if (invoke && panel) {
  const section = document.createElement('div');
  section.className = 'info-box';
  const heading = document.createElement('h3');
  heading.className = 'workspace-setting-heading';
  const version = document.createElement('p');
  const status = document.createElement('p');
  status.setAttribute('role', 'status');
  const notes = document.createElement('p');
  notes.style.whiteSpace = 'pre-wrap';
  const check = document.createElement('button');
  const download = document.createElement('button');
  const cancel = document.createElement('button');
  const reveal = document.createElement('button');
  for (const button of [check, download, cancel, reveal]) {
    button.type = 'button';
    button.className = 'mini-btn';
  }
  download.hidden = cancel.hidden = reveal.hidden = true;
  section.append(heading, version, status, notes, check, download, cancel, reveal);
  panel.append(section);
  const tr = (zh, en) => getActiveLocale() === 'zh-CN' ? zh : en;
  let release = null, path = null, busy = false;
  const labels = () => {
    heading.textContent = tr('软件更新', 'Software Update');
    check.textContent = tr('检查更新', 'Check for updates');
    download.textContent = tr('下载更新', 'Download update');
    cancel.textContent = tr('取消', 'Cancel');
    reveal.textContent = tr('打开下载位置', 'Show in Explorer');
  };
  labels();
  onLocaleChange(labels);
  check.onclick = async () => {
    if (busy) return;
    busy = check.disabled = true;
    release = null;
    download.hidden = true;
    notes.textContent = '';
    status.textContent = tr('正在检查…', 'Checking…');
    try {
      const result = await invoke('cast_check_update');
      version.textContent = 'OpalCast ' + result.current;
      release = result.release;
      if (release) {
        status.textContent = result.current + ' → ' + release.tag + ' · ' + (release.size / 1048576).toFixed(1) + ' MB';
        notes.textContent = release.notes;
        download.hidden = false;
      } else {
        status.textContent = tr('未找到适用的新稳定版本。', 'No newer compatible stable release.');
      }
    } catch (error) {
      status.textContent = tr('检查失败：', 'Check failed: ') + String(error);
    } finally {
      busy = check.disabled = false;
    }
  };
  download.onclick = async () => {
    if (busy || !release) return;
    busy = check.disabled = download.disabled = true;
    cancel.hidden = false;
    reveal.hidden = true;
    path = null;
    status.textContent = tr('正在下载并校验…', 'Downloading and verifying…');
    let unlisten;
    try {
      unlisten = await window.__TAURI__.event.listen('opalcast:update-progress', event => {
        status.textContent = tr('下载中 ', 'Downloading ') + event.payload + '%';
      });
      path = await invoke('cast_download_update', { tag: release.tag });
      reveal.hidden = false;
      status.textContent = tr('校验通过。请结束投屏后运行下载的安装包。', 'Verified. End casting before running the downloaded installer.');
    } catch (error) {
      status.textContent = tr('下载未完成：', 'Download not completed: ') + String(error);
    } finally {
      if (unlisten) unlisten();
      busy = check.disabled = download.disabled = false;
      cancel.hidden = true;
    }
  };
  cancel.onclick = () => invoke('cast_cancel_update').catch(() => {});
  reveal.onclick = () => {
    if (path) invoke('reveal_in_explorer', { path }).catch(error => { status.textContent = String(error); });
  };
}
