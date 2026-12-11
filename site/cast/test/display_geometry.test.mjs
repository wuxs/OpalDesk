import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { mapClientPointToRemote } from '../js/input_keymap.js';

test('shared display viewport vectors (Web and Windows frontend)', () => {
  const fixture = readFileSync(new URL('../../../shared/input/test-vectors/display-viewport.tsv', import.meta.url), 'utf8');
  for (const line of fixture.split(/\r?\n/)) {
    if (!line.trim() || line.startsWith('#')) continue;
    const [width, height, rw, rh, x, y, ex, ey] = line.trim().split(/\s+/).map(Number);
    const actual = mapClientPointToRemote({ left: 13, top: 17, width, height }, rw, rh, x + 13, y + 17);
    assert.ok(actual && Math.abs(actual.x - ex) <= 0.01 && Math.abs(actual.y - ey) <= 0.01, line);
  }
});

test('invalid viewport and non-finite input are ignored', () => {
  assert.equal(mapClientPointToRemote({ left: 0, top: 0, width: 0, height: 10 }, 1920, 1080, 1, 2), null);
  assert.equal(mapClientPointToRemote({ left: 0, top: 0, width: 10, height: 10 }, 1920, 1080, NaN, 2), null);
});
