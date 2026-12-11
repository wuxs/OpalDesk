// Local workspace UI. No protocol or remote input changes.
import {t} from './i18n.js';
import {chooseDeviceRows, selectionFromRow, updatePickerRail, showDeviceFileAccess, openSelectedDeviceFiles, trustedFileIdentity} from './device_lobby.js';
export function matchesWorkspaceQuery(text, query) {
  const terms = String(query ?? '').trim().toLocaleLowerCase().split(/\s+/).filter(Boolean);
  const normalized = String(text ?? '').toLocaleLowerCase();
  return terms.every(term => normalized.includes(term));
}
export function nextDirectionalIndex(rects, current, direction) {
  if (!rects.length) return -1;
  if (current < 0 || current >= rects.length) return 0;
  const origin = rects[current];
  let best = current, score = Infinity;
  for (let i = 0; i < rects.length; i++) {
    if (i === current) continue;
    const dx = rects[i].x - origin.x, dy = rects[i].y - origin.y;
    const forward = direction === 'left' ? -dx : direction === 'right' ? dx : direction === 'up' ? -dy : dy;
    if (forward <= 1) continue;
    const across = direction === 'left' || direction === 'right' ? Math.abs(dy) : Math.abs(dx);
    const cost = forward + 2 * across;
    if (cost < score) { best = i; score = cost; }
  }
  return best;
}
let activeWorkspace = null;
// Native dialogs own Tab/Escape. Each independent device file window handles
// its own shortcuts; capture-phase lobby shortcuts must not run first.
export function ownsLocalWorkspaceInput(target) {
  return !!target?.closest?.('dialog[open],.fm-device-workspace');
}
export const workspaceModalClose = new Map([
  ['tofuModalOverlay','tofuRejectBtn'], ['lobbyAppsModalOverlay','closeLobbyAppsModalBtn'],
  ['reloadStandaloneModalOverlay','reloadCancelBtn'], ['feedbackModalOverlay','fbCancelBtn'],
  ['fileManagerOverlay','closeFileManagerBtn'], ['fmPreviewOverlay','fmPreviewCloseBtn'],
  ['dialerModalOverlay','closeDialerModalBtn'],
]);
export function syncWorkspaceModals(stack, doc, visible, candidatesIn, close = workspaceModalClose) {
  // Opening/closing a legacy overlay asynchronously must not move focus out
  // of a native dialog or a different device's file window.
  const leaveFocus = ownsLocalWorkspaceInput(doc.activeElement);
  for (let i = stack.length - 1; i >= 0; i--) {
    const item = stack[i];
    if (visible(item.element)) continue;
    const wasTop = i === stack.length - 1;
    stack.splice(i, 1);
    if (!leaveFocus && wasTop && visible(item.previous)) item.previous.focus({preventScroll:true});
  }
  for (const [id, closeId] of close) {
    const element = doc.getElementById(id);
    if (!visible(element) || stack.some(item => item.element === element)) continue;
    stack.push({element, previous:leaveFocus ? null : doc.activeElement});
    element.setAttribute('role','dialog');
    element.setAttribute('aria-modal','true');
    if (!leaveFocus) (doc.getElementById(closeId) || candidatesIn(element)[0])?.focus({preventScroll:true});
  }
  const top = stack.at(-1)?.element;
  if (!leaveFocus && top && !top.contains(doc.activeElement)) candidatesIn(top)[0]?.focus({preventScroll:true});
}
export function verifiedWorkspaceFingerprint(value) {
  const fingerprint = String(value || '').trim().replace(/:/g, '').toLowerCase();
  return /^[a-f0-9]{64}$/.test(fingerprint) ? fingerprint : '';
}
export function workspaceRouteKey(transport, host, port = 19878, serial = '') {
  return transport === 'usb' ? 'usb:' + serial : String(host).trim() + ':' + port;
}
export function captureDeviceFocus(list) {
  const focused = list.contains(document.activeElement) ? document.activeElement : null;
  const row = focused?.closest('[data-workspace-route]');
  return row ? { route: row.dataset.workspaceRoute, action: focused.dataset.workspaceAction } : null;
}
export function restoreDeviceFocus(list, state) {
  if (!state || document.activeElement !== document.body) return;
  const row = [...list.querySelectorAll('[data-workspace-route]')].find(el => el.dataset.workspaceRoute === state.route);
  const target = row && [...row.querySelectorAll('[data-workspace-action]')].find(el => el.dataset.workspaceAction === state.action && !el.disabled);
  (target || document.getElementById('workspaceDeviceSearch'))?.focus({preventScroll:true});
}
function availableRouteRows() {
  return [...document.querySelectorAll('#workspaceHome [data-workspace-route]')].filter(row => {
    for (let node = row; node && node.id !== 'workspaceHome'; node = node.parentElement) if (node.hidden) return false;
    return true;
  });
}
function matchesSelection(row, selection) {
  if (selection.fingerprint) return row.dataset.workspaceFingerprint === selection.fingerprint;
  return row.dataset.workspaceRoute === selection.route && row.closest('[id]')?.id === selection.listId;
}
function currentRoute(selection) {
  return availableRouteRows().find(row => row.dataset.workspaceRoute === selection.route &&
    row.closest('[id]')?.id === selection.listId && matchesSelection(row, selection)) || null;
}
function deviceRoutes(selection) {
  const rows = availableRouteRows().filter(row => matchesSelection(row, selection));
  // Two different discovery sources may report the same endpoint. Prefer the selected live source.
  const preferred = currentRoute(selection);
  const routes = new Map();
  if (preferred) routes.set(preferred.dataset.workspaceRoute, preferred);
  for (const row of rows) if (!routes.has(row.dataset.workspaceRoute)) routes.set(row.dataset.workspaceRoute, row);
  return [...routes.values()];
}
function showWorkspace(selection, focus = false) {
  activeWorkspace = selection;
  const page = document.getElementById('workspaceDevicePage');
  const home = document.getElementById('workspaceHome');
  if (!page || !home) return;
  const rows = deviceRoutes(selection);
  const row = currentRoute(selection) || rows[0];
  home.hidden = true;
  page.hidden = false;
  document.getElementById('workspaceDeviceTitle').textContent = selection.title;
  document.getElementById('workspaceDeviceSubtitle').textContent = row?.dataset.workspaceSubtitle || selection.subtitle;
  const actionsEl = document.getElementById('workspaceDeviceActions');
  const status = document.getElementById('workspaceDeviceUnavailable');
  status.hidden = rows.some(routeRow => routeRow.closest('[id]')?.id !== 'recentDevicesList');
  status.textContent = t(rows.length ? 'workspace.savedRoute' : 'workspace.lostRoute');
  updatePickerRail(document.getElementById('workspaceDeviceRail'), availableRouteRows(), row, choice => {
    if (!activeWorkspace) return;
    const live = chooseDeviceRows(availableRouteRows(), currentRoute(activeWorkspace)).get(choice);
    if (live) showWorkspace(selectionFromRow(live), true);
  });
  const pick = document.getElementById('workspaceRouteSelect');
  const routesSignature = JSON.stringify(rows.map(r => r.dataset.workspaceRoute));
  if (pick.dataset.signature !== routesSignature) {
    pick.dataset.signature = routesSignature;
    pick.replaceChildren(...rows.map(r => new Option(r.dataset.workspaceRoute, r.dataset.workspaceRoute)));
  }
  if (row) pick.value = row.dataset.workspaceRoute;
  document.getElementById('workspaceRouteField').hidden = rows.length < 2;
  const busy = !!document.getElementById('connectCastBtn')?.disabled;
  const appSlot = document.getElementById('workspaceAppAction');
  for (const [action, slot] of [['cast',actionsEl], ['apps',appSlot]]) {
    const src = row?.querySelector('[data-workspace-action="' + action + '"]');
    const old = slot.firstElementChild;
    if (!src) {
      if (old === document.activeElement && old) document.getElementById('workspaceDeviceBack')?.focus();
      if (old) slot.replaceChildren();
      continue;
    }
    const button = old || document.createElement('button');
    button.type = 'button';
    button.className = action === 'cast' ? 'primary-btn compact' : 'mini-btn';
    button.dataset.workspaceAction = action;
    button.textContent = t(action === 'cast' ? 'workspace.castAction' : 'workspace.appsAction');
    button.disabled = src.disabled || busy;
    if (!old) {
      button.addEventListener('click', () => {
        if (!activeWorkspace || document.getElementById('connectCastBtn')?.disabled) return;
        const selected = deviceRoutes(activeWorkspace)[0];
        const target = selected?.querySelector('[data-workspace-action="' + action + '"]');
        if (target && !target.disabled) target.click();
        else refreshWorkspaceSelection();
      });
      slot.append(button);
    }
  }
  // Only the native trusted-device list supplies a preverified identity;
  // discovery advertisements and browser recent addresses cannot authorize files.
  showDeviceFileAccess(trustedFileIdentity(row, selection));
  const history = document.getElementById('standaloneHistorySection');
  const historySlot = document.getElementById('workspaceDeviceHistory');
  if (history && historySlot && history.parentElement !== historySlot) historySlot.append(history);
  filterWorkspaceHistory();
  if (focus) document.getElementById('workspaceDeviceTitle')?.focus({preventScroll:false});

}
export function historyMatchesDevice(entry, target) {
  if (!target) return false;
  const left = verifiedWorkspaceFingerprint(entry.certFingerprint);
  const right = verifiedWorkspaceFingerprint(target.certFingerprint || target.fingerprint);
  if (left && right) return left === right;
  return Boolean(entry.deviceKey && entry.deviceKey === (target.deviceKey || target.route));
}
export function resolveWorkspaceHistoryTarget(entry) {
  if (typeof document === 'undefined' || entry.transport === 'usb') return {};
  const fingerprint = verifiedWorkspaceFingerprint(entry.certFingerprint);
  if (!fingerprint) return {};
  const matches = availableRouteRows().filter(row => row.dataset.workspaceFingerprint === fingerprint && !row.dataset.workspaceRoute.startsWith('usb:'));
  const row = matches.find(row => row.closest('[id]')?.id !== 'recentDevicesList') || matches[0];
  if (!row) return {};
  const route = row.dataset.workspaceRoute;
  const end = route.lastIndexOf(':');
  const port = Number(route.slice(end + 1));
  if (end < 1 || !Number.isInteger(port) || port < 1 || port > 65535) return {};
  return {host: route.slice(0, end), port, certFingerprint: fingerprint};
}
export function captureWorkspaceFocus() {
  if (typeof document === 'undefined') return null;
  const focused = document.activeElement;
  const row = focused?.closest('[data-workspace-focus-key]');
  const parent = row?.closest('[id]');
  if (!row || !parent) return null;
  const controls = row.matches('button') ? [row] : [...row.querySelectorAll('button,input,select,a[href]')];
  return {rootId: parent.id, key: row.dataset.workspaceFocusKey, index: controls.indexOf(focused)};
}
export function restoreWorkspaceFocus(state) {
  if (!state || typeof document === 'undefined' || document.activeElement !== document.body) return;
  const root = document.getElementById(state.rootId);
  const row = [...(root?.querySelectorAll('[data-workspace-focus-key]') || [])].find(el => el.dataset.workspaceFocusKey === state.key && !el.closest('[hidden],.workspace-filtered'));
  const controls = row?.matches('button') ? [row] : [...(row?.querySelectorAll('button,input,select,a[href]') || [])];
  const target = controls[state.index];
  if (target && !target.disabled && target.getClientRects().length) target.focus({preventScroll:true});
  else root?.closest('.stage-overlay')?.querySelector('button:not([disabled])')?.focus({preventScroll:true});
}
function filterWorkspaceHistory() {
  const history = document.getElementById('standaloneHistoryList');
  if (!history) return;
  for (const card of history.querySelectorAll('[data-history-device]')) {
    const matches = !activeWorkspace || historyMatchesDevice({deviceKey:card.dataset.historyDevice,certFingerprint:card.dataset.historyFingerprint},activeWorkspace);
    card.classList.toggle('workspace-filtered', !matches);
  }
  const empty = document.getElementById('workspaceHistoryEmpty');
  if (empty) empty.hidden = !activeWorkspace || !!history.querySelector('[data-history-device]:not(.workspace-filtered)');
  document.getElementById('standaloneHistorySection')?.classList.toggle('workspace-scoped-history', Boolean(activeWorkspace));
}
export function refreshWorkspaceSelection() {
  if (activeWorkspace) showWorkspace(activeWorkspace);
}
export function attachDeviceWorkspace(row, title, subtitle, actions, label, route, listId, fingerprint = '', trustedRecord = false) {
  if (!route || !listId || row.dataset.workspaceRoute) return;
  row.dataset.workspaceRoute = route;
  row.dataset.workspaceFingerprint = verifiedWorkspaceFingerprint(fingerprint);
  row.dataset.workspaceTrusted = String(trustedRecord);
  row.dataset.workspaceSubtitle = subtitle;
  row.dataset.workspaceTitle = title;
  for (const [role, action] of Object.entries(actions)) {
    action.dataset.workspaceAction = role;
    action.hidden = true;
  }
  const detail = document.createElement('button');
  detail.type = 'button';
  detail.className = 'mini-btn workspace-detail-btn';
  const name = document.createElement('strong'), address = document.createElement('small');
  name.textContent = title;
  address.textContent = subtitle;
  detail.append(name, address);
  detail.setAttribute('aria-label', t('workspace.selectDevice', {name:title}));
  detail.title = label;
  detail.dataset.workspaceAction = 'details';
  detail.addEventListener('click', () => showWorkspace({route, listId, title, subtitle, fingerprint: row.dataset.workspaceFingerprint}, true));
  row.append(detail);
}
function install() {
  const $ = id => document.getElementById(id);
  const lobby = $('lobbyView'), stage = $('stageView');
  if (!lobby || !stage) return;
  const deviceSearch = $('workspaceDeviceSearch'), settingsSearch = $('workspaceSettingsSearch');
  const feedback = $('workspaceConnectionFeedback');
  for (const id of ['castTrustBox', 'castErrorBox']) { const box = $(id); if (box && feedback) feedback.append(box); }
  const connectBtn = $('connectCastBtn');
  if (connectBtn) new MutationObserver(() => refreshWorkspaceSelection()).observe(connectBtn, {attributes:true,attributeFilter:['disabled']});
  const closeWorkspace = () => {
    const old = activeWorkspace;
    activeWorkspace = null;
    showDeviceFileAccess(undefined);
    $('workspaceDevicePage').hidden = true;
    $('workspaceHome').hidden = false;
    const history = $('standaloneHistorySection');
    const slot = $('workspaceHistoryHome');
    if (history && slot) slot.append(history);
    filterWorkspaceHistory();
    filterDevices();
    const row = old && currentRoute(old);
    (row?.querySelector('[data-workspace-action="details"]') || deviceSearch)?.focus();
  };
  $('workspaceDeviceBack')?.addEventListener('click', closeWorkspace);
  $('workspaceRouteSelect')?.addEventListener('change', event => {
    if (!activeWorkspace) return;
    const row = deviceRoutes(activeWorkspace).find(r => r.dataset.workspaceRoute === event.target.value);
    if (row) showWorkspace(selectionFromRow(row));
  });
  $('workspaceFilesAction')?.addEventListener('click', openSelectedDeviceFiles);
  $('workspaceChooseBackground')?.addEventListener('click', () => {
    closeWorkspace();
    const chooser = $('companionDeviceSelect');
    (chooser && !chooser.hidden ? chooser : $('companionConnectBtn'))?.focus();
  });
  const historyList = $('standaloneHistoryList');
  if (historyList) new MutationObserver(filterWorkspaceHistory).observe(historyList, {childList:true});
  const layout = $('workspaceLayoutSelect');
  try { layout.value = localStorage.getItem('opalcast.workspace.layout') || 'grid'; } catch {}
  const applyLayout = () => {
    const mode = ['list','grid','large'].includes(layout.value) ? layout.value : 'grid';
    $('workspaceHome').dataset.layout = mode;
    try { localStorage.setItem('opalcast.workspace.layout', mode); } catch {}
  };
  layout?.addEventListener('change', applyLayout);
  if (layout) applyLayout();
  const settingsPanel = $('workspaceSettingsPanel'), settingsButton = $('workspaceSettingsBtn');
  const deviceLists = ['desktopMdnsList', 'desktopAdbList', 'usbTetherList', 'desktopUsbTetherList', 'recentDevicesList', 'bleNearbyList']
    .map($).filter(Boolean);
  const filterDevices = () => {
    let matches = 0;
    for (const list of deviceLists) for (const row of list.children) {
      if (!row.matches('button') && !row.querySelector('button')) continue;
      const matched = matchesWorkspaceQuery(row.textContent, deviceSearch.value);
      row.classList.toggle('workspace-filtered', !matched);
      if (matched && !list.closest('[hidden]')) matches++;
    }
    $('workspaceSearchEmpty').hidden = !deviceSearch.value.trim() || matches > 0;
  };
  deviceSearch?.addEventListener('input', filterDevices);
  for (const id of ['modeWifiBtn','modeUsbBtn']) $(id)?.addEventListener('click', () => queueMicrotask(filterDevices));
  const observer = new MutationObserver(() => {
    if (!activeWorkspace) filterDevices();
    else refreshWorkspaceSelection();
  });
  for (const list of deviceLists) observer.observe(list, {childList:true, subtree:true, characterData:true, attributes:true, attributeFilter:['hidden']});
  for (const id of ['desktopMdnsSection','desktopUsbSection','recentDevicesWrap','paneCast']) if ($(id)) observer.observe($(id), {attributes:true,attributeFilter:['hidden']});
  const settingsSlot = $('workspaceSettingsSlot');
  if (settingsSlot && settingsPanel) {
    settingsSlot.append(settingsPanel);
    settingsPanel.hidden = false;
  }
  settingsButton?.addEventListener('click', () => {
    $('tabSettingsBtn')?.click();
    settingsSearch?.focus();
  });
  const tray = $('hideToTrayRow'), desktopHeading = $('workspaceDesktopSettingsHeading');
  if (tray && desktopHeading) {
    const sync = () => { desktopHeading.hidden = tray.hidden; };
    new MutationObserver(sync).observe(tray, {attributes:true,attributeFilter:['hidden']});
    sync();
  }
  settingsSearch?.addEventListener('input', () => {
    let matches = 0;
    for (const heading of settingsPanel.querySelectorAll('.workspace-setting-heading')) {
      let visible = 0;
      const content = heading.nextElementSibling;
      const rows = content?.matches('.form-grid') ? [...content.querySelectorAll(':scope > .field')] : content ? [content] : [];
      for (const row of rows) {
        const matched = matchesWorkspaceQuery(heading.textContent + ' ' + row.textContent, settingsSearch.value);
        row.classList.toggle('workspace-filtered', !matched);
        if (matched && !row.hidden) visible++;
      }
      heading.classList.toggle('workspace-filtered', !visible);
      matches += visible;
    }
    $('workspaceSettingsEmpty').hidden = !settingsSearch.value.trim() || matches > 0;
  });
  const toolbar = $('stageToolbar'), more = $('tbMoreControlsBtn'), toolbarActions = toolbar?.querySelector('.tb-actions');
  const secondary = ['tbPinBtn','tbStandalonePrefsGroup','tbBlackoutBtn','tbFilesBtn','tbDialerBtn','tbScreenshotBtn','tbRecordBtn','tbStatsBtn','tbMicBtn','tbCameraBtn'].map($).filter(Boolean);
  for (const control of secondary) { control.classList.add('workspace-secondary-control'); toolbarActions?.append(control); }
  const setMore = expanded => {
    toolbar?.classList.toggle('workspace-controls-expanded', expanded);
    more?.setAttribute('aria-expanded', String(expanded));
    if (!expanded && secondary.some(control => control.contains(document.activeElement))) more?.focus();
  };
  more?.addEventListener('click', () => {
    setMore(more.getAttribute('aria-expanded') !== 'true');
    toolbarActions?.scrollIntoView({block:'nearest', inline:'nearest'});
  });
  new MutationObserver(() => { if (stage.hidden) setMore(false); }).observe(stage, {attributes:true,attributeFilter:['hidden']});
  const stats = $('workspaceStatsHud'), statsText = $('workspaceStatsText'), statsButton = $('tbStatsBtn');
  statsButton?.addEventListener('click', () => {
    stats.hidden = !stats.hidden;
    statsButton.setAttribute('aria-pressed', String(!stats.hidden));
    statsText.textContent = $('stageTelemetry').textContent;
  });
  new MutationObserver(() => {
    if (stage.hidden) { stats.hidden = true; statsButton.setAttribute('aria-pressed', 'false'); }
    else { statsText.textContent = ''; }
  }).observe(stage, {attributes:true, attributeFilter:['hidden']});
  const modalClose = workspaceModalClose;
  const modalStack = [];
  const visible = el => !!el && !el.closest('[hidden],.workspace-filtered') && el.getClientRects().length > 0;
  const candidatesIn = root => [...root.querySelectorAll('button,input,textarea,select,a[href],summary')].filter(el => !el.disabled && visible(el));
  const activeModal = () => modalStack.at(-1)?.element || null;
  const candidates = () => candidatesIn(activeModal() || lobby);
  const syncModalStack = () => syncWorkspaceModals(modalStack, document, visible, candidatesIn);
  document.addEventListener('close', event => {
    if (event.target.matches?.('dialog')) syncModalStack();
  }, true);
  const modalObserver = new MutationObserver(syncModalStack);
  for (const id of modalClose.keys()) if ($(id)) modalObserver.observe($(id),{attributes:true,attributeFilter:['hidden']});
  const goBack = () => {
    const modal = activeModal();
    if (modal) { $(modalClose.get(modal.id))?.click(); return true; }
    if (activeWorkspace && visible($('workspaceDevicePage'))) { closeWorkspace(); return true; }
    return false;
  };
  function move(direction) {
    const list = candidates();
    const rects = list.map(el => {const r = el.getBoundingClientRect(); return {x:r.x+r.width/2,y:r.y+r.height/2};});
    const next = nextDirectionalIndex(rects, list.indexOf(document.activeElement), direction);
    if (next >= 0) list[next].focus({preventScroll:false});
  }
  document.addEventListener('keydown', event => {
    if (ownsLocalWorkspaceInput(event.target)) return;
    const modal = activeModal();
    if (lobby.hidden && !modal) return;
    if (event.key === 'Escape' && goBack()) { event.preventDefault(); event.stopImmediatePropagation(); return; }
    if (event.key === 'Tab' && modal) {
      const list = candidates();
      const index = list.indexOf(document.activeElement);
      if (list.length && (index < 0 || (event.shiftKey ? index === 0 : index === list.length - 1))) {
        event.preventDefault(); (event.shiftKey ? list.at(-1) : list[0]).focus();
      }
      return;
    }
    if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey ||
      event.target.matches('input,textarea,select,[contenteditable]')) return;
    const direction = {ArrowLeft:'left',ArrowRight:'right',ArrowUp:'up',ArrowDown:'down'}[event.key];
    if (direction) { event.preventDefault(); event.stopImmediatePropagation(); move(direction); }
  }, true);
  // Poll only while a controller is connected, the lobby is visible and the document has focus.
  let frame = 0, previous = new Set(), armed = false;
  const stop = () => { if (frame) cancelAnimationFrame(frame); frame = 0; previous.clear(); armed = false; };
  function poll() {
    frame = 0;
    if (lobby.hidden || document.hidden || !document.hasFocus()) { previous.clear(); return; }
    const pad = Array.from(navigator.getGamepads?.() || []).find(p => p?.mapping === 'standard');
    if (!pad) { previous.clear(); return; }
    const pressed = new Set([0,1,12,13,14,15].filter(i => pad.buttons[i]?.pressed));
    if (ownsLocalWorkspaceInput(document.activeElement)) {
      // Don't activate a lobby control underneath the focused local surface.
      // Require a release before routing this controller to the lobby again.
      armed = false;
      previous = pressed;
      frame = requestAnimationFrame(poll);
      return;
    }
    if (!pressed.size) armed = true;
    for (const index of pressed) if (armed && !previous.has(index)) {
      if (index === 0) {
        const target = document.activeElement;
        if (target instanceof HTMLElement && candidates().includes(target)) {
          if (target.matches('button,a[href],summary,input[type=checkbox],input[type=radio]')) target.click();
        }
      } else if (index === 1) {
        goBack();
      } else move({12:'up',13:'down',14:'left',15:'right'}[index]);
    }
    previous = pressed;
    if (!lobby.hidden) frame = requestAnimationFrame(poll);
  }
  const start = () => { if (!frame && !lobby.hidden && !document.hidden && document.hasFocus() && Array.from(navigator.getGamepads?.() || []).some(p=>p?.mapping==='standard')) frame = requestAnimationFrame(poll); };
  window.addEventListener('gamepadconnected', start);
  window.addEventListener('gamepaddisconnected', () => {stop(); start();});
  window.addEventListener('focus', start);
  window.addEventListener('blur', stop);
  document.addEventListener('visibilitychange', () => {stop(); start();});
  new MutationObserver(() => {stop(); start();}).observe(lobby,{attributes:true,attributeFilter:['hidden']});
  start();
}
if (typeof document !== 'undefined') {
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', install, {once:true});
  else install();
}
