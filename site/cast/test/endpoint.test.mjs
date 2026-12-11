import test from 'node:test';
import assert from 'node:assert/strict';
import { formatEndpointAuthority } from '../js/endpoint.js';
test('IPv6 endpoint authorities are bracketed exactly once', () => {
  assert.equal(formatEndpointAuthority('240e:1234::a', 19878), '[240e:1234::a]:19878');
  assert.equal(formatEndpointAuthority('[240e:1234::a]', 19878), '[240e:1234::a]:19878');
  assert.equal(formatEndpointAuthority('192.168.1.2', 19878), '192.168.1.2:19878');
  assert.equal(formatEndpointAuthority('device.local', 19878), 'device.local:19878');
});
