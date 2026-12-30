// ZIP files in the same container as the Android app's backups. Written and read one part at a time, so a family's photographs never have to
// fit in memory together, and every part is checked against its checksum when it is read. No dependencies.
const te = new TextEncoder(), td = new TextDecoder();
let crcTable = null;
export function crc32(bytes) {
  if (!crcTable) { crcTable = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; crcTable[n] = c >>> 0; } }
  const t = crcTable; let c = 0xFFFFFFFF; for (let i = 0; i < bytes.length; i++) c = t[(c ^ bytes[i]) & 0xFF] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0;
}
const u16 = (v, n) => { v.push(n & 255, (n >>> 8) & 255); };
const u32 = (v, n) => { v.push(n & 255, (n >>> 8) & 255, (n >>> 16) & 255, (n >>> 24) & 255); };
const bytesOf = async (d) => { const v = typeof d === 'function' ? await d() : d; return typeof v === 'string' ? te.encode(v) : v instanceof Uint8Array ? v : v == null ? null : new Uint8Array(await v.arrayBuffer()); };

/**
 * Writes a ZIP. entries: [{ name, data }], where data is bytes, text, a Blob, or a function that fetches one of these when its turn comes (null = leave it out).
 * `put(bytes)` receives the file piece by piece, in order. Stored without compression: pictures are compressed already. -> { size, parts }
 */
export async function writeZip(entries, put) {
  const central = []; let offset = 0, parts = 0;
  for (const e of entries) {
    const name = te.encode(e.name), data = await bytesOf(e.data); if (!data) continue;
    const crc = crc32(data), h = []; u32(h, 0x04034b50); u16(h, 20); u16(h, 0x0800); u16(h, 0); u16(h, 0); u16(h, 0x21); u32(h, crc); u32(h, data.length); u32(h, data.length); u16(h, name.length); u16(h, 0);
    await put(new Uint8Array(h)); await put(name); await put(data);
    const c = []; u32(c, 0x02014b50); u16(c, 20); u16(c, 20); u16(c, 0x0800); u16(c, 0); u16(c, 0); u16(c, 0x21); u32(c, crc); u32(c, data.length); u32(c, data.length); u16(c, name.length); u16(c, 0); u16(c, 0); u16(c, 0); u16(c, 0); u32(c, 0); u32(c, offset);
    central.push(new Uint8Array(c), name); offset += h.length + name.length + data.length; parts++;
  }
  let size = 0; for (const p of central) { await put(p); size += p.length; }
  const end = []; u32(end, 0x06054b50); u16(end, 0); u16(end, 0); u16(end, parts); u16(end, parts); u32(end, size); u32(end, offset); u16(end, 0);
  await put(new Uint8Array(end)); return { size: offset + size + end.length, parts };
}
export function joined(list) { const out = new Uint8Array(list.reduce((s, p) => s + p.length, 0)); let o = 0; for (const p of list) { out.set(p, o); o += p.length; } return out; }

async function inflateRaw(bytes) {
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

/**
 * Opens a ZIP in a Blob, a File or bytes. Only its table of contents is read here. -> [{ name, size, read() }]; `read()` gives the checked bytes
 * of one part and throws when they are damaged. Throws when it is not a ZIP, or was cut short (the table of contents is at the end).
 */
export async function openZip(source) {
  const blob = source instanceof Uint8Array ? null : source, length = blob ? blob.size : source.length;
  const piece = async (from, to) => { if (from < 0 || to > length || from > to) throw new Error('cut short'); return blob ? new Uint8Array(await blob.slice(from, to).arrayBuffer()) : source.subarray(from, to); };
  const view = (b) => new DataView(b.buffer, b.byteOffset, b.byteLength);
  const tail = await piece(Math.max(0, length - 65557), length), tv = view(tail);
  let end = -1; for (let i = tail.length - 22; i >= 0; i--) if (tv.getUint32(i, true) === 0x06054b50) { end = i; break; }
  if (end < 0) throw new Error('not a zip');
  const count = tv.getUint16(end + 10, true), start = tv.getUint32(end + 16, true), table = await piece(start, start + tv.getUint32(end + 12, true)), v = view(table);
  const out = []; let p = 0;
  for (let n = 0; n < count; n++) {
    if (v.getUint32(p, true) !== 0x02014b50) throw new Error('bad table of contents');
    const method = v.getUint16(p + 10, true), crc = v.getUint32(p + 16, true), csize = v.getUint32(p + 20, true), size = v.getUint32(p + 24, true), at = v.getUint32(p + 42, true);
    const nlen = v.getUint16(p + 28, true), name = td.decode(table.subarray(p + 46, p + 46 + nlen)); p += 46 + nlen + v.getUint16(p + 30, true) + v.getUint16(p + 32, true);
    if (name.endsWith('/')) continue;
    out.push({ name, size, async read() {
      const lv = view(await piece(at, at + 30)); if (lv.getUint32(0, true) !== 0x04034b50) throw new Error('damaged');
      const from = at + 30 + lv.getUint16(26, true) + lv.getUint16(28, true), raw = await piece(from, from + csize);
      const data = method === 0 ? raw : method === 8 ? await inflateRaw(raw) : null;
      if (!data || data.length !== size || crc32(data) !== crc) throw new Error('damaged');
      return data;
    } });
  }
  return out;
}

/** Small files in one go. entries: [{ name, data: Uint8Array|string }] -> Uint8Array */
export async function zip(entries) { const parts = []; await writeZip(entries, async (b) => { parts.push(b); }); return joined(parts); }
/** -> [{ name, data: Uint8Array }]; throws on a malformed archive. */
export async function unzip(bytes) { const out = []; for (const e of await openZip(bytes)) out.push({ name: e.name, data: await e.read() }); return out; }
