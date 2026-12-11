import test from 'node:test';
import assert from 'node:assert/strict';
import { acquireMediaTarget, mediaTargetKey } from '../js/cast_target_gate.js';

// A deterministic fake lock service with the Web Locks held/query semantics.
class LockService {
  held = [];
  guard = Promise.resolve();
  async query() { return { held: this.held.slice(), pending: [] }; }
  request(name, options, callback) {
    const run = async () => {
      const record = { name, mode: options.mode };
      this.held.push(record);
      try { return await callback(record); }
      finally { this.held.splice(this.held.indexOf(record), 1); }
    };
    if (options.mode === 'shared') return run();
    const result = this.guard.then(run);
    this.guard = result.catch(() => {});
    return result;
  }
}

test('media target acquisition is serialized and independent of number of windows', async () => {
  const locks = new LockService();
  const a = mediaTargetKey('A.local', 19878);
  const b = mediaTargetKey('b.local', 19878);
  const [first, rejected] = await Promise.all([
    acquireMediaTarget(a, locks), acquireMediaTarget(b, locks),
  ]);
  assert.equal(typeof first, 'function');
  assert.equal(rejected, null);
  const sameDevice = await acquireMediaTarget(a, locks);
  assert.equal(typeof sameDevice, 'function');
  first();
  assert.equal(await acquireMediaTarget(b, locks), null);
  sameDevice();
  const next = await acquireMediaTarget(b, locks);
  assert.equal(typeof next, 'function');
  next();
});

test('different USB forwards and IPv6 endpoints cannot share the same media key', () => {
  assert.notEqual(mediaTargetKey('127.0.0.1', 1234, true), mediaTargetKey('127.0.0.1', 1235, true));
  assert.equal(mediaTargetKey('[FE80::1]', 19878), mediaTargetKey('fe80::1', 19878));
  assert.notEqual(mediaTargetKey('127.0.0.1', 19878, true), mediaTargetKey('127.0.0.1', 19878, false));
});
