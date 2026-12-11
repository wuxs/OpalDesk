import test from 'node:test';
import assert from 'node:assert/strict';
import { matchesWorkspaceQuery, nextDirectionalIndex, ownsLocalWorkspaceInput, syncWorkspaceModals, verifiedWorkspaceFingerprint, workspaceModalClose, workspaceRouteKey } from '../js/workspace_ui.js';
import { readFileSync } from 'node:fs';

test('closing preview restores its opener; asynchronous changes cannot steal native or independent focus', () => {
  const controls = new Map(), stack = [];
  const doc = {activeElement:null, getElementById:id => controls.get(id)};
  function node(id, {parent, local = false, visible = true} = {}) {
    const el = {parent, visible, closest:() => local ? el : null,
      contains: other => other === el || other?.parent === el,
      focus:() => { doc.activeElement = el; }, setAttribute() {}};
    controls.set(id, el);
    return el;
  }
  const opener = node('opener');
  const manager = node('fileManagerOverlay'), close = node('closeFileManagerBtn', {parent:manager});
  const thumbnail = node('thumbnail', {parent:manager});
  const preview = node('fmPreviewOverlay', {visible:false});
  const dismiss = node('fmPreviewCloseBtn', {parent:preview});
  const local = node('owner', {local:true});
  const sync = () => syncWorkspaceModals(stack, doc, el => !!el?.visible, el => [el === manager ? close : dismiss]);
  opener.focus(); sync(); assert.equal(doc.activeElement, close);
  thumbnail.focus(); preview.visible = true; sync(); assert.equal(doc.activeElement, dismiss);
  preview.visible = false; sync(); assert.equal(doc.activeElement, thumbnail);
  local.focus(); preview.visible = true; sync(); assert.equal(doc.activeElement, local);
  preview.visible = false; manager.visible = false; sync(); assert.equal(doc.activeElement, local);
  assert.equal(stack.length, 0);
});

test('file preview closes independently above its parent file manager', () => {
  const ids = [...workspaceModalClose.keys()];
  assert.ok(ids.indexOf('fmPreviewOverlay') > ids.indexOf('fileManagerOverlay'));
  assert.equal(workspaceModalClose.get('fmPreviewOverlay'), 'fmPreviewCloseBtn');
  const html = readFileSync(new URL('../index.html', import.meta.url), 'utf8');
  for (const [dialog, close] of workspaceModalClose) {
    assert.ok(html.includes(`id="${dialog}"`) && html.includes(`id="${close}"`));
  }
});
test('native transfer dialogs and per-device windows retain local navigation', () => {
  let selector;
  assert.equal(ownsLocalWorkspaceInput({ closest: value => { selector = value; return {}; } }), true);
  assert.equal(selector, 'dialog[open],.fm-device-workspace');
  assert.equal(ownsLocalWorkspaceInput({ closest: () => null }), false);
  assert.equal(ownsLocalWorkspaceInput(null), false);
});
test('device and setting search matches all terms without case sensitivity', () => {
  assert.equal(matchesWorkspaceQuery('Galaxy S25 · 192.168.1.2', 's25 galaxy'), true);
  assert.equal(matchesWorkspaceQuery('Galaxy S25', 'pixel'), false);
  assert.equal(matchesWorkspaceQuery('任意设备', '  '), true);
});
test('only full SHA-256 fingerprints qualify as device identity', () => {
  assert.equal(verifiedWorkspaceFingerprint('AB:'.repeat(31) + 'AB'), 'ab'.repeat(32));
  assert.equal(verifiedWorkspaceFingerprint('abcdef123456'), '');
  assert.equal(verifiedWorkspaceFingerprint('not-a-cert'), '');
  assert.equal(workspaceRouteKey('usb', '', 19878, 'serialA'), 'usb:serialA');
  assert.equal(workspaceRouteKey('wifi', ' 192.168.1.2 ', 19878), '192.168.1.2:19878');
});
test('directional focus does not wrap or pick perpendicular controls', () => {
  const points = [{x:0,y:0},{x:50,y:0},{x:0,y:60},{x:50,y:60}];
  assert.equal(nextDirectionalIndex(points, 0, 'right'), 1);
  assert.equal(nextDirectionalIndex(points, 0, 'down'), 2);
  assert.equal(nextDirectionalIndex(points, 0, 'up'), 0);
  assert.equal(nextDirectionalIndex(points, -1, 'left'), 0);
  assert.equal(nextDirectionalIndex([], -1, 'left'), -1);
});
