import { hashBlob } from './stream_sha256.js';

const LIMIT = 4;
const TTL = 24 * 60 * 60 * 1000;
const validName = name => /^[a-f0-9]{64}\.part$/.test(name);

export function supportsBrowserDownloadStore() {
  return !!(globalThis.navigator?.storage?.getDirectory && globalThis.navigator?.locks?.request);
}

// One origin-wide lease per immutable device/path/size/version key. File
// streams are closed on network failure so the confirmed prefix survives reload.
export async function openBrowserDownload(key, total, alive) {
  if (!supportsBrowserDownloadStore()) throw new Error('Browser disk storage unavailable');
  const name = (await hashBlob(new Blob([key]))) + '.part';
  const locks = navigator.locks;
  const root = await navigator.storage.getDirectory();
  const dir = await root.getDirectoryHandle('opalcast-downloads-v1', { create: true });
  let release;
  const hold = new Promise(resolve => { release = resolve; });
  const acquired = new Promise((resolve, reject) => {
    locks.request('opalcast-download:' + name, { ifAvailable: true }, async lock => {
      if (!lock) { reject(new Error('Download already active in another window')); return; }
      resolve();
      await hold;
    }).catch(reject);
  });
  await acquired;
  let writer = null;
  let handle = null;
  let closed = false;
  try {
    await locks.request('opalcast-download-index', async () => {
      let count = 0;
      let exists = false;
      for await (const [entry, fileHandle] of dir.entries()) {
        if (!validName(entry) || fileHandle.kind !== 'file') continue;
        if (entry === name) { exists = true; count++; continue; }
        const file = await fileHandle.getFile();
        let removed = false;
        if (Date.now() - file.lastModified > TTL) {
          await locks.request('opalcast-download:' + entry, { ifAvailable: true }, async lock => {
            if (lock) { await dir.removeEntry(entry); removed = true; }
          });
        }
        if (!removed) count++;
      }
      if (!exists && count >= LIMIT) throw new Error('Browser download checkpoint limit reached; retry existing tasks or clear site storage');
      handle = await dir.getFileHandle(name, { create: true });
    });
    const file = await handle.getFile();
    if (file.size > total) throw new Error('Invalid disk checkpoint');
    const offset = file.size;
    const prefix = offset ? await hashBlob(file, { alive }) : '';
    writer = await handle.createWritable({ keepExistingData: true });
    await writer.seek(offset);
    let received = offset;
    return {
      offset, prefix,
      async write(bytes) {
        if (closed || received + bytes.byteLength > total) throw new Error('Invalid download write');
        await writer.write(bytes);
        received += bytes.byteLength;
        return received;
      },
      async finish() {
        if (closed) throw new Error('Download already closed');
        if (received !== total) throw new Error('Download size mismatch');
        await writer.close();
        closed = true;
        const result = await handle.getFile();
        if (result.size !== total) throw new Error('Disk file size mismatch');
        // Leave the exported file available to the browser's download manager.
        // Old checkpoints are reaped on a later download.
        return result;
      },
      async close(preserve) {
        try {
          if (!closed && writer) {
            if (preserve) await writer.close();
            else await writer.abort();
            closed = true;
          }
          if (!preserve) await dir.removeEntry(name);
        } finally { release(); }
      },
    };
  } catch (error) {
    if (writer && !closed) await writer.abort().catch(()=>{});
    release();
    throw error;
  }
}
