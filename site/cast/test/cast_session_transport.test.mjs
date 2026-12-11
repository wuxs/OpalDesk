import test from 'node:test';
import assert from 'node:assert/strict';
import { handleAutoCodecFallback, teardownCastSocket } from '../js/cast_session_transport.js';

test('socket teardown releases held inputs before clearing authentication and closing', () => {
  const events = [];
  const app = {
    authenticated: true, connected: true, pingSentMap: new Map(),
    input: { setEnabled(enabled) { events.push(['input', enabled, app.authenticated]); } },
    ws: { close() { events.push(['close', app.authenticated]); } },
  };
  teardownCastSocket(app);
  assert.deepEqual(events, [['input', false, true], ['close', false]]);
  assert.equal(app.ws, null);
});

test('automatic HEVC downgrade keeps current mute instead of lobby audio preference', { timeout: 2000 }, async () => {
  const oldDocument = globalThis.document;
  const oldWebSocket = globalThis.WebSocket;
  const elements = new Map();
  globalThis.document = { fullscreenElement: null, getElementById(id) {
    if (!elements.has(id)) elements.set(id, {});
    return elements.get(id);
  } };
  globalThis.WebSocket = { OPEN: 1 };
  try {
    for (const muted of [true, false]) {
      const events = [];
      let resume;
      const reconnected = new Promise(resolve => { resume = resolve; });
      const app = {
        connected: true, authenticated: true, pingSentMap: new Map(),
        ws: { readyState: 1, close() { events.push('close'); } },
        desktop: { enabled: false },
        input: { setEnabled() { if (app.authenticated) events.push('release'); } },
        audio: { muted, reset() { this.muted = false; } },
        video: { reset() {} }, mic: { stop() {} }, camera: { stop() {} },
        syncMicUi() {}, syncCameraUi() {}, syncBlackoutUi() {}, syncRemoteFullscreenUi() {},
        persistCastPrefs() {}, showToast() {}, sendOpalFrame() { events.push('disconnect'); },
        startCastConnection(options) { resume(options); },
      };
      elements.set('castAudioCheck', { checked: muted });
      handleAutoCodecFallback(app, 'h264');
      assert.deepEqual(await reconnected, { audioOverride: !muted });
      assert.ok(events.indexOf('release') < events.indexOf('disconnect'));
    }
  } finally {
    globalThis.document = oldDocument;
    globalThis.WebSocket = oldWebSocket;
  }
});
