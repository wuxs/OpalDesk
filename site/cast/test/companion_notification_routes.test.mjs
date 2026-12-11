import test from 'node:test';
import assert from 'node:assert/strict';
import { OpalCompanionController } from '../js/companion_controller.js';
import { createNotificationStore } from '../js/companion_core.js';
import { TYPE_INPUT_TEXT, TEXT_MODE_SET_CLIPBOARD_ONLY } from '../js/protocol.js';
import { validClipboardPng, MAX_CLIPBOARD_PNG } from '../js/clipboard_image.js';

test('scoped image clipboard uses the original connection and existing PNG wire flag',()=>{
  const controller=new OpalCompanionController({authenticated:true});
  controller.isOnline=entry=>Boolean(entry?.authenticated);
  const entry=controller.pool.ensure({host:'a',certFingerprint:'a'.repeat(64)});
  entry.authenticated=true;entry.generation=2;
  const png=new Uint8Array(24);png.set([137,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82,0,0,0,1,0,0,0,1]);
  entry.scopedClipboard={generation:2,png};
  const frames=[];
  controller.sendEntryFrame=(...args)=>{frames.push(args);return true;};
  const route=controller.scopedClipboardRoute(entry);
  assert.equal(validClipboardPng(png),true);
  assert.equal(validClipboardPng(new Uint8Array(MAX_CLIPBOARD_PNG+1)),false);
  const oversized=png.slice();new DataView(oversized.buffer).setUint32(16,100000);
  assert.equal(validClipboardPng(oversized),false);
  assert.equal(route.read(),null);
  assert.equal(route.readImage(),png);
  assert.equal(route.sendImage(new Uint8Array(24)),false);
  assert.equal(route.sendImage(png),true);
  assert.equal(frames[0][0],entry);
  assert.equal(frames[0][1],TYPE_INPUT_TEXT);
  assert.equal(frames[0][2],1);
  assert.equal(frames[0][3][0],TEXT_MODE_SET_CLIPBOARD_ONLY);
  assert.deepEqual(frames[0][3].subarray(9),png);
  entry.generation++;
  assert.equal(route.sendImage(png),false);
  assert.equal(route.readImage(),null);
});

test('manual clipboard route retains original peer and rejects stale connection generation', () => {
  const controller = new OpalCompanionController({ authenticated: true });
  controller.isOnline = entry => Boolean(entry?.authenticated);
  const sent = [];
  controller.sendEntryFrame = (entry, type, flags, payload) => {
    sent.push({entry,type,flags,payload}); return true;
  };
  const a = controller.pool.ensure({host:'a',certFingerprint:'a'.repeat(64)});
  const b = controller.pool.ensure({host:'b',certFingerprint:'b'.repeat(64)});
  for (const [index,entry] of [a,b].entries()) {
    entry.authenticated = true;
    entry.generation = index + 1;
    entry.scopedClipboard = {generation:entry.generation,text:entry.target.host};
  }
  const route = controller.scopedClipboardRoute(a);
  assert.equal(route.read(),'a');
  assert.equal(route.send('hello'),true);
  assert.equal(sent[0].entry,a);
  assert.equal(sent[0].type,TYPE_INPUT_TEXT);
  assert.equal(sent[0].payload[0],TEXT_MODE_SET_CLIPBOARD_ONLY);
  assert.equal(new TextDecoder().decode(sent[0].payload.subarray(9)),'hello');
  a.generation++;
  assert.equal(route.read(),null);
  assert.equal(route.send('stale'),false);
  assert.equal(sent.length,1);
  assert.equal(controller.scopedClipboardRoute(b).read(),'b');
});

test('notification keys are scoped to each authenticated connection and stale keys fail closed', () => {
  const controller = new OpalCompanionController({ authenticated: false });
  controller.isOnline = entry => Boolean(entry?.authenticated);
  controller.renderCompanionHub = () => {};
  controller._syncTrayStatus = () => {};
  const sent = [];
  controller.sendEntryFrame = (entry, type, flags, payload) => {
    sent.push([entry, JSON.parse(new TextDecoder().decode(payload))]); return true;
  };
  const a = controller.pool.ensure({ host: 'a', deviceName: 'A', certFingerprint: 'a'.repeat(64) });
  const b = controller.pool.ensure({ host: 'b', deviceName: 'B', certFingerprint: 'b'.repeat(64) });
  for (const [index, entry] of [a, b].entries()) {
    entry.authenticated = true;
    entry.notificationRoute = index + 1;
    entry.notifications = createNotificationStore();
    entry.notifications.applyEvent({ action: 'snapshot', items: [{ key: 'same', title: entry.target.deviceName }] });
  }
  const items = controller.aggregateNotifications();
  assert.equal(items.length, 2);
  assert.notEqual(items[0].key, items[1].key);
  const keyB = items.find(item => item.sourceLabel === 'B').key;
  assert.equal(controller.sendNotificationForKey(keyB, 'dismiss'), true);
  assert.equal(sent[0][0], b);
  assert.equal(sent[0][1].key, 'same');
  assert.equal(a.notifications.getItems().length, 1);
  b.notificationRoute = 3;
  b.notifications.applyEvent({ action: 'snapshot', items: [{ key: 'same', title: 'B' }] });
  assert.equal(controller.sendNotificationForKey(keyB, 'dismiss'), false);
  assert.equal(sent.length, 1);
});
