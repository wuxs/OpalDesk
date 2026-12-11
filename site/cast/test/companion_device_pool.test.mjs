import test from 'node:test';
import assert from 'node:assert/strict';
import { CompanionDevicePool } from '../js/companion_device_pool.js';
import { OpalFileBrowserClient } from '../js/file_browser_client.js';
import { sendDroppedFiles } from '../js/cast_session_transport.js';

test('device pool isolates peers, selection and disconnected generations', () => {
  const pool = new CompanionDevicePool();
  const a = pool.ensure({host:'a.local', port:19878, certFingerprint:'aa'.repeat(32)});
  const b = pool.ensure({host:'b.local', port:19878, certFingerprint:'bb'.repeat(32)});
  assert.notEqual(a, b);
  a.fileClient = new OpalFileBrowserClient({sendFrame: () => true});
  b.fileClient = new OpalFileBrowserClient({sendFrame: () => true});
  assert.notEqual(a.fileClient, b.fileClient);
  assert.equal(pool.selected, a);
  pool.select(b.key);
  assert.equal(pool.selected, b);
  pool.remove(a);
  assert.equal(pool.contains(a), false);
  assert.equal(pool.contains(b), true);
  assert.equal(pool.selected, b);
  assert.notEqual(pool.ensure({host:'a.local', port:19878, certFingerprint:'aa'.repeat(32)}), a);
});

test('certificate identity aliases deduplicate and USB serials remain separate', () => {
  const pool = new CompanionDevicePool();
  const first = pool.ensure({host:'a.local', certFingerprint:'aa'.repeat(32)});
  assert.equal(pool.ensure({host:'10.0.0.2', certFingerprint:'aa'.repeat(32)}), first);
  assert.notEqual(pool.ensure({host:'a.local', certFingerprint:'bb'.repeat(32)}), first);
  assert.notEqual(
    pool.ensure({host:'127.0.0.1', transport:'usb', adbSerial:'serial-A'}),
    pool.ensure({host:'127.0.0.1', transport:'usb', adbSerial:'serial-B'})
  );
});

test('explicit certificate never reuses an unverified endpoint entry', () => {
  const pool = new CompanionDevicePool();
  const unknown = pool.ensure({host:'a.local'});
  const pinned = pool.ensure({host:'a.local', certFingerprint:'aa'.repeat(32)});
  assert.notEqual(pinned, unknown);
  assert.equal(pinned.target.certFingerprint, 'aa'.repeat(32));
  assert.equal(pool.ensure({host:'a.local', certFingerprint:'aa'.repeat(32)}), pinned);
  assert.equal(pool.ensure({host:'a.local'}), null);
});

test('ambiguous endpoint cannot silently select a different known device', () => {
  const pool = new CompanionDevicePool();
  const a = pool.ensure({host:'a.local', certFingerprint:'aa'.repeat(32)});
  const b = pool.ensure({host:'a.local', certFingerprint:'bb'.repeat(32)});
  assert.notEqual(a, b);
  assert.equal(pool.ensure({host:'a.local'}), null);
  assert.equal(pool.selected, a);
  pool.remove(a);
  assert.equal(pool.ensure({host:'a.local'}), b);
});

test('offline route changes preserve device identity without changing a live lease', () => {
  const pool = new CompanionDevicePool();
  const pin = 'aa'.repeat(32);
  const usb = {host:'127.0.0.1', transport:'usb', adbSerial:'serial-A', certFingerprint:pin};
  const wifi = {host:'a.local', port:19878, transport:'wifi', certFingerprint:pin};
  const entry = pool.ensure(usb);
  assert.equal(pool.ensure(wifi), entry);
  entry.authenticated = true;
  assert.equal(pool.retargetOffline(entry, wifi), false);
  assert.equal(entry.target.transport, 'usb');
  entry.authenticated = false;
  assert.equal(pool.retargetOffline(entry, wifi), true);
  assert.equal(entry.target.transport, 'wifi');
  assert.equal(entry.target.adbSerial, '');
  assert.equal(entry.target.certFingerprint, pin);
  assert.equal(entry.endpoint, 'a.local:19878');
  assert.equal(pool.retargetOffline(entry, {...wifi, certFingerprint:'bb'.repeat(32)}), false);
  assert.equal(pool.retargetOffline(entry, usb), true);
  assert.equal(entry.target.transport, 'usb');
  assert.equal(entry.target.adbSerial, 'serial-A');
});

test('authenticated USB and Wi-Fi aliases preserve the original live route', () => {
  const pool = new CompanionDevicePool();
  const pin = 'aa'.repeat(32);
  const usb = pool.ensure({host:'127.0.0.1', transport:'usb', adbSerial:'serial-A'});
  const wifi = pool.ensure({host:'a.local', certFingerprint:pin});
  usb.authenticated = true;
  usb.ws = {readyState:1};
  assert.equal(pool.resolveAuthenticatedIdentity(usb, pin).owner, usb);
  const client = usb.fileClient = {pending:1};
  const resolved = pool.resolveAuthenticatedIdentity(wifi, pin);
  assert.equal(resolved.owner, usb);
  assert.deepEqual(resolved.redundant, [wifi]);
  assert.equal(usb.fileClient, client);
  pool.remove(wifi);
  assert.equal(pool.ensure({host:'a.local', certFingerprint:pin}), usb);
  assert.equal(pool.resolveAuthenticatedIdentity(usb, 'bb'.repeat(32)), null);
});

test('new authenticated route supersedes an offline alias, not another peer', () => {
  const pool = new CompanionDevicePool();
  const pin = 'aa'.repeat(32);
  const old = pool.ensure({host:'a.local', certFingerprint:pin});
  const next = pool.ensure({host:'b.local'});
  const other = pool.ensure({host:'c.local', certFingerprint:'bb'.repeat(32)});
  const resolved = pool.resolveAuthenticatedIdentity(next, pin);
  assert.equal(resolved.owner, next);
  assert.deepEqual(resolved.redundant, [old]);
  pool.remove(old);
  assert.equal(pool.contains(other), true);
  assert.equal(pool.ensure({host:'b.local', certFingerprint:pin}), next);
});

test('cast drop cannot send an old file chunk after switching WebSocket', async () => {
  const prior = globalThis.WebSocket;
  globalThis.WebSocket = {OPEN: 1};
  try {
    const first = {readyState:1, bufferedAmount:0};
    const second = {readyState:1, bufferedAmount:0};
    const sent = [];
    const app = {ws:first, authenticated:true, transferSeq:1, showToast:()=>{},
      sendOpalFrame:(...args) => {sent.push(args); return true;}};
    const file = {name:'test.txt', size:1,
      slice:() => ({arrayBuffer:async () => {app.ws = second; return new Uint8Array([1]).buffer;}})};
    await sendDroppedFiles(app, [file]);
    assert.equal(sent.length, 0);
  } finally { globalThis.WebSocket = prior; }
});
