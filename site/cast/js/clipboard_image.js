export const MAX_CLIPBOARD_PNG = 8 * 1024 * 1024;
const SIGNATURE = [137,80,78,71,13,10,26,10];
export function validClipboardPng(bytes) {
  if (!(bytes instanceof Uint8Array) || bytes.length < 24 || bytes.length > MAX_CLIPBOARD_PNG ||
      !SIGNATURE.every((byte,index) => bytes[index] === byte)) return false;
  const header = new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
  if (header.getUint32(8) !== 13 || header.getUint32(12) !== 0x49484452) return false;
  const width=header.getUint32(16),height=header.getUint32(20);
  return width>0 && height>0 && width<=8192 && height<=8192 && width*height<=32*1024*1024;
}
