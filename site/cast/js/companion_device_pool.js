// Device identity is immutable for the life of an entry. Endpoint aliases may
// locate that entry, but never replace a live connection or its file client.
export class CompanionDevicePool {
  constructor(limit = 8) {
    this.entries = new Map();
    this.selectedKey = '';
    this.limit = limit;
  }
  get selected() { return this.entries.get(this.selectedKey) || null; }
  list() { return Array.from(this.entries.values()); }
  contains(entry) { return Boolean(entry && this.entries.get(entry.key) === entry); }
  select(key) {
    if (!this.entries.has(key)) return false;
    const changed = this.selectedKey !== key;
    this.selectedKey = key;
    return changed;
  }
  ensure(target) {
    const fingerprint = String(target.certFingerprint || '').toLowerCase();
    const pin = /^[a-f0-9]{64}$/.test(fingerprint) ? fingerprint : '';
    const endpoint = `${String(target.host || '').toLowerCase()}:${Number(target.port || 19878)}`;
    const serial = String(target.adbSerial || '');
    const transport = target.transport === 'usb' ? 'usb' : 'wifi';
    const candidates = this.list();
    // An explicit certificate identity must never fall back to an endpoint
    // whose owner is still unknown (or has a different certificate).
    const pinned = pin && candidates.find(entry =>
      String(entry.target.certFingerprint || '').toLowerCase() === pin);
    if (pinned) return pinned;
    const aliases = candidates.filter(entry => {
      const prior = entry.target;
      if (transport !== prior.transport) return false;
      if (transport === 'usb') return serial ? prior.adbSerial === serial : !prior.adbSerial && entry.endpoint === endpoint;
      return entry.endpoint === endpoint;
    });
    if (!pin) {
      if (aliases.length > 1) return null;
      if (aliases.length === 1) return aliases[0];
    }
    if (this.entries.size >= this.limit) return null;
    const key = pin ? 'fp:' + pin : transport === 'usb' && serial ? 'adb:' + serial : transport + ':' + endpoint;
    if (this.entries.has(key)) return null;
    const entry = { key, endpoint, target: { ...target, transport }, state: 'offline',
      generation: 0, ws: null, authenticated: false, connecting: false,
      fileClient: null, pingTimer: null, handshakeTimer: null, retryTimer: null,
      pingSeq: 1n, retryAllowed: false, retryCount: 0 };
    this.entries.set(key, entry);
    if (!this.selectedKey) this.selectedKey = key;
    return entry;
  }
  remove(entry) {
    if (!this.contains(entry)) return false;
    this.entries.delete(entry.key);
    if (this.selectedKey === entry.key) this.selectedKey = this.entries.keys().next().value || '';
    return true;
  }

  resolveAuthenticatedIdentity(entry, fingerprint) {
    if (!this.contains(entry)) return null;
    const pin = String(fingerprint || '').toLowerCase();
    if (!/^[a-f0-9]{64}$/.test(pin)) return null;
    const expected = String(entry.target.certFingerprint || '').toLowerCase();
    if (expected && expected !== pin) return null;
    const duplicates = this.list().filter(other => other !== entry &&
      String(other.target.certFingerprint || '').toLowerCase() === pin);
    // Prefer the already authenticated route. Its pending file requests
    // must not migrate to the new socket, even when the physical peer matches.
    const owner = duplicates.find(other => other.authenticated && other.ws?.readyState === 1) || entry;
    entry.target.certFingerprint = pin;
    return { owner, redundant: [entry, ...duplicates].filter(other => other !== owner) };
  }

  retargetOffline(entry, target) {
    if (!this.contains(entry) || entry.connecting || entry.authenticated || entry.ws) return false;
    const previousPin = String(entry.target.certFingerprint || '').toLowerCase();
    const requestedPin = String(target.certFingerprint || '').toLowerCase();
    if (requestedPin && previousPin && requestedPin !== previousPin) return false;
    const transport = target.transport === 'usb' ? 'usb' : 'wifi';
    const port = Number(target.port || 19878);
    entry.target = { ...entry.target, ...target, transport, port,
      adbSerial: transport === 'usb' ? String(target.adbSerial || '') : '',
      certFingerprint: previousPin || requestedPin };
    entry.endpoint = `${String(target.host || '').toLowerCase()}:${port}`;
    return true;
  }
}
