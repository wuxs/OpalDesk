import test from 'node:test';
import assert from 'node:assert/strict';
import { TransferConcurrency } from '../js/transfer_concurrency.js';

test('bulk transfers allow two peers but never two leases for the same device', () => {
  const gate = new TransferConcurrency();
  const a = gate.acquire('a');
  const b = gate.acquire('b');
  assert.ok(a && b);
  assert.equal(gate.acquire('a'), null);
  assert.equal(gate.acquire('c'), null);
  a();
  const c = gate.acquire('c');
  assert.ok(c);
  a();
  assert.equal(gate.acquire('a'), null);
  b(); c();
  assert.equal(gate.active.size, 0);
});

test('released leases cannot clear a newer transfer on the same device', () => {
  const gate = new TransferConcurrency();
  const old = gate.acquire('a');
  old();
  const next = gate.acquire('a');
  old();
  assert.equal(gate.acquire('a'), null);
  next();
  assert.equal(gate.active.size, 0);
});
