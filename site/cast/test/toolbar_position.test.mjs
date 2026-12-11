import test from 'node:test';
import assert from 'node:assert/strict';
import { toolbarOffset, moveToolbar, toolbarPopover } from '../js/toolbar_position.js';

test('toolbar stays inside resized viewport and reaches every available edge', () => {
  assert.equal(toolbarOffset(.5, 1000, 400), 300);
  assert.equal(toolbarOffset(1, 1000, 400), 592);
  assert.equal(moveToolbar(.5, 1000, 1000, 400), 1);
  assert.equal(moveToolbar(.5, -1000, 1000, 400), 0);
  assert.equal(toolbarOffset(1, 200, 400), 8);
});
test('popover flips above a toolbar near the bottom', () => {
  assert.deepEqual(toolbarPopover({left: 600, top: 700, bottom: 740, width: 300}, 320, 200, 900, 800),
    {x: 572, y: 492});
});
