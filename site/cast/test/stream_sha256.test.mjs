import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { StreamSHA256, hashBlob } from '../js/stream_sha256.js';

test('incremental SHA-256 matches native crypto across block and padding boundaries', async () => {
  for (const size of [0,1,55,56,63,64,65,127,128,1025,1024*1024+73]) {
    const bytes=randomBytes(size);
    const expected=createHash('sha256').update(bytes).digest('hex');
    const stream=new StreamSHA256();
    for(let p=0;p<size;p+=37) stream.update(bytes.subarray(p,p+37));
    assert.equal(stream.digest(),expected);
    assert.equal(await hashBlob(new Blob([bytes])),expected);
  }
});
test('hashing stops when original route is invalidated', async () => {
  await assert.rejects(hashBlob(new Blob(['data']),{alive:()=>false}),/interrupted/);
});
