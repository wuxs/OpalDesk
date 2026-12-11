// Presentation adapters only. Discovery and transport keep ownership of every action.
export function deviceChoiceKey(row) {
  const {workspaceFingerprint: fp, workspaceRoute: route} = row.dataset;
  return fp ? 'fp:' + fp : JSON.stringify([row.closest('[id]')?.id, route]);
}
export function trustedFileIdentity(row, selection) {
  return row?.dataset.workspaceTrusted === 'true' &&
    row.closest('[id]')?.id === selection.listId &&
    row.dataset.workspaceRoute === selection.route &&
    row.dataset.workspaceFingerprint === selection.fingerprint &&
    /^[a-f0-9]{64}$/.test(selection.fingerprint || '') ? selection.fingerprint : '';
}

// Require the current native TLS tunnel's verified leaf, the authenticated
// background entry, and its exact file client. A peer-reported ID, USB serial,
// cached endpoint or active desktop session is not a substitute.
export function verifiedLobbyFileRoutes(entries, routes) {
  return routes.filter(route => entries.some(entry =>
    entry.authenticated && entry.fileClient === route.client &&
    /^[a-f0-9]{64}$/.test(entry.lobbyVerifiedFingerprint || '') &&
    entry.lobbyVerifiedFingerprint === route.fingerprint));
}

export function chooseDeviceRows(rows, selected) {
  const choices = new Map();
  for (const row of rows) {
    const key = deviceChoiceKey(row);
    if (!choices.has(key) || row === selected) choices.set(key, row);
  }
  return choices;
}

export function chooseFileRoute(fingerprint, routes) {
  if (!/^[a-f0-9]{64}$/.test(fingerprint || '')) return null;
  return routes.find(route => route.fingerprint?.toLowerCase() === fingerprint && route.isOnline()) || null;
}

let getFiles, openFiles, selectedFingerprint;
export function configureDeviceFiles(getRoutes, open) {
  getFiles = getRoutes;
  openFiles = open;
}
export function showDeviceFileAccess(fingerprint) {
  selectedFingerprint = fingerprint;
  refreshDeviceFileAccess();
}
export function refreshDeviceFileAccess() {
  if (typeof document === 'undefined' || selectedFingerprint === undefined) return;
  const button = document.getElementById('workspaceFilesAction');
  const hint = document.getElementById('workspaceFilesHint');
  if (!button || !hint) return;
  const enabled = Boolean(selectedFingerprint && chooseFileRoute(selectedFingerprint, getFiles?.() || []));
  button.disabled = !enabled;
  hint.hidden = enabled;
  const pick = document.getElementById('workspaceChooseBackground');
  if (pick) pick.hidden = enabled;
}
export function openSelectedDeviceFiles() {
  const route = chooseFileRoute(selectedFingerprint, getFiles?.() || []);
  if (route) return openFiles?.(route);
  refreshDeviceFileAccess();
}

export function selectionFromRow(row) {
  return {route:row.dataset.workspaceRoute, listId:row.closest('[id]')?.id,
    title:row.dataset.workspaceTitle, subtitle:row.dataset.workspaceSubtitle,
    fingerprint:row.dataset.workspaceFingerprint};
}

export function updatePickerRail(rail, rows, selected, select) {
  const choices = chooseDeviceRows(rows, selected);
  const key = selected && deviceChoiceKey(selected);
  // Lookup by immutable device key, never keep a detached discovery row alive.
  const signature = JSON.stringify([...choices].map(([k,r]) => [k, r.dataset.workspaceTitle, r.dataset.workspaceRoute, r === selected]));
  if (rail.dataset.signature === signature) return;
  rail.dataset.signature = signature;
  const focused = rail.contains(document.activeElement) ? document.activeElement.dataset.choice : null;
  const buttons = [...choices].map(([choice,row]) => {
    const button = document.createElement('button');
    button.type = 'button';
    button.dataset.choice = choice;
    button.textContent = row.dataset.workspaceTitle;
    if (choice === key) button.setAttribute('aria-current', 'true');
    button.addEventListener('click', () => select(choice));
    return button;
  });
  rail.replaceChildren(...buttons);
  if (focused) (buttons.find(el => el.dataset.choice === focused) || document.getElementById('workspaceDeviceBack'))?.focus({preventScroll:true});
}
