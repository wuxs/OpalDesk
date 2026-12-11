// Serialize acquisition across same-origin windows. Every media socket holds a
// shared target-specific lease until it closes; different targets cannot overlap.
// Companion and app-catalog sockets never use this gate.
const GUARD = 'opalcast.media.guard.v1';
const PREFIX = 'opalcast.media.target.v1:';

export function mediaTargetKey(host, port, isUsb = false) {
  return (isUsb ? 'usb:' : 'wifi:') +
    JSON.stringify([String(host || '').trim().replace(/^\[|\]$/g, '').toLowerCase(), Number(port)]);
}

export async function acquireMediaTarget(key, locks = globalThis.navigator?.locks) {
  // In browsers without Web Locks the parent controller's window check is
  // still active. Native and macOS controllers also enforce their own gate.
  if (!locks?.request || !locks?.query) return () => {};
  try {
    return await locks.request(GUARD, { mode: 'exclusive' }, async () => {
      const name = PREFIX + key;
      const snapshot = await locks.query();
      if (snapshot.held.some(lock => lock.name.startsWith(PREFIX) && lock.name !== name)) return null;
      return new Promise(resolve => {
        locks.request(name, { mode: 'shared', ifAvailable: true }, lock => {
          if (!lock) { resolve(null); return; }
          return new Promise(release => resolve(release));
        }).catch(() => resolve(null));
      });
    });
  } catch {
    // A supported but inaccessible lock service must fail closed.
    return null;
  }
}
