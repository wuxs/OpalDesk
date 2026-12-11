/** Fixed QR v3-L byte encoder for the short reverse pairing URI.
 * Reuses OpalDesk's QR matrix algorithm (one Reed-Solomon block, mask 0).
 * No network service or third-party script. */
const SIZE = 29;
const PREFIX = 'opalcast://approve/';

function multiply(x, y) {
  let z = 0;
  for (let i = 7; i >= 0; i--) {
    z = (z << 1) ^ ((z >>> 7) * 0x11d);
    z ^= ((y >>> i) & 1) * x;
  }
  return z;
}

export function encodeReverseQr(secret) {
  if (!/^[0-9a-f]{32}$/.test(secret)) throw new Error('Invalid pairing secret');
  const bytes = new TextEncoder().encode(PREFIX + secret);
  const bits = [];
  const append = (v, n) => { for (let i = n - 1; i >= 0; i--) bits.push((v >>> i) & 1); };
  append(4, 4); append(bytes.length, 8);
  for (const b of bytes) append(b, 8);
  append(0, Math.min(4, 440 - bits.length));
  while (bits.length % 8) bits.push(0);
  const data = [];
  for (let i = 0; i < bits.length; i += 8) data.push(bits.slice(i, i + 8).reduce((a, b) => (a << 1) | b, 0));
  for (let pad = 0; data.length < 55; pad++) data.push(pad % 2 ? 0x11 : 0xec);

  const divisor = Array(15).fill(0); divisor[14] = 1;
  for (let i = 0, root = 1; i < 15; i++, root = multiply(root, 2)) {
    for (let j = 0; j < 15; j++) {
      divisor[j] = multiply(divisor[j], root);
      if (j < 14) divisor[j] ^= divisor[j + 1];
    }
  }
  const remainder = Array(15).fill(0);
  for (const b of data) {
    const factor = b ^ remainder.shift();
    remainder.push(0);
    for (let j = 0; j < 15; j++) remainder[j] ^= multiply(divisor[j], factor);
  }
  const words = data.concat(remainder);
  const modules = new Uint8Array(SIZE * SIZE), reserved = new Uint8Array(SIZE * SIZE);
  const set = (x, y, dark) => {
    if (x >= 0 && x < SIZE && y >= 0 && y < SIZE) {
      modules[y * SIZE + x] = Number(Boolean(dark));
      reserved[y * SIZE + x] = 1;
    }
  };
  for (let i = 0; i < SIZE; i++) { set(6, i, i % 2 === 0); set(i, 6, i % 2 === 0); }
  for (const [cx, cy] of [[3, 3], [SIZE - 4, 3], [3, SIZE - 4]]) {
    for (let dy = -4; dy <= 4; dy++) for (let dx = -4; dx <= 4; dx++) {
      const dist = Math.max(Math.abs(dx), Math.abs(dy));
      set(cx + dx, cy + dy, dist !== 2 && dist !== 4);
    }
  }
  for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) {
    set(22 + dx, 22 + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
  }
  // Level L, mask 0, BCH format bits.
  const format = 0x77c4, bit = (i) => (format >>> i) & 1;
  for (let i = 0; i < 6; i++) set(8, i, bit(i));
  set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8));
  for (let i = 9; i < 15; i++) set(14 - i, 8, bit(i));
  for (let i = 0; i < 8; i++) set(SIZE - 1 - i, 8, bit(i));
  for (let i = 8; i < 15; i++) set(8, SIZE - 15 + i, bit(i));
  set(8, SIZE - 8, 1);
  let index = 0;
  for (let right = SIZE - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let v = 0; v < SIZE; v++) {
      const y = ((right + 1) & 2) === 0 ? SIZE - 1 - v : v;
      for (let j = 0; j < 2; j++) {
        const x = right - j, p = y * SIZE + x;
        if (reserved[p]) continue;
        const dark = index < words.length * 8 ? (words[index >>> 3] >>> (7 - (index & 7))) & 1 : 0;
        modules[p] = dark ^ Number((x + y) % 2 === 0);
        index++;
      }
    }
  }
  return { size: SIZE, modules };
}

const hex = (bytes) => Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
export async function createReversePairing(verifiedFingerprint = '', cryptoApi = globalThis.crypto) {
  const fp = String(verifiedFingerprint).replaceAll(':', '').trim().toLowerCase();
  if (fp && !/^[0-9a-f]{64}$/.test(fp)) throw new Error('Invalid TLS fingerprint');
  const secret = hex(cryptoApi.getRandomValues(new Uint8Array(16)));
  const material = fp ? secret + ':' + fp : secret;
  const digest = hex(new Uint8Array(await cryptoApi.subtle.digest('SHA-256', new TextEncoder().encode(material))));
  return { secret, commitment: (fp ? 'reverse-pinned:' : 'reverse:') + digest };
}

export function drawReverseQr(canvas, secret) {
  const { size, modules } = encodeReverseQr(secret), scale = 6, quiet = 4;
  canvas.width = canvas.height = (size + quiet * 2) * scale;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('QR canvas unavailable');
  ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.fillStyle = '#111';
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
    if (modules[y * size + x]) ctx.fillRect((x + quiet) * scale, (y + quiet) * scale, scale, scale);
  }
}
