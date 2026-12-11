import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash, webcrypto } from 'node:crypto';
import { encodeReverseQr, createReversePairing } from '../js/reverse_pairing.js';

test('v3-L QR matches independent ISO matrix vector', () => {
  const { size, modules } = encodeReverseQr('ab'.repeat(16));
  assert.equal(size, 29);
  assert.equal(createHash('sha256').update(modules).digest('hex'), '08a8581d05189924d214b9d22efaa3ff5b18521f4588ae29ee917a6ab1fc7676');
  assert.throws(() => encodeReverseQr('invalid'));
});

test('commitments are fresh and bound to verified certificate for native clients', async () => {
  const fp = 'cd'.repeat(32);
  const a = await createReversePairing(fp, webcrypto);
  const b = await createReversePairing(fp, webcrypto);
  assert.match(a.secret, /^[0-9a-f]{32}$/);
  assert.notEqual(a.secret, b.secret);
  assert.equal(a.commitment, 'reverse-pinned:' + createHash('sha256').update(a.secret + ':' + fp).digest('hex'));
  const web = await createReversePairing('', webcrypto);
  assert.equal(web.commitment, 'reverse:' + createHash('sha256').update(web.secret).digest('hex'));
});
